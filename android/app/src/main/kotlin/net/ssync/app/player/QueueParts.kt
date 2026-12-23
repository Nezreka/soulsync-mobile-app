package net.ssync.app.player

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.QueueMarks

/** what the queue says about itself: songs you picked, and those put there when they ran out */
internal object QueueText {
    fun isSimilar(item: ActivePlayable): Boolean = item.added == QueueMarks.SIMILAR

    /** where "More like this" goes in the list; -1 when nothing was added */
    fun moreFrom(queue: List<ActivePlayable>): Int = queue.indexOfFirst(::isSimilar)

    /** "Up next · 5" counts the songs you picked; only added ones left: "More like this" */
    fun upNext(upcoming: List<ActivePlayable>): String {
        val picked = upcoming.count { !isSimilar(it) }
        return when {
            picked > 0 -> "Up next · $picked"
            upcoming.isNotEmpty() -> "More like this"
            else -> "Up next"
        }
    }

    fun after(queue: List<ActivePlayable>, current: ActivePlayable): List<ActivePlayable> {
        val at = AudioQueueEdit.currentIndex(queue, current.itemType, current.itemId, null)
        return if (at >= 0) queue.drop(at + 1) else queue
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
