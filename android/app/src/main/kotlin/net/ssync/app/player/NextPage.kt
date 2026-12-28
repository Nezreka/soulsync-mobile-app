package net.ssync.app.player

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

/** so many things before the end, the next page is asked for */
private const val AHEAD = 24

/** what a list still has below the screen. a lot before it was ever drawn: nothing is asked for then */
internal fun stillBelow(last: Int?, total: Int): Int = if (last == null || total == 0) Int.MAX_VALUE else total - 1 - last

internal fun LazyListState.below(): Int = stillBelow(layoutInfo.visibleItemsInfo.lastOrNull()?.index, layoutInfo.totalItemsCount)

internal fun LazyGridState.below(): Int = stillBelow(layoutInfo.visibleItemsInfo.lastOrNull()?.index, layoutInfo.totalItemsCount)

/**
 * a long list loads on by itself while you scroll. every page is asked for
 * once: if that comes to nothing the button at the end is there for another try.
 * [page] is the page the list has, with whatever makes it another list
 */
@Composable
internal fun LoadsOn(page: Any, more: Boolean, busy: Boolean, below: () -> Int, load: () -> Unit) {
    val nowBusy by rememberUpdatedState(busy)
    val left by rememberUpdatedState(below)
    val go by rememberUpdatedState(load)
    if (more) LaunchedEffect(page) {
        snapshotFlow { !nowBusy && left() <= AHEAD }.first { it }
        go()
    }
}

/** what a list needs to go on: the page it has, whether there's more, and how to get it */
internal class ListEnd(private val page: Any, val more: Boolean, val busy: Boolean, private val sorting: Boolean, val load: () -> Unit) {
    @Composable
    fun LoadsOn(below: () -> Int) = LoadsOn(page, more && !sorting, busy, below, load)
}

/** "1,234 albums" where the server counts them, else what's here so far: "80+ albums" */
internal fun howMany(here: Int, more: Boolean, total: Int?, one: String): String = when {
    !more -> "%,d %s".format(here, if (here == 1) one else one + "s")
    total != null && total > here -> "%,d %ss".format(total, one)
    else -> "%,d+ %ss".format(here, one)
}
