package net.ssync.app.player

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.ssync.player.AutoPick
import net.ssync.player.DeviceCaps
import net.ssync.player.FourKQuestion
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayableDecision
import net.ssync.player.PlayerApiClient
import net.ssync.player.StallSignal

/**
 * auto quality for one video on this device (the server's
 * core/player/auto_quality.py): asks with what the decoders can do and the
 * measured speed, puts the 4k question to the person when the server asks
 * it, and remembers which copy and rung to convert. two real stalls within a
 * minute step it down a rung (1080p, 720p, 480p).
 *
 * kept out of VideoPlayerOverlay on purpose: that composable is already huge
 * and the shield's verifier rejects one that grows too far.
 */
class AutoPlayback(
    private val api: PlayerApiClient,
    private val context: Context?,
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
) {
    var pick: AutoPick? = null
        internal set
    private var cap: String? = null
    private val stalls = ArrayDeque<Long>()
    private val ahead = ArrayDeque<Pair<Long, Long>>()
    private var lastSeekAt = 0L
    private var startedAt = now()

    /** the server's choice for this video, null when the person declined the 4k conversion */
    suspend fun decide(itemType: String, itemId: String, part: String?): MusicApiResult<PlayableDecision>? {
        val caps = VideoVolume.caps(context ?: return null)
        var res = api.fetchPlayableAuto(itemType, itemId, caps, part = part, cap = cap,
            confirm4k = FourKAsk.remembered())
        val question = (res as? MusicApiResult.Success)?.data?.needsChoice
        if (question != null) {
            val answer = FourKAsk.ask(question) ?: return null
            res = api.fetchPlayableAuto(itemType, itemId, caps, part = part, cap = cap, confirm4k = answer)
        }
        pick = (res as? MusicApiResult.Success)?.data?.auto
        return res
    }

    fun itemFor(itemId: String): String = pick?.itemId ?: itemId
    fun partFor(part: String?): String? = pick?.fileId ?: part
    fun quality(): String = pick?.takeIf { it.converts }?.quality ?: "original"

    fun seeked() {
        lastSeekAt = now()
        ahead.clear()
    }

    /** the ask that steps down mid-stream: the same file as now, never another
     *  copy (it could sit on a sleeping drive), only converted smaller */
    suspend fun stepDownDecision(itemType: String, itemId: String, part: String?) =
        decide(itemType, itemFor(itemId), partFor(part))

    /** the buffer ahead of the picture, sampled while playing: running thin
     *  (under 4 s) and shrinking for 15 s steps down before it stalls.
     *  [leftMs]: how much of the video is left. with all of that here the buffer
     *  only gets smaller because the video ends */
    fun thinBuffer(aheadMs: Long, leftMs: Long): Boolean {
        if (leftMs >= 0 && aheadMs >= leftMs - 1_000L) {
            ahead.clear()
            return false
        }
        val t = now()
        if (t - lastSeekAt < 10_000L || t - startedAt < 15_000L) return false
        ahead.addLast(t to aheadMs)
        while (ahead.isNotEmpty() && t - ahead.first().first > 20_000L) ahead.removeFirst()
        val first = ahead.firstOrNull() ?: return false
        if (t - first.first < 15_000L || aheadMs >= 4_000L || first.second - aheadMs < 3_000L) return false
        ahead.clear()
        return stepDown()
    }

    /** a buffering moment: true when it's the second real stall in a minute
     *  and there's a lower rung (the caller asks again at the same spot) */
    fun buffering(): Boolean {
        val t = now()
        // a seek or the start filling up, not a stall
        if (t - lastSeekAt < 3_000L || t - startedAt < 5_000L) return false
        StallSignal.stalled()
        while (stalls.isNotEmpty() && t - stalls.first() > 60_000L) stalls.removeFirst()
        stalls.addLast(t)
        if (stalls.size < 2) return false
        stalls.clear()
        return stepDown()
    }

    internal fun capForTest(): String? = cap

    private fun stepDown(): Boolean {
        // a 4k conversion (quality original or 2160p, out_height 2160) steps to
        // 1080p first; anything else unknown counts as 1080p, as before
        val playing = cap ?: pick?.quality?.takeIf { it != "original" }
            ?: if ((pick?.outHeight ?: 0) > 1080) "2160p" else "1080p"
        val lower = RUNGS.getOrNull(RUNGS.indexOf(playing).coerceAtLeast(0) + 1) ?: return false
        cap = lower
        startedAt = now()  // give the new stream time to fill
        return true
    }

    companion object {
        val RUNGS = listOf("2160p", "1080p", "720p", "480p")
    }
}

/** the 4k question, shown by FourKDialogHost wherever the player is */
object FourKAsk {
    private val _open = MutableStateFlow<Pair<FourKQuestion, CompletableDeferred<String?>>?>(null)
    val open: StateFlow<Pair<FourKQuestion, CompletableDeferred<String?>>?> = _open
    @Volatile private var rememberedAnswer: String? = null

    suspend fun ask(q: FourKQuestion): String? {
        val done = CompletableDeferred<String?>()
        _open.value?.second?.complete(null)
        _open.value = q to done
        return try { done.await() } finally { if (_open.value?.second === done) _open.value = null }
    }

    fun answer(a: String?, remember: Boolean) {
        if (remember && a != null) rememberedAnswer = a
        _open.value?.second?.complete(a)
        _open.value = null
    }

    fun remembered(): String? = rememberedAnswer
}
