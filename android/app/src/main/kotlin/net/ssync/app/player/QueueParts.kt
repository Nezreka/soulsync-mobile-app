package net.ssync.app.player

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.network.VisitPaths
import net.ssync.player.QueueMarks

/** what the queue says about itself: songs you picked, and those put there when they ran out */
internal object QueueText {
    fun isSimilar(item: ActivePlayable): Boolean = item.added == QueueMarks.SIMILAR

    /** where "More like this" goes in the list: above the added songs at its end. -1 when there are none */
    fun moreFrom(queue: List<ActivePlayable>): Int {
        // the DJ's songs go between any others, so they say nothing
        val from = queue.indexOfLast { !isSimilar(it) && it.added != QueueMarks.DJ } + 1
        return (from until queue.size).firstOrNull { isSimilar(queue[it]) } ?: -1
    }

    /** "Up next · 5" counts the songs above it; only added ones left: "More like this" */
    fun upNext(upcoming: List<ActivePlayable>): String {
        val picked = moreFrom(upcoming).let { if (it < 0) upcoming.size else it }
        return when {
            picked > 0 -> "Up next · $picked"
            upcoming.isNotEmpty() -> "More like this"
            else -> "Up next"
        }
    }

    fun after(queue: List<ActivePlayable>, current: ActivePlayable): List<ActivePlayable> {
        val at = AudioQueueEdit.currentIndex(queue, current)
        return if (at >= 0) queue.drop(at + 1) else queue
    }

    /** the server orders songs of this library, and one song has no order */
    fun canOrder(upcoming: List<ActivePlayable>): Boolean = upcoming.count {
        it.itemType == "track" && it.itemId.toIntOrNull() != null && VisitPaths.friendId(it.streamUrl) == null
    } >= 2

    /** how "Order by sound" went */
    enum class Ordered(val line: String) {
        DONE("Ordered by sound"),
        SAME("Nothing to change"),
        NOT_ENOUGH("Not enough songs to order"),
        FAILED("Couldn't order the queue"),
    }

    fun onCast(device: String?): String = "The queue can't be changed while it plays on ${device ?: "your TV"}"

    fun playsNext(title: String) = "\u201C$title\u201D plays next"
    fun moved(title: String) = "\u201C$title\u201D moved"
    fun removed(title: String) = "\u201C$title\u201D removed"
    const val CLEARED = "Cleared what's next"
}

/** where the focus goes when the queue changes under it: rows by name, in the order shown */
internal object QueueFocus {
    /** on a row that's still there it stays; else the one after it, else the one before. null: none are left */
    fun follow(before: List<String>, after: List<String>, row: String): String? {
        val there = after.toHashSet()
        if (row in there) return row
        val at = before.indexOf(row)
        if (at < 0) return after.firstOrNull()
        return before.drop(at + 1).firstOrNull { it in there } ?: before.take(at).lastOrNull { it in there } ?: after.firstOrNull()
    }

    /** the same place in the list, whoever is there now */
    fun place(before: List<String>, after: List<String>, row: String): String? =
        after.getOrNull(before.indexOf(row).coerceIn(0, maxOf(0, after.lastIndex)))
}

/** dragging a row through the list */
internal object QueueDragRules {
    data class Slot(val row: String, val top: Int, val height: Int)

    /**
     * the queue with [row] where it is held: [middle] is its middle on screen,
     * [slots] what the list shows. it changes places with a row once it covers
     * that row's middle, and never goes above the one playing, [now]
     */
    fun moved(queue: List<ActivePlayable>, slots: List<Slot>, row: String, middle: Float, now: String): List<ActivePlayable> {
        val order = queue.map { it.row }
        val from = order.indexOf(row)
        val first = order.indexOf(now) + 1
        if (from < first) return queue
        val rows = slots.filter { order.indexOf(it.row) >= first && it.row != row }
        val to = rows.filter { s ->
            val half = s.top + s.height / 2f
            if (order.indexOf(s.row) < from) middle < half else middle > half
        }.map { order.indexOf(it.row) }
        val target = to.filter { it < from }.minOrNull() ?: to.filter { it > from }.maxOrNull() ?: return queue
        return queue.toMutableList().apply { add(target, removeAt(from)) }
    }

    /** the row it's dropped behind; null at the very top */
    fun above(queue: List<ActivePlayable>, row: String): String? = queue.getOrNull(queue.indexOfFirst { it.row == row } - 1)?.row

    /** a row swiped [shift] to the left (minus) and let go: far enough for it to go */
    fun gone(shift: Float, width: Int): Boolean = width > 0 && -shift > width * 0.35f

    /** how far the list scrolls in a frame, held at an edge: the closer, the faster. minus is up */
    fun scroll(top: Float, bottom: Float, height: Int, edge: Float): Float = when {
        edge <= 0f -> 0f
        top < edge -> -((edge - top) / edge).coerceAtMost(1f)
        bottom > height - edge -> ((bottom - height + edge) / edge).coerceAtMost(1f)
        else -> 0f
    }
}

/** above the first song the music went on with by itself */
@Composable
internal fun MoreLikeThisLabel() {
    Text(
        text = "More like this",
        color = SoulSyncColors.TextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 6.dp),
    )
}
