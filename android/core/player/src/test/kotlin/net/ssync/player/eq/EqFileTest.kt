package net.ssync.player.eq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow
import kotlin.math.roundToInt

/** the same files the web players are tested with (peq.test.ts) */
class EqFileTest {
    @Test fun `the preamp and every band, with its kind, width and on or off`() {
        val got = EqFile.read("Preamp: -19.8 dB\nFilter 1: ON PK Fc 20 Hz Gain 3.06 dB Q 0.400\nFilter 2: ON LSC Fc 105 Hz Gain -4.70 dB Q 0.600\nFilter 4: OFF PK Fc 6100 Hz Gain 17.45 dB Q 3.000\nFilter 5: ON HSC Fc 10000 Hz Gain 17.45 dB Q 1.582\n")!!
        assertEquals(-19.8, got.preampDb, 0.0)
        assertEquals(0, got.skipped)
        assertEquals(
            listOf(
                EqBand(freq = 20.0, gain = 3.06, q = 0.4), EqBand(kind = EqKind.LOW_SHELF, freq = 105.0, gain = -4.7, q = 0.6),
                EqBand(on = false, freq = 6100.0, gain = 17.45, q = 3.0), EqBand(kind = EqKind.HIGH_SHELF, freq = 10_000.0, gain = 17.45, q = 1.582),
            ),
            got.bands,
        )
    }

    @Test fun `what other sites and REW write`() {
        val got = EqFile.read(
            listOf(
                "\uFEFF# made by hand", "Preamp: \u22126,5 dB", "Filter: ON PEQ Fc 1,000 Hz Gain -3,5 dB BW Oct 1", "Filter 2: ON LS Fc 0.1 kHz Gain +4 dB",
                "Filter 3: ON HPQ Fc 20 Hz Q 0.5", "Filter 4: ON None", "Filter 5: ON AP Fc 900 Hz Q 0.707",
            ).joinToString("\r\n"),
        )!!
        assertEquals(-6.5, got.preampDb, 0.0)
        assertEquals(1, got.skipped) // the all-pass; REW's empty slot isn't one
        assertEquals(EqBand(freq = 1000.0, gain = -3.5, q = 1.414), got.bands[0])
        assertEquals(EqBand(kind = EqKind.LOW_SHELF, freq = 100.0, gain = 4.0, q = 0.707), got.bands[1])
        assertEquals(EqBand(kind = EqKind.HIGH_PASS, freq = 20.0, q = 0.5), got.bands[2])
    }

    @Test fun `a slope is a width, and "LS 6dB" says where the shelf begins`() {
        val (centre, corner) = EqFile.read("Filter 1: ON LSC 12 dB Fc 300 Hz Gain 6 dB\nFilter 2: ON LS 6dB Fc 100 Hz Gain 6 dB")!!.bands
        assertEquals(EqBand(kind = EqKind.LOW_SHELF, freq = 300.0, gain = 6.0, q = 0.707), centre)
        assertEquals(141.4, corner.freq, 0.1)
        assertTrue(corner.q < 0.707)
    }

    @Test fun `a curve of points becomes ten bands that follow it`() {
        fun at(hz: Double) = if (hz < 200) 0.0 else if (hz < 2000) -4.0 else -8.0
        val points = (0 until 60).map { (20 * 1000.0.pow(it / 59.0)).roundToInt() }
        val got = EqFile.read("GraphicEQ: " + points.joinToString("; ") { "$it ${at(it.toDouble())}" })!!
        assertEquals(10, got.bands.size)
        for (hz in listOf(62.5, 500.0, 1000.0, 8000.0)) assertEquals(at(hz), got.preampDb + EqMath.responseDb(got.bands, hz), 0.5)
    }

    @Test fun `anything else is a no, and no more bands than can be kept`() {
        listOf("", "<html>not found</html>", "Preamp: -3 dB", "GraphicEQ: nothing", "Filter 1: ON PK Fc 0 Hz Gain 3 dB Q 1").forEach { assertNull(it, EqFile.read(it)) }
        val many = EqFile.read((1..40).joinToString("\n") { "Filter $it: ON PK Fc ${it * 100} Hz Gain 1 dB Q 1" })!!
        assertEquals(32, many.bands.size)
        assertEquals(8, many.skipped)
    }

    @Test fun `written and read again it's the same, in any language`() {
        val was = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            val file = EqFile.read(EqSoundTest.PEQDB)!!
            val written = EqFile.write(file.preampDb, file.bands)
            assertEquals(file, EqFile.read(written))
            assertTrue("other programs don't read a comma", ',' !in written)
            val odd = listOf(EqBand(on = false, kind = EqKind.NOTCH, freq = 3208.5, q = 5.0), EqBand(kind = EqKind.LOW_PASS, freq = 18_000.0))
            assertEquals(odd.map(EqBand::clean), EqFile.read(EqFile.write(0.0, odd))!!.bands)
        } finally {
            java.util.Locale.setDefault(was)
        }
    }
}
