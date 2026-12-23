package net.ssync.app

import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent

/**
 * holding OK on a tv opens the highlighted card's menu, as a long press does
 * on a phone. compose only knows a long press by finger: a held key was a
 * plain click once it was let go, so no remote ever opened those menus.
 *
 * a held button repeats, and compose takes a repeated OK as "go into this":
 * from a song's row the focus went to its heart, and letting go liked the
 * song. so the repeats go nowhere.
 *
 * MainActivity gives it every key first. a short press goes through untouched.
 */
internal object HeldOk {
    private val rules = HeldOkRules()
    private var waiting: Runnable? = null

    /** true when the key is a repeat, or the end of a press that already opened a menu */
    fun handle(event: KeyEvent, root: View): Boolean {
        val act = rules.key(isOk(event), event.action == KeyEvent.ACTION_DOWN, event.repeatCount, event.isCanceled)
        if (act == HeldOkRules.Act.Wait) {
            waiting?.let(root::removeCallbacks)
            waiting = Runnable { rules.heldLongEnough { root.hasWindowFocus() && focusedMenu(root)?.invoke() == true } }
                .also { root.postDelayed(it, maxOf(HOLD_MS, ViewConfiguration.getLongPressTimeout().toLong())) }
        }
        return act == HeldOkRules.Act.Swallow
    }

    /** the same for the window that opened: the button is still down as it appears */
    fun rest(event: KeyEvent): Boolean =
        rules.rest(isOk(event), event.action == KeyEvent.ACTION_DOWN, event.repeatCount)

    private fun isOk(event: KeyEvent) = when (event.keyCode) {
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> true
        else -> false
    }

    private const val HOLD_MS = 500L
}

/** goes on a window a held OK can open: letting go isn't a click on its first row */
internal fun Modifier.afterHeldOk(): Modifier = onPreviewKeyEvent { HeldOk.rest(it.nativeKeyEvent) }

/** what a held OK does, apart from android's windows so it's tested */
internal class HeldOkRules {
    enum class Act { Pass, Wait, Swallow }

    private var held = false
    private var opened = false

    fun key(ok: Boolean, down: Boolean, repeat: Int, canceled: Boolean = false): Act = when {
        !ok -> {
            // another key pressed on top of it: not a hold any more
            if (down) held = false
            Act.Pass
        }
        down && repeat == 0 -> {
            held = true
            opened = false
            Act.Wait
        }
        down -> Act.Swallow
        else -> {
            held = false
            val swallow = opened
            // canceled: the menu's window took the keys over, the button is still down
            if (!canceled) opened = false
            if (swallow) Act.Swallow else Act.Pass
        }
    }

    /** [open] says whether there was a menu to open; if not the press stays a click */
    fun heldLongEnough(open: () -> Boolean) {
        if (!held) return
        held = false
        opened = open()
    }

    fun rest(ok: Boolean, down: Boolean, repeat: Int): Boolean {
        if (!ok) return false
        if (down && repeat > 0) return true
        if (!opened) return false
        opened = false
        return !down
    }
}
