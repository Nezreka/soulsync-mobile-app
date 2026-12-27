package net.ssync.player.desktop

import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OldDesktopTest {
    private val black = 0xFF000000.toInt()

    /** a slope from black to red one way and to blue the other */
    private fun slope(side: Int = 64) = IntArray(side * side) { black or ((it % side * 255 / (side - 1)) shl 16) or (it / side * 255 / (side - 1)) }

    @Test
    fun `a picture only has the colours it was given`() {
        val sixteen = slope().also { OldColours.SIXTEEN.paint(it, 64) }
        assertTrue(sixteen.all { (it and 0xFFFFFF) in OldColours.SCREEN })
        assertTrue("more than one of them", sixteen.toSet().size > 4)
        val two = slope().also { OldColours.TWO.paint(it, 64) }
        assertEquals(setOf(OldColours.BLACK, OldColours.WHITE), two.toSet())
        val many = slope().also { OldColours.MANY.paint(it, 64) }
        assertTrue(many.all { c -> listOf(16, 8, 0).all { (c shr it and 255) % 51 == 0 } })
        assertTrue(many.toSet().size > sixteen.toSet().size)
        assertTrue("all of them is the picture as it was", slope().also { OldColours.ALL.paint(it, 64) }.contentEquals(slope()))
    }

    @Test
    fun `half grey is every other dot`() {
        val grey = IntArray(64 * 64) { 0xFF808080.toInt() }
        OldColours.TWO.paint(grey, 64)
        val white = grey.count { it == OldColours.WHITE }
        assertTrue("$white", white in 1700..2400)
    }

    @Test
    fun `a dark cover isn't one black square, and none at all is no crash`() {
        val dark = IntArray(64 * 64) { black or ((it % 64) shl 8) }
        OldColours.TWO.paint(dark, 64)
        assertTrue(dark.count { it == OldColours.WHITE } > 1000)
        for (c in OldColours.entries) c.paint(IntArray(0), 1)
        assertEquals(OldColours.MANY, OldColours.of("something newer"))
        assertEquals(OldColours.TWO, OldColours.of("2"))
        assertEquals(OldShow.LAMPS, OldShow.of(null))
        assertEquals(OldShow.PIPES, OldShow.of("pipes"))
    }

    private fun loud(sound: OldSound, t: Float) {
        for (i in sound.bands.indices) sound.bands[i] = 0.5f + 0.5f * sin(t * 6f + i * 0.4f)
        for (i in sound.wave.indices) sound.wave[i] = sin(t * 40f + i * 0.2f) * 0.8f
    }

    @Test
    fun `every screen moves with the music, in any size`() {
        val cover = OldPicture(16, 16, IntArray(256) { black or it })
        for ((w, h) in listOf(32 to 32, 200 to 140, 140 to 300, 420 to 60, 60 to 420)) for (show in OldShow.entries) {
            val screen = show.make(w, h)
            val sound = OldSound(48, 128)
            val seen = HashSet<Int>()
            for (i in 0 until 200) {
                // the covers come later than the first frame
                if (i == 50) screen.pictures = listOf(cover)
                loud(sound, i / 30f)
                sound.step(true, 1 / 30f)
                screen.step(sound, 1 / 30f)
                if (i % 20 == 0) seen += screen.px.contentHashCode()
            }
            assertTrue("$show at $w x $h stood still", seen.size > 5)
            assertTrue("$show leaves holes", screen.px.all { it ushr 24 == 255 })
        }
    }

    @Test
    fun `in silence the lamps go out and the scope is a line`() {
        for (show in listOf(OldShow.LAMPS, OldShow.SCOPE)) {
            val screen = show.make(120, 80)
            val sound = OldSound(48, 128)
            fun run(live: Boolean, times: Int) = repeat(times) { loud(sound, it / 30f); sound.step(live, 1 / 30f); screen.step(sound, 1 / 30f) }
            run(true, 60)
            val loud = screen.px.clone()
            run(false, 90)
            val quiet = screen.px.clone()
            assertFalse(loud.contentEquals(quiet))
            run(false, 30)
            assertTrue("$show doesn't come to rest", quiet.contentEquals(screen.px))
        }
    }

    @Test
    fun `pipes fill the glass, go and come back`() {
        val pipes = Pipes(160, 120)
        val sound = OldSound(48, 128)
        val lit = ArrayList<Int>()
        repeat(6000) { loud(sound, it / 30f); sound.step(true, 1 / 30f); pipes.step(sound, 1 / 30f); lit += pipes.px.count { c -> c != black } }
        val most = lit.max()
        assertTrue("$most", most > 160 * 120 / 6)
        val full = lit.indexOf(most)
        val gone = lit.drop(full).indexOfFirst { it < most / 20 }
        assertTrue("never went", gone > 0)
        assertTrue("never came back", lit.drop(full + gone).max() > most / 3)
    }

    @Test
    fun `the walk through the maze never goes through a wall, and gets around`() {
        for (seed in 1..12) {
            val maze = Maze(32, 32, seed)
            val sound = OldSound(48, 128)
            val been = HashSet<Pair<Int, Int>>()
            repeat(3000) {
                loud(sound, it / 30f)
                sound.step(true, 1 / 30f)
                maze.step(sound, 1 / 30f)
                assertFalse("seed $seed in a wall", maze.walls[maze.y.toInt()][maze.x.toInt()])
                been += maze.x.toInt() to maze.y.toInt()
            }
            assertTrue("seed $seed saw ${been.size}", been.size > 25)
        }
    }

    @Test
    fun `a beat is one frame, and a steady hum has none`() {
        val s = OldSound(48, 128)
        var beats = 0
        for (i in 0 until 120) {
            // a drum twice a second
            val hit = i % 15 < 2
            s.bands.fill(if (hit) 0.9f else 0.2f)
            s.step(true, 1 / 30f)
            if (s.beat) beats++
        }
        assertTrue("$beats", beats in 7..8)
        beats = 0
        for (i in 0 until 240) { s.bands.fill(0.5f); s.step(true, 1 / 30f); if (i > 30 && s.beat) beats++ }
        assertEquals(0, beats)
        s.bands.fill(1f)
        s.step(false, 1 / 30f)
        assertFalse(s.beat)
        assertEquals(0f, s.bass)
    }

    @Test
    fun `what a file is, in a few letters`() {
        assertEquals("FLAC 24/96", OldText.sound("FLAC · 24-bit · 96 kHz"))
        assertEquals("FLAC 16/44.1", OldText.sound("FLAC · 16-bit · 44.1 kHz"))
        assertEquals("MP3 320", OldText.sound("MP3 · 320 kbps"))
        assertEquals("AAC 48 kHz", OldText.sound("AAC · 48 kHz · 256 kbps"))
        assertEquals("FLAC", OldText.sound("FLAC"))
        assertNull(OldText.sound(null))
        assertNull(OldText.sound(" · "))
    }

    @Test
    fun `the clocks`() {
        assertEquals("0:00", OldText.clock(0))
        assertEquals("1:47", OldText.clock(107_999))
        assertEquals("1:02:07", OldText.clock(3_727_000))
        assertEquals("-:--", OldText.clock(-1))
        // seven bars: all different, and 8 is all of them
        val digits = ('0'..'9').map { OldDigits.lit(it).toSet() }
        assertEquals(10, digits.toSet().size)
        assertEquals("ABCDEFG".toSet(), digits[8])
        assertEquals("BC".toSet(), digits[1])
        assertNotEquals("", OldDigits.lit('-'))
        assertEquals("", OldDigits.lit(' '))
    }
}
