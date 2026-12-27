package net.ssync.player.eq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EqPlotTest {
    private val plot = EqPlot(width = 1000f, height = 500f, side = 40f, span = 15.0)

    @Test fun `a tone is where it was put, and the middle is no change`() {
        for (hz in listOf(20.0, 32.0, 440.0, 20_000.0)) assertEquals(hz, plot.hz(plot.x(hz)), hz * 0.001)
        assertEquals(40f, plot.x(20.0), 0.01f)
        assertEquals(250f, plot.y(0.0), 0f)
        assertEquals(0f, plot.y(15.0), 0f)
        assertEquals(6.0, plot.db(plot.y(0.0) - plot.y(6.0)), 0.001)
    }

    @Test fun `a finger gets the slider closest to it`() {
        EqSliders.HZ.forEachIndexed { i, hz -> assertEquals(i, plot.slider(plot.x(hz) + 20f)) }
        assertEquals(0, plot.slider(-50f))
        assertEquals(9, plot.slider(2000f))
    }

    @Test fun `one band under another can be got at, and an empty spot is nobody's`() {
        val bands = listOf(EqBand(freq = 1000.0, gain = 3.0), EqBand(freq = 1010.0, gain = 3.0), EqBand(freq = 8000.0, gain = -6.0))
        val x = plot.x(1000.0)
        val y = plot.y(3.0)
        assertEquals(0, plot.band(bands, x, y, picked = -1, reach = 40f))
        assertEquals("the one that's picked", 1, plot.band(bands, x, y, picked = 1, reach = 40f))
        assertEquals(2, plot.band(bands, plot.x(8000.0) + 60f, plot.y(-6.0), picked = 1, reach = 40f))
        assertEquals(-1, plot.band(bands, plot.x(60.0), plot.y(-12.0), picked = 1, reach = 40f))
        assertEquals(-1, plot.band(emptyList(), 1f, 1f, picked = 0, reach = 40f))
    }

    @Test fun `there's room for what the bands do, in steps`() {
        assertEquals(15.0, EqPlot.span(EqSliders.bands(EqSliders.FLAT), doubleArrayOf(0.0)), 0.0)
        assertEquals(15.0, EqPlot.span(listOf(EqBand(freq = 100.0, gain = 12.0)), doubleArrayOf(12.0)), 0.0)
        assertEquals(24.0, EqPlot.span(listOf(EqBand(freq = 100.0, gain = 17.45)), doubleArrayOf(19.8)), 0.0)
    }

    @Test fun `numbers as people read and write them`() {
        assertEquals(listOf("+3.5 dB", "\u22126 dB", "0 dB", "+10 dB"), listOf(3.5, -6.0, -0.04, 10.0).map(EqWords::db))
        assertEquals(listOf("20 Hz", "141 Hz", "62.5 Hz", "1 kHz", "15.63 kHz", "100 Hz"), listOf(20.0, 141.4, 62.5, 1000.0, 15_632.0, 100.0).map(EqWords::hz))
        assertEquals(listOf(105.0, -3.5, 1500.0, 8000.0, 6.4), listOf("105 Hz", "\u22123,5", "1.5k", " 8 kHz ", "+6.4 dB").map(EqWords::read))
        assertNull(EqWords.read("loud"))
        assertNull(EqWords.read("NaN"))
    }
}
