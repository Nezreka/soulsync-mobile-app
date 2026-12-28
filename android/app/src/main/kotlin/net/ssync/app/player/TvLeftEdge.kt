package net.ssync.app.player

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

/**
 * left at the page's left edge. a held left (the remote's auto-repeat) runs to
 * the start of a row and stops there; only a fresh press opens the sidebar.
 * back opens it as always.
 */
internal object TvLeftEdge {
    /** the repeat count of the left key now down; -1 when none is */
    @Volatile
    var heldRepeat: Int = -1

    /** a left press that reached the edge opens the sidebar only when it's a fresh one */
    fun opensSidebar(repeatCount: Int): Boolean = repeatCount <= 0

    /** the sidebar's focus entry: refused while a held left is running */
    fun blocksEntry(): Boolean = !opensSidebar(heldRepeat)

    /** the shell sees every left key on the page */
    fun onLeftKey(down: Boolean, repeatCount: Int) {
        heldRepeat = if (down) repeatCount else -1
    }

    /** an up or a down from the page looks for its next place. the bar beside the page isn't one */
    var upOrDown = false
        private set

    fun <T> upOrDown(move: () -> T): T {
        upOrDown = true
        try {
            return move()
        } finally {
            upOrDown = false
        }
    }
}

/**
 * tv: up and down stay on the page. under a page's last row, high on the screen,
 * the next thing below was the closed sidebar. the shell sent that focus back to
 * the page's first card in sight, a row further up, and so on with every press.
 */
internal fun Modifier.upAndDownStayOnPage(focus: FocusManager): Modifier = onKeyEvent { ev ->
    val way = when (ev.key) {
        Key.DirectionDown -> FocusDirection.Down
        Key.DirectionUp -> FocusDirection.Up
        else -> null
    }
    if (way == null || ev.type != KeyEventType.KeyDown) return@onKeyEvent false
    TvLeftEdge.upOrDown { focus.moveFocus(way) }
    true
}
