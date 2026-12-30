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
 * left at the page's left edge. a held left (the remote's auto-repeat) and quick
 * clicks run to the start of a row and stop there; a left after a short rest
 * opens the sidebar. back opens it as always.
 */
internal object TvLeftEdge {
    /** the repeat count of the left key now down; -1 when none is */
    @Volatile
    private var heldRepeat: Int = -1

    /** this left came right behind another one: still running along the row */
    private var running = false
    private var lastLeftAt = NEVER

    /** the sidebar's way in: shut while a left is held or clicked fast */
    fun blocksEntry(): Boolean = heldRepeat > 0 || running

    /** the shell sees every left key on the page. [at]: the key's own clock, in ms */
    fun onLeftKey(down: Boolean, repeatCount: Int, at: Long) {
        if (down && repeatCount <= 0) running = lastLeftAt != NEVER && at - lastLeftAt in 0 until REST_MS
        heldRepeat = if (down) repeatCount else -1
        lastLeftAt = at
    }

    /** another key went down: a left after it is a new try */
    fun onOtherKey() {
        running = false
        lastLeftAt = NEVER
    }

    /** this long after a left was let go, the next one is meant for the sidebar */
    const val REST_MS = 350L
    private const val NEVER = -1L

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
