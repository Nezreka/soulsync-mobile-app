package net.ssync.player

/** how long a "rate it?" stays after something finished, nobody using it */
const val PROMPT_LIFE_MS = 30_000L

/**
 * a "rate it?" lives 30 seconds, then fades away by itself. while someone's
 * using it (focus inside it on a remote, a finger on it, the review sheet
 * opened from it) the clock holds, and it picks up where it was when they
 * move away, not from the start again. the same rules as the web player's
 * prompt-life.ts.
 */
class PromptLife(private val totalMs: Long = PROMPT_LIFE_MS, private val now: () -> Long = System::currentTimeMillis) {
    private var left = totalMs
    private var since: Long? = null
    private val holds = LinkedHashSet<String>()

    /** the clock runs (only when nobody's using it) */
    @Synchronized
    fun start() {
        if (since == null && holds.isEmpty() && left > 0) since = now()
    }

    /** someone's using it: the clock holds */
    @Synchronized
    fun hold(why: String) {
        holds.add(why)
        since?.let { left = (left - (now() - it)).coerceAtLeast(0L) }
        since = null
    }

    /** they moved away: on from where it was */
    @Synchronized
    fun release(why: String) {
        holds.remove(why)
        if (holds.isEmpty()) start()
    }

    @Synchronized
    fun leftMs(): Long = since?.let { (left - (now() - it)).coerceAtLeast(0L) } ?: left

    /** ran out with nobody using it */
    @Synchronized
    fun expired(): Boolean = holds.isEmpty() && leftMs() <= 0L
}

/** each title's clock, kept while the app runs: the credits moving to the end doesn't start it over */
object PromptLives {
    private val lives = LinkedHashMap<String, PromptLife>()

    @Synchronized
    fun of(key: String, now: () -> Long = System::currentTimeMillis): PromptLife =
        lives.getOrPut(key) { PromptLife(now = now) }.also { while (lives.size > 200) lives.remove(lives.keys.first()) }

    @Synchronized
    fun forget() {
        lives.clear()
    }
}
