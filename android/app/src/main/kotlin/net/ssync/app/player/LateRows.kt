package net.ssync.app.player

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch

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

/** tells a row that slipped along because something came in at its front from one somebody moved */
internal class RowStart(private var there: Boolean) {
    fun slipped(card: Int, into: Int, moving: Boolean): Boolean {
        if (there && !moving && card > 0 && into == 0) return true
        there = card == 0 && into == 0
        return false
    }
}

/**
 * a phone's row that stands at its start stays there when something newer comes in at the front.
 * it held on to the card it showed first, so what you watched last on the tv was the one card of
 * Continue Watching that couldn't be seen
 */
@Composable
internal fun StaysAtItsStart(row: LazyListState) {
    LaunchedEffect(row) {
        // a row that comes back where it was left isn't at its start
        val start = RowStart(row.firstVisibleItemIndex == 0 && row.firstVisibleItemScrollOffset == 0)
        snapshotFlow { Triple(row.firstVisibleItemIndex, row.firstVisibleItemScrollOffset, row.isScrollInProgress) }
            .collect { (card, into, moving) -> if (start.slipped(card, into, moving)) row.requestScrollToItem(0) }
    }
}

/** the card the remote came to last, and how many keys there had been by then */
internal class RowRest {
    var card: String? = null
        private set
    var at = -1
        private set

    fun on(key: String) {
        card = key
        at = CardReturn.keys
    }
}

/** what a row does when its cards change: go to its start, and put the remote on [focus] */
internal data class RowTurn(val toStart: Boolean, val focus: String?)

/**
 * Home's first row shows what it had the last time, then what's there now: watched something on
 * another tv, and the newest card came in at the left, half under the sidebar.
 * [card]: the one the remote came to last, [rests]: no key since then, [untouched]: none since
 * Home was opened. [atStart]: the row wasn't moved
 */
internal fun rowTurn(
    before: List<String>, after: List<String>, card: String?, atStart: Boolean, rests: Boolean, untouched: Boolean,
): RowTurn? {
    if (before == after || before.isEmpty() || after.isEmpty()) return null
    val was = before.indexOf(card)
    val now = after.indexOf(card)
    return when {
        // it's gone from under the remote: on to the one in its place
        was >= 0 && now < 0 && rests -> RowTurn(was == 0, after[was.coerceAtMost(after.lastIndex)])
        after.first() == before.first() -> null
        // it was put there when Home opened, and the first one is another now
        was == 0 && untouched -> RowTurn(true, after.first())
        // you're further along, on a card that stays: nothing moves
        was > 0 && now != 0 -> null
        now == 0 || atStart -> RowTurn(true, null)
        else -> null
    }
}

@Composable
internal fun FirstRowTurns(row: LazyListState, id: String?, cards: List<String>, rest: RowRest, fresh: Boolean) {
    val had = remember(id) { arrayOf(cards) }
    val opened = remember { CardReturn.keys }
    val scope = rememberCoroutineScope()
    SideEffect {
        if (had[0] == cards) return@SideEffect
        val turn = rowTurn(
            had[0], cards, rest.card,
            atStart = row.firstVisibleItemIndex == 0 && row.firstVisibleItemScrollOffset == 0,
            rests = rest.at == CardReturn.keys,
            untouched = fresh && opened == CardReturn.keys,
        )
        had[0] = cards
        if (turn == null) return@SideEffect
        if (turn.toStart) row.requestScrollToItem(0)
        val to = turn.focus ?: return@SideEffect
        val keys = CardReturn.keys
        scope.launch {
            // the card has to be laid out first. a key in between: it's yours again
            repeat(12) {
                withFrameNanos { }
                if (rest.card == to || CardReturn.keys != keys) return@launch
                TvReturnFocus.focus("home", 0, to)
            }
        }
    }
}
