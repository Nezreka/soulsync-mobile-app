package net.ssync.app.games

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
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

internal const val ENDED = "Session ended."

/** the server says the session is over (state ended, or gone): it was ended, not
 *  dropped. why, in its words when the game stopped by itself (a crash, a restart
 *  of the server); null while it isn't over */
internal fun endedOnServer(r: GamesResult<*>): String? = when (r) {
    is GamesResult.Ok -> (r.data as? GameSession)?.let { if (it.state == "ended") it.stopped ?: ENDED else null }
    is GamesResult.Failed -> if (r.code == 404) ENDED else null
    GamesResult.Revoked -> null
}

private val CLOSED_WAITS_MS = longArrayOf(0, 500, 3_000)

/**
 * the server closed the stream: why, in words. asked at once: one that's restarting
 * can only say so for a moment. soon after, a game that closed itself is through its
 * door as well. null when nobody is there any more: it says why once it's back, like
 * after a lost connection
 */
internal suspend fun whyClosed(ask: suspend () -> GamesResult<*>): String? {
    for (wait in CLOSED_WAITS_MS) {
        delay(wait)
        val r = ask()
        endedOnServer(r)?.let { return it }
        if (r is GamesResult.Failed && r.away) return null
    }
    return "This stream was closed. The game may be open on another screen."
}

/** where a game stream is */
sealed interface StreamState {
    data object Connecting : StreamState
    data object Live : StreamState
    /** the network took it away: it's being made again, the last picture still up */
    data object Reconnecting : StreamState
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
    val jitterMs: Double = 0.0,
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
    val codec: String? = null,
    val hdr: Boolean = false,
    /** how many speakers' worth of sound is playing */
    val channels: Int = 2,
)

/**
 * One play session's stream: the server-hosted game over WebRTC, as the web
 * player's use-games-webrtc.ts: recv-only H.264 video and Opus audio, and
 * an unordered, no-retransmit data channel carrying input the moment it
 * changes (again one tick later, and a 50 ms heartbeat for loss), rumble and
 * the host's frame echo back ([InputLatencyMeter]), and a once-a-second loss /
 * round-trip report the host sets its bitrate by.
 *
 * One connection ([Link]) at a time. One the network took away is made again:
 * the game is still there ([keepConnected]).
 */
class GameStream(
    private val context: Context,
    private val api: GamesApiClient,
    private val sessionId: String,
    private val input: GameInput,
    private val scope: CoroutineScope,
    private val shortAudioBuffer: Boolean,
    private val syncPlayback: Boolean,
    /** how a PC's surround sound is packed; null: two channels */
    private val surround: net.ssync.player.SurroundSound? = null,
) {
    private val _state = MutableStateFlow<StreamState>(StreamState.Connecting)
    val state: StateFlow<StreamState> = _state
    private val _stats = MutableStateFlow(StreamStats())
    val stats: StateFlow<StreamStats> = _stats

    /** the controller slot (1 the player, 2-4 co-op) and the handoff epoch the host fences on */
    @Volatile var slot = 1
    @Volatile var epoch = 1
    @Volatile var rumbleEnabled = true
    /** told which input packets the other end reads, each time it answers */
    @Volatile var onAnswer: ((Int) -> Unit)? = null
    /** the player's own controller should shake, and nothing here can make it */
    @Volatile var onStill: ((android.view.InputDevice) -> Unit)? = null
    /** told once each time a PC's stream was too much for the network and came back smaller: the lines it had, and has */
    @Volatile var onEased: ((was: Int, now: Int) -> Unit)? = null
    private var easedN = 0

    /** a paired PS5 or PC (its bridge on the other end), not a game this server runs */
    private val remote = GamesApiClient.isRemotePlay(sessionId)
    /** a PC, which is told what each controller is. a console knows one kind, and wants its motion */
    @Volatile var pc = false
    /** keys, clicks and fingers: one list for all of them, the other end takes each number once */
    internal val presses = PressLog(scope, ::message)

    @Volatile private var link: Link? = null
    @Volatile private var sink: TimedSink? = null
    private val latency = InputLatencyMeter()
    private val jobs = mutableListOf<Job>()
    @Volatile private var closed = false
    /** close() and the next connection's hand-over, one at a time */
    private val lock = Any()

    fun start(renderer: VideoSink) {
        sink = TimedSink(renderer) { link?.pictured() }
        GameFrameClock.clear()
        GameFrameClock.meter = latency
        input.onChange = onInputChange
        jobs += scope.launch(Dispatchers.IO) { keepConnected() }
        jobs += scope.launch(Dispatchers.Default) { inputLoop() }
        jobs += scope.launch(Dispatchers.IO) { padLoop() }
        if (remote) jobs += scope.launch(Dispatchers.IO) { remoteLoop() }
    }

    /** how a connection ended */
    private sealed interface End {
        /** the network's doing: worth another go */
        data object Lost : End
        /** nothing to go back to, or someone has to choose */
        class Final(val state: StreamState) : End
    }

    private fun failed(message: String) = End.Final(StreamState.Failed(message))

    private suspend fun keepConnected() {
        var lostAt = 0L
        var tries = 0
        while (!closed) {
            val again = lostAt != 0L
            val l = Link(again)
            synchronized(lock) { if (!closed) link = l }
            val end = try {
                l.play {
                    // on screen: whatever went wrong before is over
                    lostAt = 0L
                    tries = 0
                    if (!closed) _state.value = StreamState.Live
                }
            } finally {
                l.close()
            }
            if (closed) return
            if (end is End.Final) {
                _state.value = end.state
                return
            }
            val now = android.os.SystemClock.elapsedRealtime()
            if (lostAt == 0L) lostAt = now
            if (now - lostAt > RECONNECT_FOR_MS) {
                _state.value = StreamState.Failed("The connection was lost and didn't come back.")
                return
            }
            _state.value = StreamState.Reconnecting
            delay(RECONNECT_WAITS_MS[minOf(tries, RECONNECT_WAITS_MS.lastIndex)])
            tries++
        }
    }

    /** one WebRTC connection, from its offer to whatever ends it */
    private inner class Link(private val again: Boolean) {
        private val job = SupervisorJob(scope.coroutineContext[Job])
        private val work = CoroutineScope(Dispatchers.IO + job)
        private val over = CompletableDeferred<End>()
        private val picture = CompletableDeferred<Unit>()
        private var conn: PeerConnection? = null
        private var channel: DataChannel? = null
        @Volatile private var track: VideoTrack? = null
        @Volatile private var sound: org.webrtc.AudioTrack? = null
        /** a PC's surround sound out of every speaker; null: WebRTC plays its two channels */
        @Volatile private var speakers: SurroundOut? = null
        /** nothing touches the connection once it's let go, nor while it is. WebRTC's
         *  own callbacks never take this: closing waits for them */
        private val using = Any()
        @Volatile private var gone = false
        private val closing = Any()
        /** the host reads how far a trigger is pulled. null until it answered */
        @Volatile private var packets: Boolean? = if (remote) true else null
        @Volatile private var hint: String? = null
        @Volatile private var hungUp = false
        private var away: Job? = null

        fun pictured() {
            if (!picture.isCompleted) picture.complete(Unit)
        }

        fun end(how: End) {
            over.complete(how)
        }

        suspend fun play(onLive: () -> Unit): End {
            // a try that gets nowhere makes room for the next: the network may only just be back
            val began = withTimeoutOrNull(if (again) TRY_MS else FIRST_TRY_MS) {
                connect() ?: select<End?> { over.onAwait { it }; picture.onAwait { null } }
            }
            if (began != null) return began
            if (!picture.isCompleted) {
                if (again) return End.Lost
                return failed("Connected, but no picture came. " +
                    if (remote) "Check that it's awake and nobody else is playing on it, then try again." else "Try again.")
            }
            onLive()
            return over.await()
        }

        /** what stopped it, or null: the offer is answered and the network's turn is next */
        private suspend fun connect(): End? {
            val cfg = when (val r = api.iceConfig(sessionId)) {
                is GamesResult.Ok -> r.data
                is GamesResult.Failed -> return refused(r)
                GamesResult.Revoked -> return failed(SIGNED_OUT)
            }
            if (!cfg.nativeHost) {
                // an older server gives no reason for a game that went with its restart
                val words = if (again) "The game isn't running any more." else "This server can't stream games right now."
                return End.Final(StreamState.Unavailable(cfg.unavailableReason ?: words))
            }
            val made = factory(context).createPeerConnection(config(cfg), observer) ?: return failed("Couldn't open a stream")
            // close() can land while this runs (leaving, the app going to the
            // background): a connection made after it is let go here, never leaked
            synchronized(using) {
                if (gone) {
                    made.dispose()
                    return End.Lost
                }
                conn = made
            }
            val sdp = offer(made, cfg.webrtc?.dataChannel?.label?.takeIf { it.isNotBlank() } ?: "soulsync-input")
                ?: return failed("Couldn't start the stream")
            // Sync mode groups the tracks for WebRTC's ongoing clock correction.
            // Responsive mode keeps video independent of the Android audio path.
            val answer = when (val r = api.offer(sessionId, sdp, audioSync = syncPlayback, nativeSync = syncPlayback)) {
                is GamesResult.Ok -> r.data
                is GamesResult.Failed -> return refused(r)
                GamesResult.Revoked -> return failed(SIGNED_OUT)
            }
            if (!answer.ok || answer.sdp.isNullOrBlank()) {
                if (answer.simulated) return End.Final(StreamState.Unavailable(answer.error ?: "No game host is running for this session."))
                return if (again) End.Lost else failed(answer.error ?: "The game host didn't answer")
            }
            packets = remote || answer.inputVersion >= 2
            presses.answered(answer.inputVersion)
            onAnswer?.invoke(answer.inputVersion)
            hint = answer.networkHint
            // a bridge that answers with two channels after all: WebRTC plays them itself
            if (speakers != null && "multiopus" !in answer.sdp.orEmpty()) {
                speakers?.close()
                speakers = null
            }
            val fits = use { setRemote(it, SessionDescription(SessionDescription.Type.ANSWER, answerFor(answer.sdp.orEmpty()))) }
            if (fits?.await() != true) return failed("The game host's answer didn't fit")
            work.launch { statsLoop() }
            return null
        }

        /** no answer from the server is the network's doing when it answered before; a no is a no */
        private suspend fun refused(r: GamesResult.Failed): End = when {
            again && (r.code == 0 || r.code >= 500) -> End.Lost
            again -> failed(endedOnServer(asked()) ?: r.message)
            else -> failed(r.message)
        }

        private fun config(cfg: net.ssync.player.IceConfig): PeerConnection.RTCConfiguration {
            val servers = cfg.iceServers.mapNotNull { s ->
                val urls = s.urlList()
                if (urls.isEmpty()) null else PeerConnection.IceServer.builder(urls).apply {
                    s.username?.let { setUsername(it) }
                    s.credential?.let { setPassword(it) }
                }.createIceServer()
            }
            return PeerConnection.RTCConfiguration(servers).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
                rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
                // A capacity, not a playout target. NetEq still adapts to packet arrival.
                audioJitterBufferMaxPackets = if (shortAudioBuffer) 10 else 25
                audioJitterBufferFastAccelerate = true
            }
        }

        /** the tracks, the input channel and the offer, set on the connection: its sdp */
        private suspend fun offer(made: PeerConnection, label: String): String? {
            val asked = use {
                for (kind in listOf(org.webrtc.MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, org.webrtc.MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO)) {
                    it.addTransceiver(kind, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY))
                }
                channel = it.createDataChannel(label, DataChannel.Init().apply { ordered = false; maxRetransmits = 0 })
                    ?.also { ch -> ch.registerObserver(channelObserver) }
                createOffer(it)
            }
            val offer = asked?.await() ?: return null
            val stereo = StreamOffer.stereo(offer.description)
            // asked for only once there's something to play it on
            val out = surround?.let(SurroundOut::open)
            if (out != null) {
                val every = StreamOffer.surround(stereo, surround!!)
                speakers = out
                if (every != stereo && use { setLocal(it, SessionDescription(offer.type, every)) }?.await() == true) return every
                speakers = null
                out.close()
            }
            if (use { setLocal(it, SessionDescription(offer.type, stereo)) }?.await() == true) return stereo
            // it won't have its offer changed: one channel is better than none
            return offer.description.takeIf { use { setLocal(it, offer) }?.await() == true }
        }

        /** [what] on the connection, or null once it's let go */
        private fun <T> use(what: (PeerConnection) -> T): T? = synchronized(using) { if (gone) null else conn?.let(what) }

        /** the input packets it takes: v2, or the words every host reads. null: it hasn't said yet */
        val takesPackets: Boolean? get() = packets

        fun send(data: ByteArray, binary: Boolean): Boolean = synchronized(using) {
            val ch = channel?.takeIf { !gone && it.state() == DataChannel.State.OPEN } ?: return false
            runCatching { ch.send(DataChannel.Buffer(ByteBuffer.wrap(data), binary)) }.getOrDefault(false)
        }

        fun send(text: String) = send(text.toByteArray(Charsets.UTF_8), false)

        /** closing waits for WebRTC's threads: never while holding what a send waits for.
         *  whoever asks second waits too: the next decoder needs this one off the surface */
        fun close() = synchronized(closing) {
            synchronized(using) {
                if (gone) return
                gone = true
            }
            job.cancel()
            stopRumble()
            val s = sink
            track?.let { t -> if (s != null) runCatching { t.removeSink(s) } }
            track = null
            speakers?.let { out ->
                sound?.let { t -> runCatching { t.removeSink(out) } }
                out.close()
            }
            sound = null
            speakers = null
            runCatching { channel?.unregisterObserver(); channel?.close(); channel?.dispose() }
            runCatching { conn?.close(); conn?.dispose() }
            channel = null
            conn = null
        }

        private suspend fun statsLoop() {
            val reader = StreamStatsReader()
            while (true) {
                delay(1000)
                val asked = CompletableDeferred<org.webrtc.RTCStatsReport>()
                use { it.getStats { report -> asked.complete(report) } } ?: return
                val now = reader.read(asked.await())
                // the host sets its bitrate by these: this second's loss, the round trip, and
                // recv_kbps: the video that got through, the link's real size when a queue builds
                send("{\"type\":\"net\",\"loss_pct\":${now.lossPct},\"rtt_ms\":${now.rttMs},\"recv_kbps\":${now.bitrateKbps},\"jitter_ms\":${now.jitterMs}}")
                val shown = now.copy(
                    inputMs = latency.percentile(0.5), host = _stats.value.host, synced = syncPlayback, channels = speakers?.channels ?: 2,
                )
                _stats.value = shown
                if (remote) continue // no game host of ours to report on
                val response = api.telemetry(sessionId, telemetry(shown, latency.percentile(0.9)))
                if (response is GamesResult.Ok) _stats.value = _stats.value.copy(host = response.data.telemetry?.host)
            }
        }

        private val channelObserver = object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit
            override fun onStateChange() {
                if (gone || channel?.state() != DataChannel.State.CLOSED) return
                // closed by the server, not lost: the game was opened on another
                // screen, or it ended. taking it back unasked would have the two fight over it
                hungUp = true
                away?.cancel()
                stopRumble()
                work.launch { end(whyClosed(::asked)?.let(::failed) ?: End.Lost) }
            }

            override fun onMessage(buffer: DataChannel.Buffer) {
                if (buffer.binary || gone) return
                val bytes = ByteArray(buffer.data.remaining()).also { buffer.data.get(it) }
                heard(String(bytes, Charsets.UTF_8))
            }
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
                val heard = receiver?.track() as? org.webrtc.AudioTrack
                val out = speakers
                if (heard != null && out != null) {
                    // its own two channels turned down: they'd play a second time under all of them
                    sound = heard
                    heard.setVolume(0.0)
                    heard.addSink(out)
                }
                val t = receiver?.track() as? VideoTrack ?: return
                track = t
                sink?.let { t.addSink(it) }
            }

            override fun onIceCandidate(candidate: IceCandidate?) {
                val c = candidate ?: return
                work.launch { api.ice(sessionId, c.sdp, c.sdpMid.orEmpty()) }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                if (hungUp) return
                away?.cancel()
                when (newState) {
                    // never there: another go would end the same way. it says what's likely in the way
                    PeerConnection.PeerConnectionState.FAILED ->
                        end(if (picture.isCompleted || again) End.Lost else failed(hint ?: NETWORK_FAILED))
                    // it often comes back by itself in a second; past that, a new one is
                    // quicker than WebRTC giving up on this one (half a minute)
                    PeerConnection.PeerConnectionState.DISCONNECTED -> {
                        stopRumble()
                        away = work.launch { delay(DISCONNECTED_FOR_MS); end(End.Lost) }
                    }
                    else -> Unit
                }
            }
        }
    }

    /** a bridge has no say in audio_sync: the answer is split here when low latency is on */
    private fun answerFor(sdp: String) = if (remote && !syncPlayback) RemoteInput.soundApart(sdp) else sdp

    /** a game stopped from Server Activity, or ended anywhere else: it ended, it didn't break */
    private suspend fun asked(): GamesResult<*> = if (remote) api.remoteSession(sessionId) else api.session(sessionId)

    /** what a PC should take that player's controller for ([GameInput.kind]) */
    private fun kindOf(player: Int?): Int? = if (pc) input.kind(player) else PadKind.XBOX

    /** a DualSense on a cable: how it's turned and who touches its touchpad to whoever has a use for
     *  it, about 100 times a second, and a rumble nobody renewed stops */
    private suspend fun padLoop() {
        val fingers = TouchpadFingers { action, id, x, y ->
            val msg = "{\"type\":\"touchpad\",\"action\":\"$action\",\"pointer_id\":$id,\"x\":$x,\"y\":$y}"
            if (action == "move") message(msg) else presses.add("finger $id", action == "down", msg)
        }
        while (!closed) {
            delay(if (!DualSenseUsb.ready) 250 else if (remote) 8 else 50)
            DualSenseUsb.tick()
            if (!remote) continue // an emulated console shakes it, and knows nothing of the rest
            // its cable is out, it's an Xbox one now, or the menu, the mouse or the keyboard has it
            val quiet = !DualSenseUsb.ready || input.muted || GameInputHook.menuOpen
            if (quiet || (pc && (kindOf(null) ?: 0) and PadKind.MOTION == 0)) {
                fingers.read(emptyList())
                input.touchpadPressed = false
                continue
            }
            val now = DualSenseUsb.read() ?: continue
            fingers.read(now.fingers)
            input.touchpadPressed = now.pressed
            fun of(v: FloatArray) = v.joinToString(",", "[", "]")
            link?.send("{\"type\":\"motion\",\"gyro\":${of(now.gyro)},\"accel\":${of(now.accel)},\"orient\":${of(now.orient)}}")
        }
    }

    /** a console says why it stopped (its passcode, someone else playing) to
     *  the server, not on the stream: ask, and say it in its own words */
    private suspend fun remoteLoop() {
        while (!closed) {
            delay(REMOTE_ASK_MS)
            when (val r = api.remoteSession(sessionId)) {
                is GamesResult.Ok -> r.data.stopped?.let { return stop(it) }
                is GamesResult.Failed -> if (r.code == 404) return stop(ENDED)
                GamesResult.Revoked -> return
            }
        }
    }

    private fun stop(message: String) {
        link?.end(failed(message))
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
        runCatching { sendExecutor.execute { link?.send(json) } }
    }

    /** what the host last heard of one player here */
    private class Said {
        var mask = -1
        var kind = PadKind.XBOX
        var axes = NOTHING
        var pull = NOTHING
        var seq = 0L
        var atNs = 0L
        var again = false
    }

    private val said = HashMap<Int, Said>()
    private var seq = 0L
    private val openedAt = System.currentTimeMillis()

    /** the input now; [change] gives it a new seq that's timed press to screen */
    private fun sendInput(change: Boolean) {
        val to = link ?: return
        synchronized(sendLock) {
            seq = firstSeq(seq, openedAt, to.takesPackets)
            say(to, slot, input.mask(), input.axes(), input.triggers(), change, kindOf(null))
            val others = input.others()
            for (p in others) say(to, p.slot, p.mask, p.axes, p.triggers, change, kindOf(p.slot))
            // a controller that left lets go of what it held
            if (said.size > others.size + 1) {
                val left = said.keys.filter { s -> s != slot && others.none { it.slot == s } }
                for (s in left) {
                    say(to, s, 0, IntArray(4), IntArray(2), change)
                    said.remove(s)
                }
            }
        }
    }

    /** [kindNow] null: that controller is gone, and lets go as what it was */
    private fun say(to: Link, slot: Int, mask: Int, axes: IntArray, pull: IntArray, change: Boolean, kindNow: Int? = null) {
        val s = said.getOrPut(slot) { Said() }
        val now = System.nanoTime()
        val kind = kindNow ?: s.kind
        val changed = mask != s.mask || kind != s.kind || !axes.contentEquals(s.axes) || !pull.contentEquals(s.pull)
        val next = when {
            changed -> ++seq
            change -> return
            s.again -> s.seq // the same one again
            now - s.atNs >= HEARTBEAT_NS -> ++seq
            else -> return
        }
        val sent = if (to.takesPackets == true) to.send(RemoteInput.packet(slot, mask, axes, next, epoch, pull, kind).array(), true)
        else to.send("{\"slot\":$slot,\"buttons_mask\":$mask,\"axes\":[${axes.joinToString(",")}],\"seq\":$next,\"epoch\":$epoch}")
        // not connected yet, or not any more: it's still to say
        if (!sent) return
        // the first word of a connection is "nothing is held", not a press: timed,
        // it was the start of the stream, and the menu said 474 ms until someone played
        if (changed && s.atNs != 0L && slot == this.slot) latency.noteSent(next, now)
        s.again = changed
        s.mask = mask
        s.kind = kind
        s.axes = axes
        s.pull = pull
        s.seq = next
        s.atNs = now
    }

    private suspend fun inputLoop() {
        while (!closed) {
            sendInput(change = false)
            delay(TICK_MS)
        }
    }

    private fun telemetry(now: StreamStats, inputP90: Int?): JsonObject = buildJsonObject {
        put("rtt_ms", now.rttMs)
        put("fps", now.fps)
        put("bitrate_kbps", now.bitrateKbps)
        put("packet_loss_pct", now.lossPct)
        put("jitter_ms", now.jitterMs)
        now.decodeMs?.let { put("decode_ms", it) }
        now.concealedPct?.let { put("audio_concealed_pct", it.coerceIn(0.0, 100.0)) }
        now.inputMs?.let { put("input_latency_ms", it) }
        inputP90?.let { put("input_latency_p90_ms", it) }
        now.audioBufferMs?.let { put("audio_buffer_ms", it) }
        now.videoBufferMs?.let { put("video_buffer_ms", it) }
        now.dropped?.let { put("frames_dropped", it) }
    }

    /** what the host or the bridge says on the input channel */
    private fun heard(text: String) {
        val msg = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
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
            // the color a game gives the controller's light, said once a second
            "light" -> if (remote) {
                fun one(k: String) = ((msg[k] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0) and 0xFF
                DualSenseUsb.setLight((one("r") shl 16) or (one("g") shl 8) or one("b"))
            }
            // said a few times over: one of them may get lost
            "eased" -> {
                fun n(k: String) = (msg[k] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
                if (n("n") != easedN) {
                    easedN = n("n")
                    onEased?.invoke(n("was"), n("height"))
                }
            }
            // the frame that read our input seq, by its RTP timestamp: press to screen
            "frame" -> {
                val s = (msg["slot"] as? JsonPrimitive)?.content?.toIntOrNull()
                val q = (msg["seq"] as? JsonPrimitive)?.content?.toLongOrNull()
                val r = (msg["rtp"] as? JsonPrimitive)?.content?.toLongOrNull()
                if (s == slot && q != null && r != null) latency.noteAck(q, InputLatencyMeter.rtpMs(r))
            }
        }
    }

    /** each player's rumble being held: a game says "this strong until I say otherwise" once */
    private val holding = java.util.concurrent.ConcurrentHashMap<Int, Job>()

    private fun rumble(msg: JsonObject) {
        if (!rumbleEnabled) return
        fun strength(k: String) = (msg[k] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val strong = strength("strong")
        val weak = strength("weak")
        val player = (msg["slot"] as? JsonPrimitive)?.content?.toIntOrNull() ?: slot
        holding.remove(player)?.cancel()
        buzz(player, strong, weak)
        // haptics turned into rumble stream in on their own; a held one is played on
        val haptics = (msg["source"] as? JsonPrimitive)?.content == "haptics"
        if (haptics || (strong <= 0.0 && weak <= 0.0)) return
        holding[player] = scope.launch(Dispatchers.Default) {
            var held = 0L
            while (held < RemoteInput.HOLD_MAX_MS) {
                delay(RemoteInput.AGAIN_MS)
                held += RemoteInput.AGAIN_MS
                buzz(player, strong, weak)
            }
            buzz(player, 0.0, 0.0)
        }
    }

    /** a held rumble never outlives the stream */
    private fun stopRumble() {
        for (player in holding.keys.toList()) {
            holding.remove(player)?.cancel()
            buzz(player, 0.0, 0.0)
        }
    }

    /** both motors of [player]'s controller, each its own strength, when it has two; else the stronger on the one there is */
    private fun buzz(player: Int, strong: Double, weak: Double) {
        val s = RemoteInput.amplitude(strong)
        val w = RemoteInput.amplitude(weak)
        val mine = player == slot
        val pad = padOf(player)
        if (pad == null && !mine) return
        if (DualSenseUsb.ready && DualSenseUsb.shakesFor(mine, pad?.let(DualSenseUsb::isOne), padOf(slot)?.let(DualSenseUsb::isOne)))
            return DualSenseUsb.setRumble(s, w)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && pad != null && pad.vibratorManager.vibratorIds.size >= 2) {
                val vm = pad.vibratorManager
                if (s == 0 && w == 0) return vm.cancel()
                val both = android.os.CombinedVibration.startParallel()
                if (s > 0) both.addVibrator(vm.vibratorIds[0], VibrationEffect.createOneShot(RemoteInput.PLAY_MS, s))
                if (w > 0) both.addVibrator(vm.vibratorIds[1], VibrationEffect.createOneShot(RemoteInput.PLAY_MS, w))
                return vm.vibrate(both.combine())
            }
            // the controller's own motor when it has one, else the phone's
            val v = (if (pad == null) null else @Suppress("DEPRECATION") pad.vibrator.takeIf { it.hasVibrator() })
                ?: (if (mine) phoneVibrator()?.takeIf { it.hasVibrator() } else null)
            if (v == null) {
                // "stop" alone is no rumble: some games say it at every start
                if (mine && pad != null && (s > 0 || w > 0)) onStill?.invoke(pad)
                return
            }
            if (s == 0 && w == 0) v.cancel() else v.vibrate(VibrationEffect.createOneShot(RemoteInput.PLAY_MS, maxOf(s, w)))
        }
    }

    /** what that player holds. this screen's own, before anything is pressed: the first one here */
    private fun padOf(player: Int): android.view.InputDevice? =
        input.padOf(if (player == slot) null else player)?.let(android.view.InputDevice::getDevice)
            ?: if (player == slot) GameInput.connectedControllers().firstOrNull() else null

    private fun phoneVibrator(): Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun close() {
        val last = synchronized(lock) {
            if (closed) return
            closed = true
            link
        }
        jobs.forEach { it.cancel() }
        // only ours: a newer stream may already have taken the input
        if (input.onChange === onInputChange) input.onChange = null
        presses.clear()
        sendExecutor.shutdown()
        if (GameFrameClock.meter === latency) GameFrameClock.meter = null
        last?.close()
        stopRumble()
    }

    // ── sdp helpers: WebRTC's callbacks as something to wait for ─────────
    private fun createOffer(conn: PeerConnection): Deferred<SessionDescription?> {
        val made = CompletableDeferred<SessionDescription?>()
        conn.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) { made.complete(desc) }
            override fun onCreateFailure(error: String?) { made.complete(null) }
            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String?) = Unit
        }, MediaConstraints())
        return made
    }

    private fun setLocal(conn: PeerConnection, desc: SessionDescription): Deferred<Boolean> =
        CompletableDeferred<Boolean>().also { conn.setLocalDescription(setObserver(it), desc) }

    private fun setRemote(conn: PeerConnection, desc: SessionDescription): Deferred<Boolean> =
        CompletableDeferred<Boolean>().also { conn.setRemoteDescription(setObserver(it), desc) }

    private fun setObserver(done: CompletableDeferred<Boolean>) = object : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetSuccess() { done.complete(true) }
        override fun onSetFailure(error: String?) { done.complete(false) }
    }

    companion object {
        /**
         * an older host counts a game's input through every connection to it: back
         * from the home screen, or on another device, the new count started at 1 and
         * all of it was "late". from the clock it's always past the last one. a host
         * that reads packets starts over with each connection, and has 32 bits: a
         * count from the clock doesn't fit, and the time from press to picture goes
         * by it. so not before the host said which it is (null)
         */
        internal fun firstSeq(seq: Long, openedAt: Long, readsPackets: Boolean?): Long =
            if (readsPackets == false) maxOf(seq, openedAt) else seq

        private const val TICK_MS = 8L
        private const val HEARTBEAT_NS = 50_000_000L
        private const val REMOTE_ASK_MS = 3_000L
        /** the first connection's time to a picture (a PS5 takes its own), and a later one's */
        private const val FIRST_TRY_MS = 30_000L
        private const val TRY_MS = 10_000L
        private const val DISCONNECTED_FOR_MS = 2_500L
        /** how long a lost connection is made again, and the waits between tries */
        private const val RECONNECT_FOR_MS = 90_000L
        private val RECONNECT_WAITS_MS = longArrayOf(0, 1_000, 2_000, 4_000, 5_000)
        private const val NETWORK_FAILED = "The stream couldn't connect over the network. If SoulSync runs in Docker, publish a UDP " +
            "port range and set it in Settings > Connections > Games > Stream UDP ports, or use host networking."
        private const val SIGNED_OUT = "This device was signed out"
        private val NOTHING = IntArray(0)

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
