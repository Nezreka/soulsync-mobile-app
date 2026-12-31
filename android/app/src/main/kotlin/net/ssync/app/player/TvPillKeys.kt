package net.ssync.app.player

import androidx.compose.ui.input.key.Key

/**
 * the closed menu with the remote on it. that's where a page with nothing to
 * stand on leaves it (an empty watchlist), and left and ok did nothing there:
 * the menu only opened for a left pressed inside the page
 */
internal class TvPillKeys {
    private var okDown = false

    /** left opens it at once, ok as it's let go: letting go would press the menu's own item too */
    fun opens(key: Key, down: Boolean): Boolean {
        if (key == Key.DirectionLeft) return down
        val here = okDown && !down
        okDown = down
        return here
    }

    companion object {
        fun has(key: Key) = key == Key.DirectionLeft || key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter
    }
}
