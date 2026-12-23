package net.ssync.app

import java.io.File
import net.ssync.app.HeldOkRules.Act
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldOkTest {
    private val rules = HeldOkRules()
    private fun down(repeat: Int = 0) = rules.key(ok = true, down = true, repeat = repeat)
    private fun up(canceled: Boolean = false) = rules.key(ok = true, down = false, repeat = 0, canceled = canceled)

    private fun hold(menu: Boolean = true): Boolean {
        var asked = false
        rules.heldLongEnough { asked = true; menu }
        return asked
    }

    @Test
    fun `a short press is the page's`() {
        assertEquals(Act.Wait, down())
        assertEquals(Act.Pass, up())
        assertFalse("let go already", hold())
    }

    @Test
    fun `a held one opens the menu and is no click after that`() {
        down()
        assertEquals(Act.Swallow, down(1))
        assertTrue(hold())
        assertEquals(Act.Swallow, down(2))
        assertEquals(Act.Swallow, up())
        // the next press is a press again
        assertEquals(Act.Wait, down())
        assertEquals(Act.Pass, up())
    }

    @Test
    fun `nothing to open, still a click`() {
        down()
        assertTrue(hold(menu = false))
        assertEquals(Act.Swallow, down(5))
        assertEquals(Act.Pass, up())
    }

    @Test
    fun `a repeat never moves the focus into a row`() {
        // compose reads a repeated OK as "enter": the song's heart got the focus, and the click
        down()
        assertEquals(Act.Swallow, down(1))
        // nor in a menu that a click opened
        assertTrue(rules.rest(ok = true, down = true, repeat = 1))
        assertFalse(rules.rest(ok = true, down = false, repeat = 0))
    }

    @Test
    fun `letting go in the menu clicks nothing in it`() {
        down()
        hold()
        // android ends the key for the window behind, the button is still down
        assertEquals(Act.Swallow, up(canceled = true))
        assertTrue(rules.rest(ok = true, down = true, repeat = 9))
        assertFalse("an arrow is the menu's", rules.rest(ok = false, down = true, repeat = 0))
        assertTrue(rules.rest(ok = true, down = false, repeat = 0))
        // picked with a press of its own
        assertFalse(rules.rest(ok = true, down = true, repeat = 0))
        assertFalse(rules.rest(ok = true, down = false, repeat = 0))
    }

    @Test
    fun `let go unseen, the menu's first press counts`() {
        down()
        hold()
        assertFalse(rules.rest(ok = true, down = true, repeat = 0))
        assertFalse(rules.rest(ok = true, down = false, repeat = 0))
    }

    @Test
    fun `an arrow pressed on top of it ends the hold`() {
        down()
        assertEquals(Act.Pass, rules.key(ok = false, down = true, repeat = 0))
        assertFalse(hold())
        assertEquals(Act.Pass, up())
    }

    @Test
    fun `the activity asks it and the windows it opens are guarded`() {
        fun source(name: String) = File("src/main/kotlin/net/ssync/app/$name").readText()
        assertTrue(source("MainActivity.kt").contains("(tv && HeldOk.handle(event, window.decorView)) || super.dispatchKeyEvent(event)"))
        assertTrue(source("player/PlayerComponents.kt").contains(".afterHeldOk()"))
        assertTrue(source("player/SmartFilterUi.kt").contains(".afterHeldOk()"))
    }
}
