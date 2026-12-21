package net.ssync.app.games

import android.view.KeyEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class PcControlsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val input = GameInput()
    private val sent = CopyOnWriteArrayList<String>()
    private val pc = PcControls(input, scope).also { it.send = { m -> sent.add(m) } }

    @After fun done() {
        pc.close()
        scope.cancel()
    }

    private fun until(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 3000
        while (!what() && System.currentTimeMillis() < end) Thread.sleep(5)
        assertTrue(sent.joinToString("\n"), what())
    }
    private fun key(vk: Int, down: Boolean) = sent.filter { "\"vk\":$vk," in it && "\"down\":$down" in it }

    @Test fun aRealKeyboardsKeysAreWindowsKeys() {
        assertEquals(0x41, Vk.of(KeyEvent.KEYCODE_A))
        assertEquals(0x39, Vk.of(KeyEvent.KEYCODE_9))
        assertEquals(0x7B, Vk.of(KeyEvent.KEYCODE_F12))
        assertEquals(0xBF, Vk.of(KeyEvent.KEYCODE_SLASH))
        assertNull(Vk.of(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(16, Vk.mods(Vk.LEFT, 0)) // the arrows are extended keys: on the numpad otherwise
        assertEquals(Vk.MOD_CTRL, Vk.mods(0x41, Vk.MOD_CTRL))
    }

    @Test fun aReleaseIsSaidAgainUnlessItsPressedAgain() {
        pc.key(0x57, true)
        pc.key(0x57, false)
        until { key(0x57, false).size == 3 }
        sent.clear()
        pc.key(0x57, true); pc.key(0x57, false); pc.key(0x57, true)
        Thread.sleep(150)
        assertEquals(1, key(0x57, false).size) // the late ones would have let go of the new press
        pc.letGo()
        until { key(0x57, false).size == 4 }
        assertEquals(2, key(0x57, true).size)
    }

    @Test fun aCapitalHoldsShiftAroundItAndAWaitingCtrlIsForOneKey() {
        val kb = pc.keyboard
        kb.press(PcKeyboard.LETTERS[1][1]) // q
        until { key(0x51, false).isNotEmpty() }
        assertTrue("no shift", key(Vk.SHIFT, true).isEmpty())
        kb.shiftKey()
        assertTrue(kb.shift)
        kb.press(PcKeyboard.LETTERS[1][1])
        until { key(Vk.SHIFT, false).isNotEmpty() }
        val order = sent.map { it.substringAfter("\"vk\":").substringBefore(",\"mods") }.distinct()
        assertEquals(listOf("81,\"down\":true", "81,\"down\":false", "160,\"down\":true", "160,\"down\":false"), order)
        assertFalse(kb.shift)
        kb.shiftKey(); kb.shiftKey() // twice: it stays
        kb.press(PcKeyboard.LETTERS[1][1])
        assertTrue(kb.shift)
    }

    @Test fun everyRowIsAsWideAndEveryKeyDoesSomething() {
        for (page in listOf(PcKeyboard.LETTERS, PcKeyboard.SYMBOLS)) {
            for (row in page) assertEquals(12.5f, row.sumOf { it.width.toDouble() }.toFloat(), 0.01f)
            for (k in page.flatten()) assertTrue(k.label, k.vk != 0 || k.flips)
        }
        // each mark is what its key and Shift make on Windows
        assertTrue(PcKeyboard.SYMBOLS.flatten().first { it.label == "?" }.run { vk == 0xBF && shifted })
    }

    @Test fun theHighlightGoesToTheKeyRightAboveAndAroundTheEdges() {
        val kb = pc.keyboard
        repeat(4) { kb.go(1, 0) } // t
        assertEquals("t", kb.selected.label)
        kb.go(0, 1)
        assertTrue(kb.selected.label, kb.selected.label in setOf("f", "g"))
        kb.go(0, 1); kb.go(0, 1)
        assertEquals("Space", kb.selected.label)
        kb.go(0, 1)
        assertEquals(0, kb.row)
        kb.go(0, -1); kb.go(-9, 0)
        assertEquals(4, kb.row)
        kb.flipPage()
        assertTrue(kb.selected.label.isNotEmpty())
    }

    @Test fun theGameSeesNothingOfAControllerThatsBeingAMouse() {
        input.touchMask.set(1)
        pc.setMouse(true)
        input.touchMask.set(1)
        assertEquals(0, input.mask())
        assertArrayEquals(intArrayOf(0, 0), input.triggers().copyOf(2))
        assertEquals(0, input.axes().sum())
        input.hold(GameInput.PAD_HOME, true) // the menu's Guide button still gets there
        assertEquals(1 shl GameInput.PAD_HOME, input.mask())
        pc.setMouse(false)
        input.touchMask.set(1)
        assertEquals(1, input.mask())
    }

    @Test fun aStickIsExactInTheMiddleAndQuickAtTheEdge() {
        val p = StickPointer(1000f)
        assertEquals(1000 to 0, p.move(32767, 0, 1f))
        val (half, _) = StickPointer(1000f).move(16384, 0, 1f)
        assertTrue("$half", half in 200..240)
        // a slow push still adds up
        val slow = StickPointer(1000f)
        assertEquals(-1, (1..100).sumOf { slow.move(-3500, 0, 0.0014f).first }.coerceIn(-1, 0))
    }
}
