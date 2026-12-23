package net.ssync.app

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import net.ssync.app.games.GameInputHook

/**
 * the fire tv remote's Menu button. a shield's remote has none, so everything
 * it would open is on a held OK: here Menu runs that same action on whatever
 * is highlighted, so every card and row with a menu has it on the button too.
 *
 * nothing with a menu highlighted (a film playing, a plain button): it acts as
 * Down, which brings up the player's controls and then the panel under them.
 * in a game it's the in-game menu, as Back is.
 *
 * only MainActivity on a fire tv calls this, after the screen itself had the
 * key and didn't want it.
 */
internal object FireTvMenu {
    enum class Act { Ignore, Swallow, GameMenu, OpenItemMenu, Down }

    /** the rules, kept pure so they're tested */
    fun decide(keyCode: Int, action: Int, repeat: Int, itemHasMenu: Boolean, inGame: Boolean = false): Act = when {
        keyCode != KeyEvent.KEYCODE_MENU -> Act.Ignore
        // one press, one menu: a held Menu and its release do nothing more
        action != KeyEvent.ACTION_DOWN || repeat > 0 -> Act.Swallow
        inGame -> Act.GameMenu
        itemHasMenu -> Act.OpenItemMenu
        else -> Act.Down
    }

    /** true when the key was Menu, which is then done with; [press] sends a key to the screen */
    fun handle(event: KeyEvent, root: View, press: (KeyEvent) -> Unit): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_MENU) return false
        val fresh = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        val gameMenu = if (GameInputHook.active != null) GameInputHook.onMenu else null
        val menu = if (fresh && gameMenu == null) focusedMenu(root) else null
        when (decide(event.keyCode, event.action, event.repeatCount, menu != null, gameMenu != null)) {
            Act.Ignore -> return false
            Act.Swallow -> Unit
            Act.GameMenu -> gameMenu?.invoke()
            Act.OpenItemMenu -> menu?.invoke()
            Act.Down -> {
                press(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
                press(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN))
            }
        }
        return true
    }
}

/** the held-OK action ([HeldOk]) of the highlighted control, as a screen reader would find it */
internal fun focusedMenu(root: View): (() -> Boolean)? {
    for (compose in composeRoots(root)) {
        val focused = compose.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
            .filter { it.config.getOrNull(SemanticsProperties.Focused) == true }
        // the innermost one: a row and a button in it can both say they're focused
        menuOf(focused.lastOrNull())?.let { return it }
    }
    return null
}

// a text field has a long press too: that one selects a word
private fun menuOf(node: SemanticsNode?): (() -> Boolean)? =
    node?.config?.takeIf { it.getOrNull(SemanticsActions.SetText) == null }?.getOrNull(SemanticsActions.OnLongClick)?.action

private fun composeRoots(view: View): List<ViewRootForTest> = when (view) {
    is ViewRootForTest -> listOf(view)
    is ViewGroup -> (0 until view.childCount).flatMap { composeRoots(view.getChildAt(it)) }
    else -> emptyList()
}
