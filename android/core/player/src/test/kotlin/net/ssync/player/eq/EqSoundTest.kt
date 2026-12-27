package net.ssync.player.eq

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class EqSoundTest {
    private var sound: EqSound? = null

    private fun processor(channels: Int = 2, rate: Int = 44_100) = EqProcessor { sound }.apply {
        configure(AudioProcessor.AudioFormat(rate, channels, C.ENCODING_PCM_16BIT))
        flush()
    }

    private fun tone(hz: Double, frames: Int, level: Double = 0.25, rate: Int = 44_100) = ShortArray(frames * 2) { i ->
        (sin(2 * PI * hz * (i / 2) / rate) * level * 32767).toInt().toShort()
    }

    /** fed in pieces, the way a player does */
    private fun EqProcessor.run(sound: ShortArray, piece: Int = 2304, at: (Int) -> Unit = {}): ShortArray {
        val out = ShortArray(sound.size)
        var i = 0
        while (i < sound.size) {
            at(i)
            val n = minOf(piece, sound.size - i)
            val b = ByteBuffer.allocateDirect(n * 2).order(ByteOrder.nativeOrder())
            for (k in 0 until n) b.putShort(sound[i + k])
            b.flip()
            queueInput(b)
            assertEquals(0, b.remaining())
            val o = getOutput()
            assertEquals("as much comes out as went in", n * 2, o.remaining())
            for (k in 0 until n) out[i + k] = o.short
            i += n
        }
        return out
    }

    private fun loud(sound: ShortArray, from: Int): Double {
        var sum = 0.0
        for (i in from until sound.size) sum += sound[i].toDouble() * sound[i]
        return 10 * log10(sum / (sound.size - from))
    }

    /** how much louder a tone comes out, once the bands have settled */
    private fun heardDb(hz: Double): Double {
        val into = tone(hz, 44_100 * 2)
        return loud(processor().run(into), 44_100 * 2) - loud(into, 44_100 * 2)
    }

    @Test fun `a headphone's file is heard as its maths says`() {
        // #3059's file, a sennheiser made into another one. the answers are another program's
        val file = EqFile.read(PEQDB)!!
        assertEquals(15, file.bands.size)
        sound = EqSound(file.preampDb, file.bands)
        val right = mapOf(30 to -3.273, 60 to -4.471, 100 to -7.082, 250 to -9.923, 700 to -7.200, 1000 to -7.509, 2600 to -5.654, 5000 to -2.452, 10000 to -1.113, 15000 to -3.466)
        for ((hz, db) in right) {
            assertEquals("$hz Hz on paper", db, file.preampDb + EqMath.responseDb(file.bands, hz.toDouble(), 44_100), 0.01)
            assertEquals("$hz Hz heard", db, heardDb(hz.toDouble()), 0.03)
        }
    }

    @Test fun `with nothing to do every sample stays as it is`() {
        val song = ShortArray(20_000) { ((it * 7919) % 65536 - 32768).toShort() }
        assertArrayEquals(song, processor().run(song, piece = 777 * 2))
        assertArrayEquals(song, EqProcessor { null }.apply { configure(AudioProcessor.AudioFormat(48_000, 5, C.ENCODING_PCM_16BIT)); flush() }.run(song, piece = 5 * 40))
    }

    @Test fun `a change mid-song has no click, whichever way it goes`() {
        val bass = EqSetting(on = true, preset = "bass").sound()
        val treble = EqSetting(on = true, preset = "treble").sound()
        val into = tone(200.0, 44_100)
        val out = processor().run(into) { i ->
            sound = when {
                i < 20_000 -> null
                i < 40_000 -> bass
                i < 60_000 -> treble
                else -> null
            }
        }
        var most = 0
        for (i in 2 until out.size) most = maxOf(most, abs(out[i] - out[i - 2]))
        val steepest = (2 * PI * 200 / 44_100 * 0.25 * 32767).toInt()
        assertTrue("jumped by $most, the tone itself moves by $steepest", most <= steepest * 1.6)
        assertArrayEquals("and at the end it's the song again", into.copyOfRange(70_000, 88_200), out.copyOfRange(70_000, 88_200))
    }

    @Test fun `every channel keeps to itself`() {
        sound = EqSetting(on = true, preset = "bass", guard = false).sound()
        val into = tone(50.0, 44_100).also { for (i in it.indices) if (i % 2 == 1) it[i] = 0 }
        val out = processor().run(into)
        assertTrue(out.filterIndexed { i, _ -> i % 2 == 1 }.all { it.toInt() == 0 })
        assertTrue(out.maxOf { it.toInt() } > 12_000)
    }

    @Test fun `the loudest song doesn't clip, unless somebody wants it to`() {
        for (preset in EqSliders.PRESETS) for (hz in listOf(40.0, 64.0, 900.0, 7000.0, 15_000.0)) {
            sound = EqSetting(on = true, preset = preset.key).sound()
            val out = processor().run(tone(hz, 22_050, level = 1.0))
            // after the first moment: a tone that starts from nothing overshoots
            assertTrue("${preset.key} at $hz Hz", out.drop(11_025).maxOf { abs(it.toInt()) } <= 32_767 * 1.0)
            assertTrue("${preset.key} at $hz Hz clips", (sound?.preampDb ?: 0.0) + EqMath.responseDb(sound?.bands.orEmpty(), hz, 44_100) <= 0.05)
        }
        val open = EqSetting(on = true, preset = "bass", guard = false)
        assertEquals(0.0, open.preampDb(), 0.0)
        val narrow = listOf(EqBand(freq = 1015.0, gain = 12.0, q = 20.0))
        assertEquals("a narrow band is seen too", 12.0, EqMath.peakDb(narrow), 0.05)
    }

    @Test fun `thirty two bands cost next to nothing`() {
        sound = EqSound(-6.0, List(32) { EqBand(freq = 40.0 * (it + 1), gain = 1.0, q = 1.0) })
        val song = tone(440.0, 44_100 * 10)
        val eq = processor()
        eq.run(song)
        val from = System.nanoTime()
        eq.run(song)
        val ms = (System.nanoTime() - from) / 1_000_000
        assertTrue("ten seconds of music took $ms ms", ms < 1500)
    }

    @Test fun `silence ends in silence`() {
        sound = EqSetting(on = true, preset = "bass").sound()
        val out = processor().run(tone(60.0, 10_000) + ShortArray(80_000))
        assertTrue(out.takeLast(20_000).all { it.toInt() == 0 })
    }

    @Test fun `off, flat, or bands that do nothing leave the song alone`() {
        assertNull(EqSetting(on = false, preset = "bass").sound())
        assertNull(EqSetting(on = true).sound())
        val idle = EqCurve("a", "Idle", filters = listOf(EqBand(on = false, freq = 100.0, gain = 9.0), EqBand(freq = 100.0)))
        assertNull(EqSetting(on = true, curve = idle).sound())
        assertEquals(1, EqSetting(on = true, curve = idle.copy(filters = listOf(EqBand(kind = EqKind.HIGH_PASS, freq = 30.0)))).sound()!!.bands.size)
    }

    companion object {
        val PEQDB = """
            Preamp: -19.8 dB
            Filter 1: ON PK Fc 20 Hz Gain 3.06 dB Q 0.400
            Filter 2: ON LSC Fc 52 Hz Gain -3.80 dB Q 0.669
            Filter 3: ON PK Fc 100 Hz Gain -1.47 dB Q 0.767
            Filter 4: ON LSC Fc 106 Hz Gain 17.45 dB Q 0.600
            Filter 5: ON PK Fc 123 Hz Gain 2.03 dB Q 0.622
            Filter 6: ON PK Fc 329 Hz Gain 5.69 dB Q 0.407
            Filter 7: ON PK Fc 844 Hz Gain 7.55 dB Q 0.627
            Filter 8: ON HSC Fc 1497 Hz Gain 0.66 dB Q 1.582
            Filter 9: ON PK Fc 2597 Hz Gain 4.92 dB Q 1.384
            Filter 10: ON PK Fc 2627 Hz Gain -3.94 dB Q 1.200
            Filter 11: ON HSC Fc 3009 Hz Gain 4.38 dB Q 0.700
            Filter 12: ON PK Fc 4081 Hz Gain -1.93 dB Q 2.138
            Filter 13: ON PK Fc 4715 Hz Gain 9.90 dB Q 0.400
            Filter 14: ON PK Fc 14563 Hz Gain -6.13 dB Q 1.324
            Filter 15: ON PK Fc 15632 Hz Gain 15.20 dB Q 0.400
        """.trimIndent()
    }
}
