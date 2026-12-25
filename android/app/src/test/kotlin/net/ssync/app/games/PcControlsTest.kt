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

    @Test fun anEmulatedGameGetsKeysAndNeverAMouse() {
        val said = CopyOnWriteArrayList<String>()
        val game = PcControls(input, scope, mouse = false).also { it.send = { m -> said.add(m) } }
        assertFalse("until the host says the game takes one", game.listening)
        assertTrue(pc.listening)
        game.move(5, 5); game.wheel(0, 120); game.button(PcControls.LEFT, true); game.click(PcControls.RIGHT)
        Thread.sleep(120)
        assertEquals(emptyList<String>(), said.toList())
        game.setKeyboard(true)
        assertTrue("the controller drives the keys", input.muted)
        assertEquals("{\"type\":\"keyboard\",\"open\":true}", said.single())
        game.keyboard.press(PcKeyboard.LETTERS[1][1])
        until2(said) { said.any { "\"vk\":81,\"down\":false" in it } }
        said.clear()
        game.key(Vk.LEFT, true)
        game.setKeyboard(false)
        assertFalse(input.muted)
        // what was held is let go before the keyboard goes
        assertTrue(said.indexOfFirst { "\"vk\":37,\"down\":false" in it } in 0 until said.indexOf("{\"type\":\"keyboard\",\"open\":false}"))
        game.close()
    }

    private fun until2(list: List<String>, what: () -> Boolean) {
        val end = System.currentTimeMillis() + 3000
        while (!what() && System.currentTimeMillis() < end) Thread.sleep(5)
        assertTrue(list.joinToString("\n"), what())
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

    /** what a host that takes numbered presses does with what gets through to it */
    private fun heard(got: List<String>): List<String> {
        var last = 0
        return got.filter { it.startsWith("{\"type\":\"presses\"") }.flatMap { m ->
            Regex("""\{"n":(\d+),([^}]*)\}""").findAll(m).filter { it.groupValues[1].toInt() > last }.map {
                last = it.groupValues[1].toInt()
                it.groupValues[2]
            }.toList()
        }
    }

    @Test fun everyLetterArrivesWhenMostOfWhatsSentIsLost() {
        val got = CopyOnWriteArrayList<String>()
        val nth = java.util.concurrent.atomic.AtomicInteger()
        pc.send = { if (nth.incrementAndGet() % 4 == 0) got.add(it) }
        pc.log.answered(3)
        for (c in "HELLO") pc.type(c.code)
        until { heard(got).size >= 10 }
        Thread.sleep(300)
        val keys = heard(got).map { it.substringAfter("\"vk\":").substringBefore(",\"mods") }
        assertEquals("HELLO".flatMap { listOf("${it.code},\"down\":true", "${it.code},\"down\":false") }, keys)
    }

    @Test fun aNewConnectionHearsNothingOfTheLastOne() {
        pc.log.answered(3)
        pc.key(0x57, true)
        assertEquals("{\"type\":\"presses\",\"log\":[{\"n\":1,\"type\":\"key\",\"vk\":87,\"down\":true,\"mods\":0}]}", sent.single())
        pc.log.answered(3)
        sent.clear()
        Thread.sleep(150)
        assertEquals(emptyList<String>(), sent.toList())
        pc.key(0x41, true)
        assertFalse("\"vk\":87" in sent.first())
        // and an older server's host hears it the old way
        pc.log.answered(2)
        sent.clear()
        pc.key(0x57, false)
        until { key(0x57, false).size == 3 }
        assertTrue(sent.none { "presses" in it })
    }

    /** a finger on the controller's touchpad beside the keys: the PC counts each number once, so there's one count */
    @Test fun aFingerIsInTheSameListAsTheKeys() {
        pc.log.answered(3)
        pc.key(0x57, true)
        pc.log.add("finger 1005", true, "{\"type\":\"touchpad\",\"action\":\"down\"}")
        assertEquals(listOf("1", "2"), Regex("\"n\":(\\d+)").findAll(sent.last()).map { it.groupValues[1] }.toList())
        assertTrue("\"n\":2,\"type\":\"touchpad\"" in sent.last())
    }

    @Test fun aHeldKeyIsOnePressHoweverOftenItsSaid() {
        pc.log.answered(3)
        pc.key(0x41, true)
        repeat(30) { pc.key(0x57, true) }
        assertEquals(listOf(1, 31), Regex("\"n\":(\\d+)").findAll(sent.last()).map { it.groupValues[1].toInt() }.toList())
        Thread.sleep(150)
        assertTrue("${sent.size} messages", sent.size < 60) // said again after the last one, not after each
    }

    @Test fun aMessageStaysOnePacketHoweverFastTheTypingIs() {
        pc.log.answered(3)
        for (vk in 0x41..0x5A) { pc.key(vk, true); pc.key(vk, false) }
        assertEquals(52, heard(sent).size)
        assertTrue(sent.maxOf { it.length } < 1000)
    }

    @Test fun aKeyIsLetGoAfterASecondWithoutAConnection() {
        val got = CopyOnWriteArrayList<String>()
        val back = System.nanoTime() + 1_100_000_000
        pc.send = { if (System.nanoTime() > back) got.add(it) }
        pc.log.answered(3)
        pc.key(0x57, true)
        pc.key(0x57, false)
        until { got.isNotEmpty() }
        // the release only: a jump from back then would surprise
        assertEquals(listOf("\"type\":\"key\",\"vk\":87,\"down\":false,\"mods\":0"), heard(got))
    }

    @Test fun aClickLandsWhereItWasMade() {
        pc.log.answered(3)
        pc.point(40, 50, 1920, 1080)
        pc.button(PcControls.LEFT, true)
        pc.move(3, 0) // now it only says how far
        pc.button(PcControls.LEFT, false)
        assertEquals(
            listOf(
                "\"type\":\"mouse_btn\",\"button\":1,\"down\":true,\"x\":40,\"y\":50,\"ref_w\":1920,\"ref_h\":1080",
                "\"type\":\"mouse_btn\",\"button\":1,\"down\":false",
            ),
            heard(sent),
        )
    }

    @Test fun anOlderHostHearsAClickWithoutItsPlace() {
        pc.log.answered(2)
        pc.point(40, 50, 1920, 1080)
        pc.button(PcControls.LEFT, true)
        assertEquals("{\"type\":\"mouse_btn\",\"button\":1,\"down\":true}", sent.last())
    }

    @Test fun lettingGoOfWhatWasNeverPressedSaysNothing() {
        pc.key(0x57, false)
        pc.button(PcControls.LEFT, false)
        assertEquals(emptyList<String>(), sent.toList())
    }

    /** the press that closes the menu isn't a click on the PC behind it */
    @Test fun thePcHearsNothingWhileTheMenuIsUp() {
        fun clicks() = sent.count { "mouse_btn" in it && "\"down\":true" in it }
        // the controller is looked at every 8 ms: pressed again until it's seen
        fun press() {
            input.press(-1, GameInput.RETRO_B, false)
            Thread.sleep(50)
            input.press(-1, GameInput.RETRO_B, true)
            Thread.sleep(50)
        }
        pc.setMouse(true)
        until { press(); sent.lastOrNull()?.contains("\"down\":true") == true }
        sent.clear()
        pc.paused = true
        assertTrue("what was held is let go", sent.any { "mouse_btn" in it && "\"down\":false" in it })
        press()
        assertEquals("the menu is up", 0, clicks())
        pc.paused = false
        Thread.sleep(100)
        assertEquals("still held from the menu", 0, clicks())
        until { press(); clicks() > 0 }
    }

    private fun Any.field(name: String) = javaClass.getDeclaredField(name).apply { isAccessible = true }

    @Test fun anArrowHeldWhenTheMenuOpensDoesntMoveThePointerAfterIt() {
        fun moves() = sent.count { "mouse_move" in it }
        pc.setMouse(true)
        (pc.field("remote").get(pc) as RemotePointer).hold(1 to 0, true)
        until { moves() > 2 }
        pc.paused = true
        Thread.sleep(50)
        sent.clear()
        pc.paused = false
        Thread.sleep(150)
        assertEquals(0, moves())
    }

    @Test fun theRightStickPulledDownScrollsDown() {
        pc.setMouse(true)
        input.press(-1, GameInput.RETRO_R3, true)
        val pad = (input.field("holds").get(input) as Map<*, *>).values.single()!!
        pad.field("axes").set(pad, intArrayOf(0, 0, 0, 32767))
        until { sent.any { "mouse_wheel" in it } }
        assertTrue(sent.joinToString("\n"), sent.filter { "mouse_wheel" in it }.all { "\"dx\":0,\"dy\":-" in it })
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

    @Test fun aRemotesArrowNudgesOnATapAndCarriesOnAHold() {
        val p = RemotePointer()
        val right = 1 to 0
        fun run(ms: Int): Int = (0 until ms / 8).sumOf { p.step(0.008f).first }
        assertEquals(0, run(100))
        p.hold(right, true)
        val tap = run(80)
        assertTrue("a tap moved $tap", tap in 5..40)
        val hold = run(1000)
        assertTrue("a second's hold moved $hold", hold in 500..1200)
        p.hold(right, false)
        assertEquals(0, run(100))
        // slow again from the start, and two arrows go diagonally
        p.hold(right, true)
        p.hold(0 to -1, true)
        val (x, y) = p.step(0.05f)
        assertTrue(x > 0 && y == -x)
        p.letGo()
        assertEquals(0 to 0, p.step(0.05f))
        // pressed and let go between two steps: it still moved
        p.hold(right, true)
        p.hold(right, false)
        assertEquals(RemotePointer.NUDGE.toInt() to 0, p.step(0.008f))
        assertEquals(0 to 0, p.step(0.008f))
    }

    @Test fun theMenusNumbersKnowAThirtyFpsGame() {
        assertEquals(HudHealth.GOOD, HudStats.fps(30, 30.0))
        assertEquals(HudHealth.POOR, HudStats.fps(30, null))
        assertEquals(HudHealth.FAIR, HudStats.fps(50, 60.0))
        assertEquals(HudHealth.GOOD, HudStats.delay(8))
        assertEquals(HudHealth.POOR, HudStats.loss(3.0))
    }
}
