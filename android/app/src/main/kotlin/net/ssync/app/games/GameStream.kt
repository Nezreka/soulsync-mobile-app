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
import net.ssync.player.GameSession
import net.ssync.player.GamesApiClient
import net.ssync.player.GamesResult
import org.webrtc.DataChannel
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
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/** where a game stream is */
internal const val ENDED = "Session ended."

/** the server says the session is over (state ended, or gone): it was
 *  ended, not dropped */
internal fun endedOnServer(r: GamesResult<GameSession>): Boolean = when (r) {
    is GamesResult.Ok -> r.data.state == "ended"
    is GamesResult.Failed -> r.code == 404
    GamesResult.Revoked -> false
}

sealed interface StreamState {
    data object Connecting : StreamState
    data object Live : StreamState
    /** the server can't stream this game here (no game host, a 3D system without GPU...) */
    data class Unavailable(val message: String) : StreamState
    data class Failed(val message: String) : StreamState
}

/**
 * what the stream measures once a second (the HUD and the server's telemetry):
 * press to screen ([inputMs], the median of the last 60 presses), and how long
 * the sound and the picture wait in their buffers
 */
data class StreamStats(
    val rttMs: Int = 0,
    val fps: Int = 0,
    val bitrateKbps: Int = 0,
    val lossPct: Double = 0.0,
    val inputMs: Int? = null,
    val audioBufferMs: Int? = null,
    val videoBufferMs: Int? = null,
    val decodeMs: Double? = null,
    val concealedPct: Double? = null,
    val host: net.ssync.player.GameHostTiming? = null,
    val resolution: String? = null,
    val dropped: Int? = null,
    val synced: Boolean = false,
)

/**
 * One play session's stream: the server-hosted game over WebRTC, as the web
 * player's use-games-webrtc.ts: recv-only H.264 video and Opus audio, and
 * an unordered, no-retransmit data channel carrying input
 * ({slot, buttons_mask, axes, seq, epoch}) the moment it changes (again one
 * tick later, and a 50 ms heartbeat for loss), rumble and the host's frame
 * echo back ([InputLatencyMeter]), and a once-a-second loss / round-trip report
 * the host sets its bitrate by.
 */
class GameStream(
    private val context: Context,
    private val api: GamesApiClient,
    private val sessionId: String,
    private val input: GameInput,
    private val scope: CoroutineScope,
    private val shortAudioBuffer: Boolean,
    private val syncPlayback: Boolean,
) {
    private val _state = MutableStateFlow<StreamState>(StreamState.Connecting)
    val state: StateFlow<StreamState> = _state
    private val _stats = MutableStateFlow(StreamStats())
    val stats: StateFlow<StreamStats> = _stats

    /** the controller slot (1 the player, 2-4 co-op) and the handoff epoch the host fences on */
    @Volatile var slot = 1
    @Volatile var epoch = 1
    @Volatile var rumbleEnabled = true

    /** a paired PS5 or PC (its bridge on the other end), not a game this server runs */
    private val remote = GamesApiClient.isRemotePlay(sessionId)

    // set on the IO thread in connect(), read and torn down by close() on another
    @Volatile private var pc: PeerConnection? = null
    @Volatile private var dc: DataChannel? = null
    private var sink: TimedSink? = null
    private var videoTrack: VideoTrack? = null
    private val latency = InputLatencyMeter()
    private val jobs = mutableListOf<Job>()
    @Volatile private var closed = false
    /** close() and connect()'s hand-over of the connection, one at a time */
    private val lock = Any()

    fun start(renderer: VideoSink) {
        sink = TimedSink(renderer)
        GameFrameClock.clear()
        GameFrameClock.meter = latency
        input.onChange = onInputChange
        jobs += scope.launch(Dispatchers.IO) { connect() }
    }

    /** a different view to draw into (the surface came back after the app was in the background) */
    fun setSink(renderer: VideoSink?) {
        val old = sink
        val next = renderer?.let { TimedSink(it) }
        sink = next
        val track = videoTrack ?: return
        if (old != null) runCatching { track.removeSink(old) }
        if (next != null) runCatching { track.addSink(next) }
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
            // A capacity, not a playout target. NetEq still adapts to packet arrival.
            audioJitterBufferMaxPackets = if (shortAudioBuffer) 10 else 25
            audioJitterBufferFastAccelerate = true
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
        // Sync mode groups the tracks for WebRTC's ongoing clock correction.
        // Responsive mode keeps video independent of the Android audio path.
        val answer = when (val r = api.offer(sessionId, offer.description,
            audioSync = syncPlayback, nativeSync = syncPlayback)) {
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
        if (!setRemote(conn, SessionDescription(SessionDescription.Type.ANSWER, answerFor(answer.sdp.orEmpty())))) {
            return fail("The game host's answer didn't fit")
        }
        if (closed) return
        jobs += scope.launch(Dispatchers.Default) { inputLoop() }
        jobs += scope.launch(Dispatchers.IO) { statsLoop() }
        if (remote) jobs += scope.launch(Dispatchers.IO) { remoteLoop() }
        if (remote) jobs += scope.launch(Dispatchers.IO) { padLoop() }
    }

    /** a bridge has no say in audio_sync: the answer is split here when low latency is on */
    private fun answerFor(sdp: String) = if (remote && !syncPlayback) RemoteInput.soundApart(sdp) else sdp

    /** a DualSense on a cable: its motion to the console, ~60 a second, and a rumble nobody renewed stops */
    private suspend fun padLoop() {
        var lastSent = 0L
        while (scope.isActive && !closed) {
            delay(8)
            if (!DualSenseUsb.ready) continue
            DualSenseUsb.tick()
            val m = DualSenseUsb.motion() ?: continue
            val now = System.nanoTime()
            if (now - lastSent < 16_000_000L) continue
            lastSent = now
            val channel = dc?.takeIf { it.state() == DataChannel.State.OPEN } ?: continue
            fun arr(f: FloatArray) = f.joinToString(",") { "%.5f".format(java.util.Locale.US, it) }
            val msg = "{\"type\":\"motion\",\"gyro\":[${arr(m.first)}],\"accel\":[${arr(m.second)}],\"orient\":[${arr(m.third)}]}"
            runCatching { channel.send(DataChannel.Buffer(ByteBuffer.wrap(msg.toByteArray(Charsets.UTF_8)), false)) }
        }
    }

    /** a console says why it stopped (its passcode, someone else playing) to
     *  the server, not on the stream: ask, and say it in its own words */
    private suspend fun remoteLoop() {
        var sawPicture = false
        var waited = 0L
        while (scope.isActive && !closed) {
            delay(REMOTE_ASK_MS)
            sawPicture = sawPicture || _stats.value.fps > 0
            when (val r = api.remoteSession(sessionId)) {
                is GamesResult.Ok -> r.data.stopped?.let { return fail(it) }
                is GamesResult.Failed -> if (r.code == 404) return fail(ENDED)
                GamesResult.Revoked -> return
            }
            waited += REMOTE_ASK_MS
            if (!sawPicture && waited >= NO_PICTURE_MS) {
                return fail("Connected, but no picture came. Check that it's awake and nobody else is playing on it, then try again.")
            }
        }
    }

    private fun fail(message: String) {
        if (!closed) _state.value = StreamState.Failed(message)
    }

    /** a game stopped from Server Activity (or ended anywhere else) drops the
     *  stream: say it ended, the way the web players do, not that it broke */
    private fun checkEnded() {
        if (closed) return
        scope.launch(Dispatchers.IO) {
            if (remote) {
                val r = api.remoteSession(sessionId)
                if (r is GamesResult.Failed && r.code == 404) fail(ENDED)
                (r as? GamesResult.Ok)?.data?.stopped?.let { fail(it) }
            } else if (endedOnServer(api.session(sessionId))) {
                fail(ENDED)
            }
        }
    }

    // ── input: out the moment it changes (GameInput.onChange), the same again a
    // tick later (one lost datagram doesn't hold a press back), and a heartbeat ──
    private val sendLock = Any()
    // key events arrive on the main thread: the data channel's state() and
    // send() go through JNI and may block, so a change is sent from here
    private val sendExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "game-input").apply { isDaemon = true } }
    private val onInputChange: () -> Unit = {
        runCatching { sendExecutor.execute { sendInput(change = true) } }
    }
    /** a line of its own to a PC's bridge: the mouse and the keyboard (PcControls), in the order they're given */
    fun message(json: String) {
        runCatching {
            sendExecutor.execute {
                val channel = dc?.takeIf { it.state() == DataChannel.State.OPEN } ?: return@execute
                runCatching { channel.send(DataChannel.Buffer(ByteBuffer.wrap(json.toByteArray(Charsets.UTF_8)), false)) }
            }
        }
    }

    private var seq = 0L
    private var lastMask = -1
    private var lastAxes = ""
    private var lastSentNs = 0L
    private var repeatPending = false

    /** the input now; [change] gives it a new seq that's timed press to screen */
    private fun sendInput(change: Boolean) {
        val channel = dc ?: return
        if (channel.state() != DataChannel.State.OPEN) return
        synchronized(sendLock) {
            val mask = input.mask()
            val axes = input.axes()
            val pull = if (remote) input.triggers() else null
            val sticks = axes.joinToString(",")
            // a trigger's pull is a change of its own on a console that reads it
            val key = if (pull == null) sticks else "$sticks,${pull[0]},${pull[1]}"
            val now = System.nanoTime()
            val changed = mask != lastMask || key != lastAxes
            when {
                change || changed -> {
                    if (!changed) return
                    lastMask = mask
                    lastAxes = key
                    seq++
                    latency.noteSent(seq, now)
                    repeatPending = true
                }
                repeatPending -> repeatPending = false // the same seq again
                now - lastSentNs >= HEARTBEAT_NS -> seq++
                else -> return
            }
            lastSentNs = now
            if (pull != null) {
                runCatching { channel.send(DataChannel.Buffer(RemoteInput.packet(slot, mask, axes, seq, epoch, pull), true)) }
                return
            }
            val frame = "{\"slot\":$slot,\"buttons_mask\":$mask,\"axes\":[$sticks],\"seq\":$seq,\"epoch\":$epoch}"
            runCatching {
                channel.send(DataChannel.Buffer(ByteBuffer.wrap(frame.toByteArray(Charsets.UTF_8)), false))
            }
        }
    }

    private suspend fun inputLoop() {
        while (scope.isActive && !closed) {
            sendInput(change = false)
            delay(TICK_MS)
        }
    }

    // ── once a second: round trip, frames, bitrate, for the HUD and the server ──
    private suspend fun statsLoop() {
        var lastBytes = 0L
        var lastTs = 0.0
        var prevVideo: Map<String, Any>? = null
        var prevAudio: Map<String, Any>? = null
        while (scope.isActive && !closed) {
            delay(1000)
            val conn = pc ?: continue
            val report = suspendCancellableCoroutine { cont -> conn.getStats { cont.resume(it) } }
            var rtt = 0
            var fps = 0
            var kbps = 0
            var intervalLoss = 0.0
            var resolution: String? = null
            var dropped: Int? = null
            var audioBuffer: Int? = null
            var videoBuffer: Int? = null
            var decodeMs: Double? = null
            var concealedPct: Double? = null
            for (s in report.statsMap.values) {
                val m = s.members
                if (s.type == "candidate-pair" && m["state"] == "succeeded") {
                    (m["currentRoundTripTime"] as? Number)?.let { rtt = (it.toDouble() * 1000).toInt() }
                } else if (s.type == "inbound-rtp" && m["kind"] == "audio") {
                    audioBuffer = StreamReport.bufferMs(prevAudio, m)
                    concealedPct = StreamReport.intervalRatio(prevAudio, m, "concealedSamples", "totalSamplesReceived")?.times(100)
                    prevAudio = m
                } else if (s.type == "inbound-rtp" && m["kind"] == "video") {
                    fps = (m["framesPerSecond"] as? Number)?.toInt() ?: 0
                    intervalLoss = StreamReport.lossPct(prevVideo, m)
                    videoBuffer = StreamReport.bufferMs(prevVideo, m)
                    decodeMs = StreamReport.intervalRatio(prevVideo, m, "totalDecodeTime", "framesDecoded")?.times(1000)
                    val w = (m["frameWidth"] as? Number)?.toInt()
                    val h = (m["frameHeight"] as? Number)?.toInt()
                    if (w != null && h != null) resolution = if (remote) DirectVideo.size ?: "${w}×$h" else "${w}×$h"
                    dropped = (m["framesDropped"] as? Number)?.toInt()
                    prevVideo = m
                    val bytes = (m["bytesReceived"] as? Number)?.toLong() ?: 0
                    val ts = s.timestampUs / 1000.0
                    if (lastTs > 0 && ts > lastTs) kbps = (((bytes - lastBytes) * 8) / (ts - lastTs)).toInt()
                    lastBytes = bytes
                    lastTs = ts
                }
            }
            // the host sets its bitrate by these: this second's loss, the round trip
            dc?.takeIf { it.state() == DataChannel.State.OPEN }?.let { channel ->
                // recv_kbps: the video that got through, the link's real size when a queue builds
                val net = "{\"type\":\"net\",\"loss_pct\":$intervalLoss,\"rtt_ms\":$rtt,\"recv_kbps\":$kbps}"
                runCatching { channel.send(DataChannel.Buffer(ByteBuffer.wrap(net.toByteArray(Charsets.UTF_8)), false)) }
            }
            val inputMs = latency.percentile(0.5)
            val inputP90 = latency.percentile(0.9)
            _stats.value = StreamStats(rtt, fps, kbps, intervalLoss, inputMs, audioBuffer, videoBuffer, decodeMs, concealedPct,
                host = _stats.value.host, resolution = resolution, dropped = dropped, synced = syncPlayback)
            if (remote) continue // no game host of ours to report on
            val response = api.telemetry(
                sessionId,
                buildJsonObject {
                    put("rtt_ms", rtt)
                    put("fps", fps)
                    put("bitrate_kbps", kbps)
                    put("packet_loss_pct", intervalLoss)
                    decodeMs?.let { put("decode_ms", it) }
                    concealedPct?.let { put("audio_concealed_pct", it.coerceIn(0.0, 100.0)) }
                    inputMs?.let { put("input_latency_ms", it) }
                    inputP90?.let { put("input_latency_p90_ms", it) }
                    audioBuffer?.let { put("audio_buffer_ms", it) }
                    videoBuffer?.let { put("video_buffer_ms", it) }
                    dropped?.let { put("frames_dropped", it) }
                },
            )
            if (response is GamesResult.Ok) {
                _stats.value = _stats.value.copy(host = response.data.telemetry?.host)
            }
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
            when ((msg["type"] as? JsonPrimitive)?.content) {
                "rumble" -> rumble(msg)
                // the PS5's adaptive triggers, for a DualSense on a cable
                "trigger_effects" -> if (remote && rumbleEnabled) {
                    fun ints(k: String) = (msg[k] as? kotlinx.serialization.json.JsonArray)
                        ?.map { (it as? JsonPrimitive)?.content?.toIntOrNull() ?: 0 }?.toIntArray() ?: IntArray(10)
                    fun one(k: String) = (msg[k] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0x05
                    DualSenseUsb.setTriggers(one("type_left"), ints("left"), one("type_right"), ints("right"))
                }
                "motion_reset" -> DualSenseUsb.resetOrientation()
                // the frame that read our input seq, by its RTP timestamp: press to screen
                "frame" -> {
                    val s = (msg["slot"] as? JsonPrimitive)?.content?.toIntOrNull()
                    val q = (msg["seq"] as? JsonPrimitive)?.content?.toLongOrNull()
                    val r = (msg["rtp"] as? JsonPrimitive)?.content?.toLongOrNull()
                    if (s == slot && q != null && r != null) latency.noteAck(q, InputLatencyMeter.rtpMs(r))
                }
            }
        }
    }

    /** the console's rumble being held: it says "this strong until I say otherwise" once */
    private var holding: Job? = null

    private fun remoteRumble(strong: Double, weak: Double, haptics: Boolean) {
        holding?.cancel()
        buzz(strong, weak)
        // haptics turned into rumble stream in on their own; a held one is played on
        if (haptics || (strong <= 0.0 && weak <= 0.0)) return
        holding = scope.launch(Dispatchers.Default) {
            var held = 0L
            while (held < RemoteInput.HOLD_MAX_MS) {
                delay(RemoteInput.AGAIN_MS)
                held += RemoteInput.AGAIN_MS
                buzz(strong, weak)
            }
            buzz(0.0, 0.0)
        }
    }

    /** both motors of the controller, each its own strength, when it has two; else the stronger on the one there is */
    private fun buzz(strong: Double, weak: Double) {
        val s = RemoteInput.amplitude(strong)
        val w = RemoteInput.amplitude(weak)
        if (DualSenseUsb.ready) return DualSenseUsb.setRumble(s, w)
        val pad = GameInput.connectedControllers().firstOrNull()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && pad != null && pad.vibratorManager.vibratorIds.size >= 2) {
                val vm = pad.vibratorManager
                if (s == 0 && w == 0) return vm.cancel()
                val both = android.os.CombinedVibration.startParallel()
                if (s > 0) both.addVibrator(vm.vibratorIds[0], VibrationEffect.createOneShot(RemoteInput.PLAY_MS, s))
                if (w > 0) both.addVibrator(vm.vibratorIds[1], VibrationEffect.createOneShot(RemoteInput.PLAY_MS, w))
                return vm.vibrate(both.combine())
            }
            val v = (if (pad == null) null else @Suppress("DEPRECATION") pad.vibrator.takeIf { it.hasVibrator() }) ?: phoneVibrator() ?: return
            if (s == 0 && w == 0) v.cancel() else v.vibrate(VibrationEffect.createOneShot(RemoteInput.PLAY_MS, maxOf(s, w)))
        }
    }

    private fun rumble(msg: JsonObject) {
        if (!rumbleEnabled) return
        val strong = (msg["strong"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val weak = (msg["weak"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        if (remote) return remoteRumble(strong, weak, (msg["source"] as? JsonPrimitive)?.content == "haptics")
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
                PeerConnection.PeerConnectionState.FAILED -> {
                    fail("The stream dropped. Check the connection to the server.")
                    checkEnded()
                }
                PeerConnection.PeerConnectionState.DISCONNECTED -> {
                    if (!closed) _state.value = StreamState.Connecting
                    checkEnded()
                }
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
        // a held rumble never outlives the stream
        if (holding != null) {
            holding?.cancel()
            buzz(0.0, 0.0)
        }
        // only ours: a newer stream may already have taken the input
        if (input.onChange === onInputChange) input.onChange = null
        sendExecutor.shutdown()
        if (GameFrameClock.meter === latency) GameFrameClock.meter = null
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
        private const val TICK_MS = 8L
        private const val HEARTBEAT_NS = 50_000_000L
        private const val REMOTE_ASK_MS = 3_000L
        private const val NO_PICTURE_MS = 30_000L

        /** one GL context for every game view (the renderer and the decoder share it) */
        val eglBase: EglBase by lazy { EglBase.create() }

        @Volatile private var shared: PeerConnectionFactory? = null

        fun factory(context: Context): PeerConnectionFactory = shared ?: synchronized(this) {
            shared ?: run {
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                        .createInitializationOptions(),
                )
                // the sound out through Android's low-latency path (a short
                // AudioTrack buffer, sized down as it runs); the default asked
                // for the long one, ~100 ms+ of sound behind the picture on a TV
                val audio = JavaAudioDeviceModule.builder(context.applicationContext)
                    .setAudioAttributes(android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_GAME)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build())
                    .setUseLowLatency(true)
                    .setUseStereoOutput(true)
                    .createAudioDeviceModule()
                PeerConnectionFactory.builder()
                    .setAudioDeviceModule(audio)
                    // the hardware decoder noting each frame's RTP time: press to screen
                    .setVideoDecoderFactory(TimedDecoderFactory(eglBase.eglBaseContext))
                    .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
                    .createPeerConnectionFactory()
                    .also { shared = it }
            }
        }

        /** this device's kind for the server: a TV plays as android_tv */
        fun clientKind(isTv: Boolean) = if (isTv) "android_tv" else "android_phone"
    }
}
