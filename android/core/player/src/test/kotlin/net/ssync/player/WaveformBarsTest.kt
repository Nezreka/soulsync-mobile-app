package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** the scrubber's bars come from the song's measured levels, not a made-up shape */
class WaveformBarsTest {
    @Test fun aLoudStretchIsATallBarAndAQuietOneShort() {
        // 200 levels: quiet first half, loud second half
        val levels = List(200) { if (it < 100) 20 else 240 }
        val bars = WaveformBars.fromLevels(levels, 56)!!
        assertEquals(56, bars.size)
        assertTrue(bars.first() < 0.2f)
        assertEquals(1f, bars.last(), 0.001f)
    }

    @Test fun aBarKeepsTheLoudestLevelInItsStretch() {
        // one beat in an otherwise silent song still shows
        val levels = MutableList(200) { 0 }.also { it[101] = 200 }
        val bars = WaveformBars.fromLevels(levels, 56)!!
        assertEquals(1, bars.count { it > 0.9f })
        assertTrue(bars.all { it >= 0.14f })
    }

    @Test fun twoSongsDrawDifferently() {
        val a = WaveformBars.fromLevels(List(200) { (it * 7) % 255 }, 56)
        val b = WaveformBars.fromLevels(List(200) { 255 - (it * 3) % 255 }, 56)
        assertTrue(a != b)
    }

    @Test fun nothingMeasuredIsNothingToDraw() {
        assertNull(WaveformBars.fromLevels(emptyList(), 56))
        assertNull(WaveformBars.fromLevels(List(200) { 0 }, 56))
        assertEquals(List(56) { 0.3f }, WaveformBars.placeholder(56))
    }

    @Test fun fewerLevelsThanBarsStillFillsEveryBar() {
        val bars = WaveformBars.fromLevels(listOf(10, 200, 50), 56)!!
        assertEquals(56, bars.size)
    }
}
