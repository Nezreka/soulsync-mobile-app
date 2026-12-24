package net.ssync.app.games

import net.ssync.app.games.GameInput.Companion.PAD_TOUCHPAD
import net.ssync.app.games.GameInput.Companion.RETRO_L
import net.ssync.app.games.GameInput.Companion.RETRO_SELECT
import net.ssync.app.games.GameInput.Companion.RETRO_START
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** a controller's Back, which is what a Shield makes of its Select: pressed it's the game's, held it's the menu */
class SelectKeyTest {
    private var at = 1_000L
    private val due = mutableListOf<Pair<Long, () -> Unit>>()
    private var menus = 0
    private var told = 0
    /** what the game heard, and when */
    private val heard = mutableListOf<Pair<Long, Int>>()

    private val g = GameInput(null, here = { true }, playStation = { it == SONY }, motion = { false }).apply {
        clock = { at }
        later = { ms, act -> due += (at + ms) to act }
        hasSelect = true
        onSelect = { told++ }
        onChange = { heard += (at - 1_000L) to mask() }
    }

    private fun pass(ms: Long) {
        val end = at + ms
        while (true) {
            val next = due.filter { it.first <= end }.minByOrNull { it.first } ?: break
            due.remove(next)
            at = next.first
            next.second()
        }
        at = end
    }

    private fun back(down: Boolean, pad: Int = XBOX, number: Int = 314, isSelect: Boolean = true) = g.back(pad, number, down, isSelect) { menus++ }

    @Test fun `a press is the game's select, once it can't become the menu any more`() {
        assertTrue(back(true))
        pass(120)
        assertTrue(heard.isEmpty())
        assertTrue(back(false))
        pass(2_000)
        assertEquals(listOf(120L to SELECT, 220L to 0), heard)
        assertEquals(0, menus)
        assertEquals(1, told)
    }

    @Test fun `held it opens the menu, and nothing happens in the game`() {
        back(true)
        pass(499)
        assertEquals(0, menus)
        pass(1)
        assertEquals(1, menus)
        pass(2_000)
        assertTrue(back(false)) // its end isn't a Back of its own: that closed the menu again
        pass(2_000)
        assertEquals(1, menus)
        assertEquals(0, told)
        assertTrue(heard.isEmpty())
        assertTrue(g.heldForMenu)
    }

    @Test fun `with another button it's the game's at once, for as long as it's held`() {
        back(true)
        pass(50)
        g.press(XBOX, RETRO_START, true)
        pass(3_000)
        back(false)
        g.press(XBOX, RETRO_START, false)
        assertEquals(listOf(50L to SELECT, 50L to (SELECT or START), 3_050L to START, 3_050L to 0), heard)
        // and the other way round: a Shield tells of Select a little after the rest
        heard.clear()
        g.press(XBOX, RETRO_L, true)
        back(true)
        assertEquals(listOf(3_050L to L, 3_050L to (L or SELECT)), heard)
        pass(3_000)
        back(false)
        assertEquals(L, g.mask())
        pass(3_000)
        assertEquals(0, menus)
        assertEquals(0, told)
    }

    @Test fun `another controller's button leaves it alone`() {
        back(true)
        pass(100)
        g.press(SONY, RETRO_START, true)
        pass(400)
        assertEquals(1, menus)
        assertEquals(START, g.mask())
    }

    @Test fun `quick presses stay presses of their own`() {
        repeat(3) {
            back(true)
            pass(30)
            back(false)
            pass(40)
        }
        pass(2_000)
        assertEquals(listOf(30L to SELECT, 130L to 0, 170L to SELECT, 270L to 0, 310L to SELECT, 410L to 0), heard)
        assertEquals(0, menus)
    }

    @Test fun `the end of a quick press doesn't let go of the combination after it`() {
        back(true)
        back(false)
        pass(50)
        g.press(XBOX, RETRO_START, true)
        back(true)
        pass(500)
        assertEquals(SELECT or START, g.mask())
        back(false)
        assertEquals(START, g.mask())
    }

    @Test fun `each controller has its own`() {
        back(true, XBOX)
        pass(200)
        back(true, SONY, 312)
        pass(100)
        back(false, XBOX)
        assertEquals(SELECT, g.mask())
        pass(400)
        assertEquals(1, menus)
        back(false, SONY, 312)
        pass(400)
        assertEquals(listOf(300L to SELECT, 400L to 0), heard)
        assertEquals(1, menus)
    }

    @Test fun `on a ps5 create is create, and a controller without a touchpad presses that`() {
        g.selectSends = PAD_TOUCHPAD
        back(true, SONY, 312)
        back(false, SONY, 312)
        assertEquals(SELECT, g.mask())
        pass(500)
        back(true, XBOX)
        back(false, XBOX)
        assertEquals(1 shl PAD_TOUCHPAD, g.mask())
    }

    @Test fun `it stays the menu's from a remote, in a game without a select, and while the controller is a mouse`() {
        assertFalse(back(true, isSelect = false))
        assertFalse(back(false, isSelect = false))
        g.hasSelect = false
        assertFalse(back(true))
        assertFalse(back(false))
        g.hasSelect = true
        g.muted = true
        assertFalse(back(true))
        assertFalse(back(false))
        pass(2_000)
        assertTrue(heard.isEmpty())
        assertEquals(0, menus) // that's for the one who asked
    }

    private companion object {
        const val XBOX = 7
        const val SONY = 9
        const val SELECT = 1 shl RETRO_SELECT
        const val START = 1 shl RETRO_START
        const val L = 1 shl RETRO_L
    }
}
