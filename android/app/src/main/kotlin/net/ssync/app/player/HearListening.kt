package net.ssync.app.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.ssync.player.HearApiClient
import net.ssync.player.HearResult
import net.ssync.player.HearSessionStatus
import net.ssync.player.HearSound
import net.ssync.player.HearWav
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** where a listen stands */
internal sealed interface HearUi {
    data object Idle : HearUi
    /** the one-time plain statement, shown before the first capture ever (design §7) */
    data object FirstAsk : HearUi
    /** recording, or done recording and waiting on the answer. others: other people's servers are asked by now */
    data class Listening(val searching: Boolean, val others: Boolean = false) : HearUi
    data class Found(val result: HearResult) : HearUi
    /** askedOthers: false when only your own library got the question */
    data class NoMatch(val askedOthers: Boolean) : HearUi
    data object CouldntHear : HearUi
    data class Failed(val why: String, val settings: Boolean = false) : HearUi
}

/**
 * one listen at a time: the microphone, the session on your own server, and
 * what came of it. the Hear page has one, and the page over the lock screen.
 *
 * it never starts by itself. whoever has one starts it for a tap, and ends it
 * the moment its page is gone ([settle], [end]).
 */
internal class HearListening(
    private val scope: CoroutineScope,
    /** the server to ask, null when none answers */
    private val server: suspend () -> PlayerApiClient?,
    /** our own music stops: it would only hear itself */
    private val quiet: () -> Unit,
    private val onDeviceRevoked: () -> Unit,
    /** the server is still being looked for: the microphone doesn't wait for it, the song goes on */
    private val atOnce: Boolean = false,
) {
    var ui by mutableStateOf<HearUi>(HearUi.Idle)
    /** what the microphone hears, for whoever draws it */
    val live = HearLive()
    /** pieces in a row with next to nothing to hear */
    private var hush = 0
    var tooQuiet by mutableStateOf(false)
        private set
    private var recorder: HearRecorder? = null
    private var sessionJob: Job? = null
    // a listen is starting or running: a second tap must not start a second
    // recorder and session alongside it
    private var captureActive = false
    val active: Boolean get() = captureActive

    /** a session on the server. null: it said why in [ui] */
    private suspend fun open(): Pair<PlayerApiClient, String>? {
        val api = server()
        if (api == null) {
            ui = HearUi.Failed("Your SoulSync doesn't answer. Is it on, and is this phone online?")
            return null
        }
        return when (val r = api.hear.createSession()) {
            is MusicApiResult.Success -> if (r.data.isNotBlank()) api to r.data else {
                ui = HearUi.Failed("The server didn't start a hear session.")
                null
            }
            is MusicApiResult.Error -> {
                ui = HearUi.Failed(r.message)
                null
            }
            MusicApiResult.DeviceRevoked -> {
                onDeviceRevoked()
                null
            }
        }
    }

    fun start() {
        if (captureActive) return
        captureActive = true
        sessionJob?.cancel()
        recorder?.stop()
        ui = HearUi.Listening(searching = false)
        live.reset()
        hush = 0
        tooQuiet = false
        quiet()
        val job = scope.launch { listen() }
        sessionJob = job
        job.invokeOnCompletion { if (sessionJob === job) captureActive = false }
    }

    private suspend fun listen() = coroutineScope listen@{
        val opening = async { open() }
        // no session, no microphone: an old server doesn't get it opened for nothing
        if (!atOnce && opening.await() == null) return@listen
        // shared with the recorder thread and the upload loop, which do
        // not live on this coroutine: the first failure anywhere settles
        // the whole listen, and a settled session takes no more chunks
        val captureError = AtomicReference<String?>(null)
        val uploadError = AtomicReference<String?>(null)
        val uploadRevoked = AtomicBoolean(false)
        val sessionSettled = AtomicBoolean(false)
        val segments = Channel<ByteArray>(Channel.UNLIMITED)
        val rec = HearRecorder(
            onSound = ::heard,
            onSegment = { segments.trySend(it) },
            onFinished = {
                segments.close()
                scope.launch { (ui as? HearUi.Listening)?.let { ui = it.copy(searching = true) } }
            },
            onError = { why ->
                // the mic itself failed: say so at once, with its own
                // message, and end the listen (design §5's honesty)
                if (captureError.compareAndSet(null, why)) {
                    segments.close()
                    scope.launch {
                        if (ui is HearUi.Listening) {
                            recorder?.stop()
                            sessionJob?.cancel()
                            ui = HearUi.Failed(why)
                        }
                    }
                }
            },
        )
        recorder = rec
        rec.start()
        val startedAt = System.currentTimeMillis()
        // one segment is always held back: the one in hand when the
        // channel closes is the last, and it goes out marked final.
        // every send's answer is read: a refused chunk (an old server,
        // a revoked device, any error) stops the capture and fails the
        // listen out loud, never a silent gap in the sequence
        val uploadJob = launch {
            val (api, sid) = opening.await() ?: return@launch
            var held: ByteArray? = null
            var seq = 0
            var failed = false
            suspend fun send(bytes: ByteArray, isFinal: Boolean): Boolean =
                when (val r = api.hear.sendChunk(sid, seq, isFinal, HearWav.encode(bytes))) {
                    is MusicApiResult.Success -> {
                        seq++
                        true
                    }
                    is MusicApiResult.Error -> {
                        uploadError.compareAndSet(null, r.message)
                        false
                    }
                    MusicApiResult.DeviceRevoked -> {
                        uploadRevoked.set(true)
                        false
                    }
                }
            for (seg in segments) {
                val prev = held
                if (prev != null && !sessionSettled.get() && captureError.get() == null) {
                    if (!send(prev, false)) {
                        failed = true
                        break
                    }
                }
                held = seg
            }
            // a session that already settled, or a capture the mic gave
            // up on, takes no final chunk
            if (!failed && !sessionSettled.get() && captureError.get() == null && uploadError.get() == null && !uploadRevoked.get()) {
                val last = held
                if (last != null) send(last, true)
                else uploadError.compareAndSet(null, "The microphone gave no sound. Is another app using it?")
            }
            if (uploadError.get() != null || uploadRevoked.get()) rec.stop()
        }
        val open = opening.await()
        if (open == null) {
            rec.stop()
            uploadJob.cancel()
            return@listen
        }
        val (api, sid) = open
        var settled: HearSessionStatus? = null
        var failure: String? = null
        var pollErrors = 0
        val deadline = startedAt + 75_000
        while (isActive && System.currentTimeMillis() < deadline) {
            delay(1_200)
            val micErr = captureError.get()
            if (micErr != null) {
                failure = micErr
                break
            }
            if (uploadRevoked.get()) {
                rec.stop()
                uploadJob.cancel()
                onDeviceRevoked()
                return@listen
            }
            val upErr = uploadError.get()
            if (upErr != null) {
                failure = upErr
                break
            }
            when (val r = api.hear.pollSession(sid)) {
                is MusicApiResult.Success -> {
                    pollErrors = 0
                    val st = r.data
                    var stopLoop = false
                    when (st.state) {
                        "listening" -> Unit
                        // the microphone may still be on, and the page says so
                        "searching_wider" -> (ui as? HearUi.Listening)?.let { ui = it.copy(others = true) }
                        "matched", "no_match", "couldnt_hear", "node_unavailable" -> {
                            // a terminal state ends the capture the moment it lands (design §5)
                            sessionSettled.set(true)
                            rec.stop()
                            settled = st
                            stopLoop = true
                        }
                        else -> {
                            failure = "The server answered with a state Hear doesn't know: '${st.state}'."
                            stopLoop = true
                        }
                    }
                    if (stopLoop) break
                }
                is MusicApiResult.Error -> {
                    // one dropped poll is weather; the same failure three
                    // polls running is the answer, and a plain refusal
                    // (no hear on the server, a refused token) is never
                    // worth waiting out
                    pollErrors++
                    if (r.message == HearApiClient.NOT_ON_SERVER ||
                        r.message == HearApiClient.NOT_SIGNED_IN ||
                        pollErrors >= 3
                    ) {
                        failure = r.message
                        break
                    }
                }
                MusicApiResult.DeviceRevoked -> {
                    rec.stop()
                    uploadJob.cancel()
                    onDeviceRevoked()
                    return@listen
                }
            }
        }
        rec.stop()
        // an answer that's here doesn't wait for a piece still on its way
        uploadJob.cancel()
        if (failure == null && uploadRevoked.get()) {
            onDeviceRevoked()
            return@listen
        }
        val uploadFailure = failure ?: uploadError.get()
        val micFailure = captureError.get()
        val st = settled
        val found = st?.result
        ui = when {
            micFailure != null -> HearUi.Failed(micFailure)
            uploadFailure != null -> HearUi.Failed(uploadFailure)
            failure != null -> HearUi.Failed(failure)
            st == null -> HearUi.Failed("The search took too long. Try again.")
            st.state == "couldnt_hear" -> HearUi.CouldntHear
            st.state == "no_match" -> HearUi.NoMatch(st.networkAsked)
            st.state == "node_unavailable" ->
                HearUi.Failed("Your server can't reach its MetaSync right now. Try again in a while.")
            st.state == "matched" && found != null && !found.tier.equals("none", ignoreCase = true) && found.hasRealIdentity ->
                HearUi.Found(found.copy(micAt = live.since))
            // a "match" with no real title and artist is not an answer:
            // nothing to show, and nothing a request could be sent for
            st.state == "matched" -> HearUi.NoMatch(st.networkAsked)
            else -> HearUi.Failed("Something went wrong.")
        }
    }

    /** on the recorder's own thread, twenty times a second */
    private fun heard(sound: HearSound) {
        if (live.since == 0L) live.since = SystemClock.elapsedRealtime() - PIECE_MS
        live.sound = sound
        hush = if (sound.loud < BARELY) hush + 1 else 0
        val quiet = hush >= HUSH_PIECES
        if (quiet != tooQuiet) tooQuiet = quiet
    }

    /** the button while it listens: enough sound. and once more: never mind */
    fun stop() {
        val now = ui as? HearUi.Listening ?: return
        recorder?.stop()
        if (now.searching) {
            sessionJob?.cancel()
            ui = HearUi.Idle
        } else {
            ui = now.copy(searching = true)
        }
    }

    /** not in front any more: the microphone is off at once, the answer may still come */
    fun micOff() {
        recorder?.stop()
    }

    /** the page is gone: the microphone and the session with it. true: it was listening */
    fun settle(): Boolean {
        val was = ui is HearUi.Listening
        end()
        return was
    }

    fun end() {
        recorder?.stop()
        recorder = null
        sessionJob?.cancel()
        sessionJob = null
        // the slot is freed here, in the same breath: cancellation lands
        // whenever the coroutine gets to it, and by then sessionJob is
        // already null, so the job's invokeOnCompletion guard
        // (sessionJob === job) would skip its reset and leave captureActive
        // set for good, with "try again" silently dead
        captureActive = false
    }

    private companion object {
        const val PIECE_MS = 50L
        const val BARELY = 0.06f
        const val HUSH_PIECES = 50
    }
}
