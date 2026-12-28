package net.ssync.player.pocket

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import net.ssync.player.desktop.OldSound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PocketPlayerTest {
    private val size = 100f

    /** a finger at [degrees] on the ring, 0 is right and 90 is down */
    private fun at(degrees: Double) = (cos(degrees * PI / 180) * 70).toFloat() to (sin(degrees * PI / 180) * 70).toFloat()

    private fun Wheel.turn(from: Double, to: Double, ms: Long = 1000, by: Double = 3.0): Int {
        val (x0, y0) = at(from)
        down(x0, y0, size)
        val n = (kotlin.math.abs(to - from) / by).toInt()
        return (1..n).sumOf { i -> at(from + (to - from) * i / n).let { (x, y) -> move(x, y, ms * i / n) } }
    }

    @Test
    fun `once round is 24 steps, back is less, and it goes on past the top`() {
        assertEquals(24, Wheel().turn(-90.0, 270.5))
        assertEquals(-24, Wheel().turn(90.0, -270.5))
        // over the place where the angle jumps from 180 to -180
        assertEquals(4, Wheel().turn(150.0, 210.5))
    }

    @Test
    fun `a press is a key, a turn is not`() {
        val wheel = Wheel()
        for ((degrees, key) in listOf(0.0 to Wheel.Key.NEXT, 90.0 to Wheel.Key.PLAY, 180.0 to Wheel.Key.PREVIOUS, -90.0 to Wheel.Key.MENU)) {
            at(degrees).let { (x, y) -> assertTrue(wheel.down(x, y, size)) }
            // the thumb rolls a little
            assertEquals(0, at(degrees + 9).let { (x, y) -> wheel.move(x, y, 20) })
            assertEquals(key, wheel.up())
        }
        wheel.down(5f, -8f, size)
        assertEquals(Wheel.Key.PICK, wheel.up())
        assertTrue(wheel.turn(0.0, 40.0) > 0)
        assertTrue(wheel.turning)
        assertNull("it was a turn", wheel.up())
        assertFalse("beside it", wheel.down(130f, 0f, size))
        assertNull(wheel.up())
        // held: it did something already, letting go does nothing more
        wheel.down(70f, 0f, size)
        wheel.spent()
        assertNull(wheel.up())
    }

    @Test
    fun `a slow start of a turn isn't a held key`() {
        val wheel = Wheel()
        at(-90.0).let { (x, y) -> wheel.down(x, y, size) }
        at(-83.0).let { (x, y) -> wheel.move(x, y, 300) }
        assertFalse("a thumb that lies there rolls a little", wheel.rolls)
        assertEquals(0, at(-79.0).let { (x, y) -> wheel.move(x, y, 450) })
        assertTrue("it's on its way round", wheel.rolls)
        at(-90.0).let { (x, y) -> wheel.down(x, y, size) }
        assertFalse(wheel.rolls)
    }

    @Test
    fun `fast fingers get through a long list, a short one stays exact`() {
        val slow = Wheel().also { it.turn(0.0, 90.0, ms = 1500) }
        assertEquals(1, slow.gear(2000))
        val fast = Wheel().also { it.turn(0.0, 720.0, ms = 900) }
        assertTrue(fast.gear(2000) >= 4)
        assertEquals(1, fast.gear(20))
        assertTrue(fast.gear(100) <= 4)
    }

    private fun rows(n: Int) = List(n) { PocketRow("$it", "Row $it") }

    @Test
    fun `the line moves over the glass, the list only at its edge`() {
        var p = PocketPage("a", "A").filled(rows(20), 6)
        repeat(5) { p = p.turned(1, 6) }
        assertEquals(5 to 0, p.at to p.top)
        p = p.turned(1, 6)
        assertEquals(6 to 1, p.at to p.top)
        p = p.turned(-3, 6)
        assertEquals("nothing moves on the way back", 3 to 1, p.at to p.top)
        p = p.turned(500, 6)
        assertEquals(19 to 14, p.at to p.top)
        p = p.turned(-500, 6)
        assertEquals(0 to 0, p.at to p.top)
        assertEquals("shorter than the glass", 0, PocketPage("b", "B").filled(rows(3), 6).turned(2, 6).top)
        assertEquals("an empty one", 0, PocketPage("c", "C").turned(4, 6).at)
        // it came again and is shorter now
        assertEquals(1, p.turned(9, 6).filled(rows(2), 6).at)
    }

    @Test
    fun `the way in and out`() {
        val root = PocketWay(listOf(PocketPage("root", "SoulSync", rows(5))))
        assertNull(root.back())
        val deep = root.change("root") { it.turned(3, 6) }.open(PocketPage("music", "Music")).open(PocketPage("albums", "Albums"))
        assertEquals("albums", deep.here.id)
        // a slow list comes after you went on
        val late = deep.change("music") { it.filled(rows(4), 6) }
        assertNull(late.here.rows)
        assertEquals(4, late.back()!!.here.rows!!.size)
        assertEquals("where it was left", 3, deep.home().here.at)
        assertEquals("nobody's there any more", root, root.change("albums") { it.filled(rows(4), 6) })
    }

    @Test
    fun `again asks for the list it stands in`() {
        assertEquals("album:12", PocketMenu.again("again:album:12"))
        assertNull(PocketMenu.again("album:12"))
    }

    private fun Bricks.play(seconds: Int, follow: Boolean) = repeat(seconds * 30) {
        if (state == Bricks.State.READY) press()
        if (follow) turn(if (x > bat + 3) 1 else if (x < bat - 3) -1 else 0)
        step(OldSound(48, 128), 1 / 30f)
        assertTrue("the ball stays on the glass", x in -2f..(w + 2f))
    }

    @Test
    fun `whoever follows the ball clears the wall, whoever doesn't is out after three`() {
        val good = Bricks(200, 140)
        good.play(120, follow = true)
        assertTrue("level ${good.level}, ${good.score}", good.level > 1 && good.score >= 1200)
        val lazy = Bricks(200, 140)
        lazy.turn(-100)
        lazy.play(60, follow = false)
        assertEquals(Bricks.State.OVER, lazy.state)
        assertEquals(0, lazy.lives)
        lazy.press()
        assertEquals(Bricks.State.READY, lazy.state)
        assertEquals(0, lazy.score)
        assertEquals(3, lazy.lives)
    }

    @Test
    fun `the bat stays on the glass, in any size`() {
        for ((w, h) in listOf(200 to 140, 120 to 200, 300 to 90)) {
            val b = Bricks(w, h)
            b.turn(1000)
            assertTrue(b.bat <= w)
            b.turn(-1000)
            assertTrue(b.bat >= 0)
            b.play(20, follow = true)
            assertTrue("$w x $h", b.score > 0)
        }
    }
}
