package net.ssync.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** the equalizer's curves, mapped onto whatever bands a device's equalizer has */
class EqCurvesTest {
    private val five = intArrayOf(60_000, 230_000, 910_000, 3_600_000, 14_000_000)

    @Test
    fun aFiveBandDeviceGetsThePresetAsItIs() {
        val bass = EqCurves.preset("bass")!!.gainsDb
        assertArrayEquals(shortArrayOf(600, 400, 0, 0, 0), EqCurves.bandLevels(bass, five, -1500, 1500))
    }

    @Test
    fun aBandBetweenCentresReadsTheCurveOnALogScale() {
        val g = listOf(0f, 6f, 0f, 0f, 0f)
        // halfway between 60 and 230 Hz on a log scale is ~117 Hz: half of 6 dB
        val mid = kotlin.math.sqrt(60.0 * 230.0).toInt()
        assertEquals(3f, EqCurves.gainAt(g, mid), 0.05f)
        // past the ends the curve stays flat at its last value
        assertEquals(0f, EqCurves.gainAt(g, 20), 0.001f)
        assertEquals(0f, EqCurves.gainAt(listOf(0f, 0f, 0f, 0f, 5f), 20_000) - 5f, 0.001f)
    }

    @Test
    fun aDevicesRangeHoldsTheLevels() {
        val loud = listOf(12f, 12f, -12f, 0f, 0f)
        assertArrayEquals(shortArrayOf(900, 900, -900, 0, 0), EqCurves.bandLevels(loud, five, -900, 900))
    }

    @Test
    fun aDeviceWithMoreBandsGetsTheCurveAtEach() {
        val ten = intArrayOf(31_000, 62_000, 125_000, 250_000, 500_000, 1_000_000, 2_000_000, 4_000_000, 8_000_000, 16_000_000)
        val levels = EqCurves.bandLevels(EqCurves.preset("treble")!!.gainsDb, ten, -1500, 1500)
        assertEquals(10, levels.size)
        assertEquals(0.toShort(), levels[0])
        assertEquals(600.toShort(), levels[9])
        assertTrue(levels[7] in 300..600)
    }

    @Test
    fun customCurvesRoundTripAndBadOnesAreFlat() {
        val g = listOf(3f, -1.5f, 0f, 2f, 12f)
        assertEquals(g, EqCurves.parseCustom(EqCurves.formatCustom(g)))
        assertEquals(List(5) { 0f }, EqCurves.parseCustom("1,2,3"))
        assertEquals(List(5) { 0f }, EqCurves.parseCustom(null))
        assertEquals(listOf(12f, -12f, 0f, 0f, 0f), EqCurves.parseCustom("40,-40,0,0,0"))
    }

    @Test
    fun theCurveToPlayIsThePresetsOrTheCustomOne() {
        assertEquals(EqCurves.preset("vocal")!!.gainsDb, EqCurves.gainsFor("vocal", "9,9,9,9,9"))
        assertEquals(listOf(1f, 2f, 3f, 4f, 5f), EqCurves.gainsFor("custom", "1,2,3,4,5"))
        // an unknown preset from another build plays flat
        assertTrue(EqCurves.isFlat(EqCurves.gainsFor("nope", null)))
        assertFalse(EqCurves.isFlat(EqCurves.gainsFor("rock", null)))
    }

    @Test
    fun everyPresetHasFiveGainsInRangeAndAUniqueKey() {
        assertEquals(EqCurves.PRESETS.size, EqCurves.PRESETS.map { it.key }.toSet().size)
        EqCurves.PRESETS.forEach { p ->
            assertEquals(p.key, 5, p.gainsDb.size)
            assertTrue(p.key, p.gainsDb.all { it in -EqCurves.MAX_DB..EqCurves.MAX_DB })
        }
    }
}
