package net.ssync.app.games

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import net.ssync.player.GamesApiClient
import net.ssync.player.GamesResult
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import java.nio.ByteBuffer
import kotlin.coroutines.resume

/** where a game stream is */
sealed interface StreamState {
    data object Connecting : StreamState
    data object Live : StreamState
    /** the server can't stream this game here (no game host, a 3D system without GPU...) */
    data class Unavailable(val message: String) : StreamState
    data class Failed(val message: String) : StreamState
}

/** what the stream measures once a second (the HUD and the server's telemetry) */
data class StreamStats(val rttMs: Int = 0, val fps: Int = 0, val bitrateKbps: Int = 0, val lossPct: Double = 0.0)

/**
 * One play session's stream: the server-hosted game over WebRTC, as the web
 * player's use-games-webrtc.ts: recv-only H.264 video and Opus audio, and
 * an unordered, no-retransmit data channel carrying input at ~120 Hz
 * ({slot, buttons_mask, axes, seq, epoch}) and rumble back.
 */
class GameStream(
    private val context: Context,
    private val api: GamesApiClient,
    private val sessionId: String,
    private val input: GameInput,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<StreamState>(StreamState.Connecting)
    val state: StateFlow<StreamState> = _state
    private val _stats = MutableStateFlow(StreamStats())
    val stats: StateFlow<StreamStats> = _stats

    /** the controller slot (1 the player, 2-4 co-op) and the handoff epoch the host fences on */
    @Volatile var slot = 1
    @Volatile var epoch = 1
    @Volatile var rumbleEnabled = true

    // set on the IO thread in connect(), read and torn down by close() on another
    @Volatile private var pc: PeerConnection? = null
    @Volatile private var dc: DataChannel? = null
    private var sink: VideoSink? = null
    private var videoTrack: VideoTrack? = null
    private val jobs = mutableListOf<Job>()
    @Volatile private var closed = false
    /** close() and connect()'s hand-over of the connection, one at a time */
    private val lock = Any()

    fun start(renderer: VideoSink) {
        sink = renderer
        jobs += scope.launch(Dispatchers.IO) { connect() }
    }

    /** a different view to draw into (the surface came back after the app was in the background) */
    fun setSink(renderer: VideoSink?) {
        val old = sink
        sink = renderer
        val track = videoTrack ?: return
        if (old != null) runCatching { track.removeSink(old) }
        if (renderer != null) runCatching { track.addSink(renderer) }
    }

    private suspend fun connect() {
        val cfg = when (val r = api.iceConfig(sessionId)) {
            is GamesResult.Ok -> r.data
            is GamesResult.Failed -> return fail(r.message)
            GamesResult.Revoked -> return fail("This device was signed out")
        }
        if (!cfg.nativeHost) {
            _state.value = StreamState.Unavailable(cfg.unavailableReason ?: "This server can't stream games right now.")
            return
        }
        val factory = factory(context)
        val servers = cfg.iceServers.mapNotNull { s ->
            val urls = s.urlList()
            if (urls.isEmpty()) null else PeerConnection.IceServer.builder(urls).apply {
                s.username?.let { setUsername(it) }
                s.credential?.let { setPassword(it) }
            }.createIceServer()
        }
        val rtc = PeerConnection.RTCConfiguration(servers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        val conn = factory.createPeerConnection(rtc, observer) ?: return fail("Couldn't open a stream")
        // close() can land while this runs (leaving, the app going to the
        // background): a connection made after it is let go here, never leaked,
        // and nothing touches one close() already disposed
        synchronized(lock) {
            if (closed) {
                conn.dispose()
                return
            }
            pc = conn
        }
        conn.addTransceiver(
            org.webrtc.MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
            RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY),
        )
        conn.addTransceiver(
            org.webrtc.MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
            RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY),
        )
        val label = cfg.webrtc?.dataChannel?.label?.takeIf { it.isNotBlank() } ?: "soulsync-input"
        dc = conn.createDataChannel(label, DataChannel.Init().apply { ordered = false; maxRetransmits = 0 })
        dc?.registerObserver(channelObserver)

        val offer = createOffer(conn) ?: return fail("Couldn't start the stream")
        if (closed) return
        if (!setLocal(conn, offer)) return fail("Couldn't start the stream")
        if (closed) return
        val answer = when (val r = api.offer(sessionId, offer.description)) {
            is GamesResult.Ok -> r.data
            is GamesResult.Failed -> return fail(r.message)
            GamesResult.Revoked -> return fail("This device was signed out")
        }
        if (!answer.ok || answer.sdp.isNullOrBlank()) {
            if (answer.simulated) {
                _state.value = StreamState.Unavailable(answer.error ?: "No game host is running for this session.")
                return
            }
            return fail(answer.error ?: "The game host didn't answer")
        }
        if (closed) return
        if (!setRemote(conn, SessionDescription(SessionDescription.Type.ANSWER, answer.sdp))) {
            return fail("The game host's answer didn't fit")
        }
        if (closed) return
        jobs += scope.launch(Dispatchers.Default) { inputLoop() }
        jobs += scope.launch(Dispatchers.IO) { statsLoop() }
    }

    private fun fail(message: String) {
        if (!closed) _state.value = StreamState.Failed(message)
    }

    // ── input: ~120 Hz, a frame whenever something changed, and every other tick anyway ──
    private suspend fun inputLoop() {
        var seq = 0L
        var lastMask = -1
        var lastAxes = ""
        var tick = 0
        while (scope.isActive && !closed) {
            val channel = dc
            if (channel != null && channel.state() == DataChannel.State.OPEN) {
                tick++
                val mask = input.mask()
                val axes = input.axes()
                val key = axes.joinToString(",")
                if (mask != lastMask || key != lastAxes || tick % 2 == 0) {
                    lastMask = mask
                    lastAxes = key
                    seq++
                    val frame = "{\"slot\":$slot,\"buttons_mask\":$mask,\"axes\":[$key],\"seq\":$seq,\"epoch\":$epoch}"
                    runCatching {
                        channel.send(DataChannel.Buffer(ByteBuffer.wrap(frame.toByteArray(Charsets.UTF_8)), false))
                    }
                }
            }
            delay(8)
        }
    }

    // ── once a second: round trip, frames, bitrate, for the HUD and the server ──
    private suspend fun statsLoop() {
        var lastBytes = 0L
        var lastTs = 0.0
        while (scope.isActive && !closed) {
            delay(1000)
            val conn = pc ?: continue
            val report = suspendCancellableCoroutine { cont -> conn.getStats { cont.resume(it) } }
            var rtt = 0
            var fps = 0
            var kbps = 0
            var loss = 0.0
            for (s in report.statsMap.values) {
                val m = s.members
                if (s.type == "candidate-pair" && m["state"] == "succeeded") {
                    (m["currentRoundTripTime"] as? Number)?.let { rtt = (it.toDouble() * 1000).toInt() }
                } else if (s.type == "inbound-rtp" && m["kind"] == "video") {
                    fps = (m["framesPerSecond"] as? Number)?.toInt() ?: 0
                    val lost = (m["packetsLost"] as? Number)?.toLong() ?: 0
                    val recv = (m["packetsReceived"] as? Number)?.toLong() ?: 0
                    if (lost + recv > 0) loss = lost * 100.0 / (lost + recv)
                    val bytes = (m["bytesReceived"] as? Number)?.toLong() ?: 0
                    val ts = s.timestampUs / 1000.0
                    if (lastTs > 0 && ts > lastTs) kbps = (((bytes - lastBytes) * 8) / (ts - lastTs)).toInt()
                    lastBytes = bytes
                    lastTs = ts
                }
            }
            _stats.value = StreamStats(rtt, fps, kbps, loss)
            api.telemetry(
                sessionId,
                buildJsonObject {
                    put("rtt_ms", rtt)
                    put("fps", fps)
                    put("bitrate_kbps", kbps)
                    put("packet_loss_pct", loss)
                },
            )
        }
    }

    private val channelObserver = object : DataChannel.Observer {
        override fun onBufferedAmountChange(previousAmount: Long) = Unit
        override fun onStateChange() = Unit
        override fun onMessage(buffer: DataChannel.Buffer) {
            if (buffer.binary) return
            val bytes = ByteArray(buffer.data.remaining()).also { buffer.data.get(it) }
            val msg = runCatching {
                kotlinx.serialization.json.Json.parseToJsonElement(String(bytes, Charsets.UTF_8)).jsonObject
            }.getOrNull() ?: return
            if ((msg["type"] as? JsonPrimitive)?.content == "rumble") rumble(msg)
        }
    }

    private fun rumble(msg: JsonObject) {
        if (!rumbleEnabled) return
        val strong = (msg["strong"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val weak = (msg["weak"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val amp = (maxOf(strong, weak).coerceIn(0.0, 1.0) * 255).toInt()
        if (amp <= 0) return
        val effect = VibrationEffect.createOneShot(120, amp.coerceIn(1, 255))
        // the controller's own motors when it has them, else the phone's
        val pad = GameInput.connectedControllers().firstOrNull()
        val padVibrator: Vibrator? = when {
            pad == null -> null
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> pad.vibratorManager.defaultVibrator
            else -> @Suppress("DEPRECATION") pad.vibrator
        }
        val v = padVibrator?.takeIf { it.hasVibrator() } ?: phoneVibrator()
        runCatching { v?.vibrate(effect) }
    }

    private fun phoneVibrator(): Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val observer = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
        override fun onAddStream(stream: MediaStream?) = Unit
        override fun onRemoveStream(stream: MediaStream?) = Unit
        override fun onDataChannel(channel: DataChannel?) = Unit
        override fun onRenegotiationNeeded() = Unit
        override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
            val track = receiver?.track()
            if (track is VideoTrack) {
                videoTrack = track
                sink?.let { track.addSink(it) }
                _state.value = StreamState.Live
            }
        }

        override fun onIceCandidate(candidate: IceCandidate?) {
            val c = candidate ?: return
            scope.launch(Dispatchers.IO) { api.ice(sessionId, c.sdp, c.sdpMid.orEmpty()) }
        }

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
            when (newState) {
                PeerConnection.PeerConnectionState.FAILED -> fail("The stream dropped. Check the connection to the server.")
                PeerConnection.PeerConnectionState.DISCONNECTED -> if (!closed) _state.value = StreamState.Connecting
                PeerConnection.PeerConnectionState.CONNECTED -> if (videoTrack != null) _state.value = StreamState.Live
                else -> Unit
            }
        }
    }

    fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
        }
        jobs.forEach { it.cancel() }
        val track = videoTrack
        val s = sink
        if (track != null && s != null) runCatching { track.removeSink(s) }
        runCatching { dc?.unregisterObserver(); dc?.close() }
        runCatching { pc?.close(); pc?.dispose() }
        dc = null
        pc = null
        videoTrack = null
    }

    // ── sdp helpers ────────────────────────────────────────────────────
    private suspend fun createOffer(conn: PeerConnection): SessionDescription? = suspendCancellableCoroutine { cont ->
        conn.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) { cont.resume(desc) }
            override fun onCreateFailure(error: String?) { cont.resume(null) }
            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String?) = Unit
        }, MediaConstraints())
    }

    private suspend fun setLocal(conn: PeerConnection, desc: SessionDescription): Boolean =
        suspendCancellableCoroutine { cont -> conn.setLocalDescription(setObserver(cont), desc) }

    private suspend fun setRemote(conn: PeerConnection, desc: SessionDescription): Boolean =
        suspendCancellableCoroutine { cont -> conn.setRemoteDescription(setObserver(cont), desc) }

    private fun setObserver(cont: kotlinx.coroutines.CancellableContinuation<Boolean>) = object : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetSuccess() { if (cont.isActive) cont.resume(true) }
        override fun onSetFailure(error: String?) { if (cont.isActive) cont.resume(false) }
    }

    companion object {
        /** one GL context for every game view (the renderer and the decoder share it) */
        val eglBase: EglBase by lazy { EglBase.create() }

        @Volatile private var shared: PeerConnectionFactory? = null

        fun factory(context: Context): PeerConnectionFactory = shared ?: synchronized(this) {
            shared ?: run {
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                        .createInitializationOptions(),
                )
                PeerConnectionFactory.builder()
                    .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
                    .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
                    .createPeerConnectionFactory()
                    .also { shared = it }
            }
        }

        /** this device's kind for the server: a TV plays as android_tv */
        fun clientKind(isTv: Boolean) = if (isTv) "android_tv" else "android_phone"
    }
}
