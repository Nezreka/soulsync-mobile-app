package net.ssync.app.player

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember

/**
 * a page whose first rows come in late, one by one ([rows]: the ones there now). a list holds on
 * to the row it shows first, so what came in over it went out of sight: Music opened on the
 * stations, and nobody saw what they'd played last. at the top it stays at the top, until [settled]
 */
@Composable
internal fun OpensAtTheTop(list: LazyListState, rows: Set<String>, settled: Boolean) {
    val had = remember(list) { arrayOf(rows) }
    // before the page is laid out with the new row in it
    SideEffect {
        if (had[0] == rows) return@SideEffect
        had[0] = rows
        if (!settled && list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0)
    }
}
