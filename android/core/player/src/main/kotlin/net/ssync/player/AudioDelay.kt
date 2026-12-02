package net.ssync.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * audio sync for a video: the sound moved later (+) or earlier (-). only the
 * server's converter can do it (ffmpeg adelay / atrim), exoplayer has no audio
 * offset, so a set delay always plays through the converter. same rules as
 * the web player (engine.ts setAudioDelay).
 */
object AudioDelay {
    const val MAX_MS = 10_000
    const val STEP_MS = 50

    /** how long after the last press the stream reopens with the new delay */
    const val SETTLE_MS = 800L

    fun clamp(ms: Int): Int = ms.coerceIn(-MAX_MS, MAX_MS)

    /** "&delay=250" for the server, nothing when in sync */
    fun param(ms: Int): String = clamp(ms).let { if (it == 0) "" else "&delay=$it" }

    /** "&audio=2" for the converter, nothing for the first track */
    fun audioParam(index: Int): String = if (index > 0) "&audio=$index" else ""

    /** the small badge on the audio button, like the web's "+150"; null in sync */
    fun badge(ms: Int): String? = when {
        ms > 0 -> "+$ms"
        ms < 0 -> "$ms"
        else -> null
    }

    /** the Sync pill next to Audio & Subs: "Sync", or the set offset like "+150" */
    fun pillLabel(ms: Int): String = badge(ms) ?: "Sync"

    /**
     * where a delay is kept: per file, since a 1080p and a 4k copy of one movie
     * can be out by different amounts. the item only when the server didn't
     * say which file plays.
     */
    fun key(fileId: String?, itemType: String, itemId: String): String =
        if (!fileId.isNullOrBlank()) "delay:file:$fileId" else "delay:$itemType:$itemId"

    /** "In sync", "Sound 150 ms later", "Sound 50 ms earlier" */
    fun describe(ms: Int): String {
        if (ms == 0) return "In sync"
        return "Sound ${kotlin.math.abs(ms)} ms ${if (ms > 0) "later" else "earlier"}"
    }

    /** how the video plays: [quality] is "direct" or a converter quality ("original", "1080p", ...) */
    sealed interface Route {
        /** the progressive converter, which takes the delay */
        data class Converted(val quality: String) : Route
        /** the hls session the quality menu picked (it has no delay) */
        data class Hls(val quality: String) : Route
        /** the file as it is */
        data object Direct : Route
    }

    /**
     * a delay always goes through the converter, at the picked quality (direct
     * play becomes the converter at original). back in sync, it's whatever
     * played before: the picked hls quality, the converter if the file needs
     * it anyway, or the file as it is.
     */
    fun route(delayMs: Int, quality: String, fileNeedsServer: Boolean): Route = when {
        delayMs != 0 -> Route.Converted(if (quality == "direct") "original" else quality)
        quality != "direct" -> Route.Hls(quality)
        fileNeedsServer -> Route.Converted("original")
        else -> Route.Direct
    }
}

/** the delays this device remembers, by [AudioDelay.key]. 0 isn't kept */
class AudioDelayStore(
    private val read: (String) -> String?,
    private val write: (String, String?) -> Unit,
) {
    fun load(key: String): Int = AudioDelay.clamp(read(key)?.toIntOrNull() ?: 0)

    fun save(key: String, ms: Int) {
        val v = AudioDelay.clamp(ms)
        write(key, if (v == 0) null else v.toString())
    }
}

/**
 * the presses: each one moves what's shown at once, the stream only reopens
 * once they stop ([AudioDelay.SETTLE_MS]), so ten presses are one restart.
 */
class AudioDelaySteps(
    private val scope: CoroutineScope,
    private val waitMs: Long = AudioDelay.SETTLE_MS,
    private val apply: (Int) -> Unit,
) {
    private val _pending = MutableStateFlow<Int?>(null)

    /** the delay being dialled in, null when nothing's waiting */
    val pending: StateFlow<Int?> = _pending
    private var job: Job? = null

    /** what to show: the one being dialled in, or [applied] */
    fun shown(applied: Int): Int = _pending.value ?: applied

    fun step(applied: Int, by: Int) = set(shown(applied) + by)

    fun set(ms: Int) {
        val v = AudioDelay.clamp(ms)
        _pending.value = v
        job?.cancel()
        job = scope.launch {
            delay(waitMs)
            _pending.value = null
            apply(v)
        }
    }

    /** the player is closing or the file changed: drop what's waiting */
    fun cancel() {
        job?.cancel()
        _pending.value = null
    }
}
