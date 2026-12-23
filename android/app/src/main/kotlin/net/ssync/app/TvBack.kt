package net.ssync.app

import android.view.KeyEvent
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onKeyEvent
import net.ssync.pairing.ui.LocalIsTv

/**
 * Back on a remote goes back, always. compose takes it for "step out" first:
 * the focus moves from a button to whatever it sits in and the press is used
 * up. in the video player the focus is put right back on Play, so with the
 * controls up (paused, say) Back did nothing, however often it was pressed.
 *
 * goes on the app's outermost box: a control with a Back of its own (the
 * timeline's preview, the lyrics) still has it first.
 */
@Composable
internal fun Modifier.tvBack(): Modifier {
    if (!LocalIsTv.current) return this
    val owner = LocalOnBackPressedDispatcherOwner.current
    val press = remember { BackPress() }
    return onKeyEvent { ev ->
        val key = ev.nativeKeyEvent
        key.keyCode == KeyEvent.KEYCODE_BACK &&
            press.key(key.action == KeyEvent.ACTION_DOWN, key.isCanceled) { owner?.onBackPressedDispatcher?.onBackPressed() }
    }
}

/** goes back as the button is let go, like android does, and only when its press came here too */
internal class BackPress {
    private var down = false

    fun key(isDown: Boolean, canceled: Boolean, back: () -> Unit): Boolean {
        if (isDown) {
            down = true
            return true
        }
        val mine = down
        down = false
        if (mine && !canceled) back()
        return mine
    }
}
