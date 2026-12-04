package net.ssync.app.player

/**
 * auto quality on the device: a video that keeps stalling steps down one rung
 * (original, 1080p, 720p, 480p) instead of spinning. only real stalls count:
 * the buffering after a start, a seek or a switch is the player filling up,
 * not the connection running dry. never steps back up by itself, and a
 * quality picked by hand is left alone (the overlay checks that)
 */
class AutoQualityStepper(
    private val windowMs: Long = 60_000L,
    private val stallsToStep: Int = 2,
    private val settleMs: Long = 10_000L,
) {
    private val stalls = ArrayDeque<Long>()
    private var settledAt = Long.MIN_VALUE / 2
    private var playedSinceSettle = false

    /** a start, a seek or a switch: the buffering after it isn't a stall */
    fun settle(now: Long) {
        settledAt = now
        playedSinceSettle = false
    }

    /** the player is ready and playing */
    fun ready(now: Long) {
        if (now - settledAt >= 0) playedSinceSettle = true
    }

    /** the player ran dry: the rung to step to, or null to wait */
    fun onStall(now: Long, current: String): String? {
        if (!playedSinceSettle || now - settledAt < settleMs) return null
        playedSinceSettle = false
        stalls.addLast(now)
        while (stalls.isNotEmpty() && stalls.first() < now - windowMs) stalls.removeFirst()
        if (stalls.size < stallsToStep) return null
        val next = nextRung(current) ?: return null
        stalls.clear()
        settle(now)
        return next
    }

    companion object {
        fun nextRung(current: String): String? = when (current) {
            "direct", "original" -> "1080p"
            "1080p" -> "720p"
            "720p" -> "480p"
            else -> null
        }
    }
}
