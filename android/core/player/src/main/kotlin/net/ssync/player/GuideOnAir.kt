package net.ssync.player

/**
 * a guide channel moving on: when a program ends, what airs now on the
 * channel's clock and how far into it. a queue plays whole files back to
 * back, and every load starts a few seconds late, so a channel left on for
 * hours fell behind the guide (and behind the web, which keeps the clock).
 * asking the clock at each program change keeps every device on the same
 * minute. the web's tuner (retuneIfDrifted) is the same rule.
 */
object GuideOnAir {
    /** a program on the channel's clock, epoch seconds */
    data class Slot(val start: Long, val end: Long, val type: String, val id: String)

    /** play slots[index], [offsetSec] into it */
    data class Pick(val index: Int, val offsetSec: Long)

    /** this close to its end a program isn't joined: the next one from its top */
    const val TAIL_SEC = 15L

    /** this little way in starts from the top (a load's own few seconds) */
    const val FROM_TOP_SEC = 5L

    fun next(slots: List<Slot>, nowSec: Long, finishedType: String?, finishedId: String?): Pick? {
        val i = slots.indexOfFirst { nowSec >= it.start && nowSec < it.end }
        if (i < 0) {
            // a gap in the schedule: the next thing on, from its top
            val j = slots.indexOfFirst { it.start > nowSec }
            return if (j >= 0) Pick(j, 0L) else null
        }
        val on = slots[i]
        // the one that just finished is still on for a moment (its file ran a
        // little short of its slot), or what's on is nearly over: the one
        // after it, from its top
        val justPlayed = on.type == finishedType && on.id == finishedId
        if (justPlayed || on.end - nowSec <= TAIL_SEC) {
            return if (i + 1 < slots.size) Pick(i + 1, 0L) else null
        }
        val into = nowSec - on.start
        return Pick(i, if (into <= FROM_TOP_SEC) 0L else into)
    }
}
