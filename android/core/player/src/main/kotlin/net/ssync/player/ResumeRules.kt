package net.ssync.player

/** how a play was asked for. the web player's /player rules, number for number */
enum class StartIntent {
    /** as given: a position on the item is an explicit start (a moment, a hand-off). none looks up the saved one */
    AUTO,
    /** a card's saved position: resumes like a tap on a poster (the chip, or the ask sheet) */
    SAVED,
    /** the Resume button: the saved point, never asks */
    RESUME,
    /** Start over: from 0, never asks */
    START_OVER,
}

/** what a start does once the saved point is known */
data class StartPlan(
    val startMs: Long,
    /** "Resumed at ..." chip; 0 is no chip */
    val chipFromMs: Long = 0L,
    /** progress isn't saved below this; 0 is no hold */
    val holdUntilMs: Long = 0L,
    /** show the Resume / Start over sheet instead of starting */
    val ask: Boolean = false,
)

object ResumeRules {
    /** a saved position at or under this is a fresh start (the web engine's RESUME_MIN) */
    const val RESUME_MIN_MS = 15_000L

    /** under this the chip isn't worth showing */
    const val CHIP_MIN_MS = 30_000L

    /** a start over commits after two minutes at most */
    const val HOLD_CAP_MS = 120_000L

    /** how long the chip stays */
    const val CHIP_SHOW_MS = 8_000L

    /**
     * autoplay asking (Settings > ask to resume) never stalls: nobody answers
     * in 10 s and it resumes on its own. the web's ASK_AUTOPLAY_TIMEOUT. a
     * person's own tap waits for them
     */
    const val ASK_AUTOPLAY_TIMEOUT_MS = 10_000L

    /** autoplay's look at the saved spot gets this long, then the next one starts at 0 */
    const val AUTOPLAY_LOOKUP_MS = 1_500L

    /** what keeps a position */
    val RESUMABLE_TYPES = setOf("movie", "episode", "youtube", "home", "audiobook", "podcast_episode")

    /** the saved point to resume from, 0 when there isn't one */
    fun resumePointMs(positionMs: Long, finished: Boolean = false): Long =
        if (!finished && positionMs > RESUME_MIN_MS) positionMs else 0L

    fun resumePointMs(positionSeconds: Double?, finished: Boolean): Long =
        resumePointMs(((positionSeconds ?: 0.0) * 1000.0).toLong(), finished)

    /** 42:10, or 1:02:03 over an hour */
    fun clock(ms: Long): String {
        val s = (ms / 1000L).coerceAtLeast(0L)
        val h = s / 3600L
        val m = (s % 3600L) / 60L
        val sec = s % 60L
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    fun resumeLabel(ms: Long): String = "Resume ${clock(ms)}"

    fun chipLabel(ms: Long): String = "Resumed at ${clock(ms)}"

    fun showsChip(fromMs: Long): Boolean = fromMs >= CHIP_MIN_MS

    /**
     * start over from P: nothing is saved until the position gets back to
     * min(P, 2 min). tap Start over and leave after two seconds, continue
     * watching still says P. watch two minutes (or past P when P is shorter)
     * and the new spot counts. same rule as the web
     */
    fun holdUntilMs(fromMs: Long): Long = if (fromMs > 0L) minOf(fromMs, HOLD_CAP_MS) else 0L

    /**
     * the start, once the saved point is known. a watch party or the live
     * guide plays as given: no chip, no ask, no hold
     */
    fun plan(intent: StartIntent, savedMs: Long, ask: Boolean, partyOrLive: Boolean = false): StartPlan {
        if (partyOrLive) return StartPlan(savedMs.coerceAtLeast(0L))
        val point = resumePointMs(savedMs)
        return when (intent) {
            StartIntent.START_OVER -> StartPlan(0L, holdUntilMs = holdUntilMs(point))
            StartIntent.RESUME -> StartPlan(point)
            StartIntent.AUTO, StartIntent.SAVED -> when {
                point == 0L -> StartPlan(0L)
                ask -> StartPlan(point, ask = true)
                else -> StartPlan(point, chipFromMs = if (showsChip(point)) point else 0L)
            }
        }
    }

    /** how long the ask sheet waits before it resumes on its own; null waits for the person */
    fun askTimeoutMs(autoplay: Boolean): Long? = if (autoplay) ASK_AUTOPLAY_TIMEOUT_MS else null

    /**
     * the saved point for autoplay: a slow, failed or empty lookup is 0, so
     * the next episode starts anyway (from the top) instead of waiting
     */
    suspend fun savedPointOrZero(
        timeoutMs: Long = AUTOPLAY_LOOKUP_MS,
        lookup: suspend () -> Pair<Double, Boolean>?,
    ): Long {
        val saved = try {
            kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { lookup() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        return saved?.let { resumePointMs(it.first, it.second) } ?: 0L
    }

    /**
     * the chip on the now playing sheet: an audiobook can't time it from
     * when the sheet opened, so it's live for the first 8 s of play after
     * the point (a seek away ends it)
     */
    fun chipLive(fromMs: Long, positionMs: Long): Boolean =
        showsChip(fromMs) && positionMs >= fromMs - 2_000L && positionMs < fromMs + CHIP_SHOW_MS

    /** "Play from beginning" in a card's menu: only for something partway through */
    fun offersPlayFromBeginning(itemType: String, owned: Boolean, resumePointMs: Long): Boolean =
        owned && itemType in RESUMABLE_TYPES && resumePointMs > 0L
}

/**
 * the start-over holds, one per item ("movie:12"). a finished or watched
 * save always goes, and lets go of the hold
 */
class StartOverHolds {
    private val until = HashMap<String, Long>()

    @Synchronized
    fun hold(key: String, fromMs: Long) {
        val u = ResumeRules.holdUntilMs(fromMs)
        if (u > 0L) until[key] = u else until.remove(key)
    }

    @Synchronized
    fun clear(key: String) {
        until.remove(key)
    }

    @Synchronized
    fun heldUntil(key: String): Long = until[key] ?: 0L

    /** may a save at [positionMs] go out. reaching the mark lets go for good */
    @Synchronized
    fun allows(key: String, positionMs: Long, finished: Boolean): Boolean {
        val u = until[key] ?: return true
        if (finished || positionMs >= u) {
            until.remove(key)
            return true
        }
        return false
    }
}
