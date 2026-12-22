package net.ssync.app

import android.view.KeyEvent
import net.ssync.app.FireTvMenu.Act
import org.junit.Assert.assertEquals
import org.junit.Test

class FireTvMenuTest {
    private fun menu(action: Int = KeyEvent.ACTION_DOWN, repeat: Int = 0, itemHasMenu: Boolean = false) =
        FireTvMenu.decide(KeyEvent.KEYCODE_MENU, action, repeat, itemHasMenu)

    @Test
    fun menuOpensTheHighlightedItemsMenu() {
        assertEquals(Act.OpenItemMenu, menu(itemHasMenu = true))
    }

    @Test
    fun menuIsDownWhenNothingHighlightedHasOne() {
        assertEquals(Act.Down, menu())
    }

    @Test
    fun aHeldMenuAndItsReleaseDoNothingMore() {
        assertEquals(Act.Swallow, menu(repeat = 1, itemHasMenu = true))
        assertEquals(Act.Swallow, menu(action = KeyEvent.ACTION_UP, itemHasMenu = true))
        assertEquals(Act.Swallow, menu(action = KeyEvent.ACTION_UP))
    }

    @Test
    fun inAGameItIsTheGamesMenu() {
        assertEquals(Act.GameMenu, FireTvMenu.decide(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN, 0, itemHasMenu = true, inGame = true))
        assertEquals(Act.Swallow, FireTvMenu.decide(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_UP, 0, itemHasMenu = false, inGame = true))
    }

    @Test
    fun everyOtherKeyIsLeftAlone() {
        for (code in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) {
            assertEquals(Act.Ignore, FireTvMenu.decide(code, KeyEvent.ACTION_DOWN, 0, true))
        }
    }
}
