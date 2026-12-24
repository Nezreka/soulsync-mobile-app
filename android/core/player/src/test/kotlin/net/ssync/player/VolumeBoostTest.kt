package net.ssync.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class VolumeBoostTest {
    private var gain = 1f

    private fun boost(channels: Int = 2, rate: Int = 48_000) = VolumeBoost { gain }.apply {
        configure(AudioProcessor.AudioFormat(rate, channels, C.ENCODING_PCM_16BIT))
        flush()
    }

    private fun tone(frames: Int, channels: Int, level: Double, hz: Double = 440.0): ShortArray =
        ShortArray(frames * channels) { i -> (sin(2 * PI * hz * (i / channels) / 48_000) * level * 32767).toInt().toShort() }

    /** fed in pieces, like a player does, and to its end */
    private fun VolumeBoost.run(sound: ShortArray, piece: Int = 1152 * 2, at: (Int) -> Unit = {}): ShortArray {
        val out = ArrayList<Short>()
        fun take() {
            val b = getOutput()
            while (b.remaining() >= 2) out += b.short
        }
        var i = 0
        while (i < sound.size) {
            at(i)
            val n = minOf(piece, sound.size - i)
            val b = ByteBuffer.allocateDirect(n * 2).order(ByteOrder.nativeOrder())
            for (k in 0 until n) b.putShort(sound[i + k])
            b.flip()
            queueInput(b)
            assertEquals(0, b.remaining())
            take()
            i += n
        }
        queueEndOfStream()
        take()
        assertTrue(isEnded())
        return out.toShortArray()
    }

    @Test fun `at 100 every sample is the original's, to the last one`() {
        val sound = tone(20_000, 2, 1.0)
        assertArrayEquals(sound, boost().run(sound))
        val odd = tone(4_321, 6, 0.9)
        assertArrayEquals(odd, boost(6).run(odd, piece = 6 * 77))
        val short = tone(50, 2, 0.5)
        assertArrayEquals("shorter than what it holds back", short, boost().run(short))
    }

    @Test fun `quiet sound is simply half as loud again`() {
        gain = 1.5f
        val sound = tone(20_000, 2, 0.4)
        val out = boost().run(sound)
        assertEquals(sound.size, out.size)
        for (i in sound.indices) assertEquals(sound[i] * 1.5, out[i].toDouble(), 1.0)
    }

    @Test fun `loud sound stays below full scale without being cut off`() {
        gain = 1.5f
        // quiet, then as loud as it gets at once, then quiet again
        val sound = tone(9_600, 2, 0.1) + tone(9_600, 2, 1.0) + tone(48_000, 2, 0.1)
        val out = boost().run(sound)
        assertEquals(sound.size, out.size)
        assertTrue(out.all { abs(it.toInt()) <= 32767 })
        // cut off would be a row of samples at the top: a sine only touches it
        var row = 0
        var longest = 0
        for (i in out.indices step 2) {
            row = if (abs(out[i].toInt()) >= 32760) row + 1 else 0
            longest = maxOf(longest, row)
        }
        assertTrue("$longest samples in a row at the top", longest <= 4)
        // the loud part is as loud as it can be, the end has its gain back
        assertTrue(out.slice(24_000 until 30_000).maxOf { abs(it.toInt()) } > 32_000)
        val end = out.size - 2_000
        for (i in end until out.size) assertEquals(sound[i] * 1.5, out[i].toDouble(), 2.0)
    }

    @Test fun `one loud channel turns the others down with it`() {
        gain = 1.5f
        val sound = ShortArray(20_000 * 2) { i -> if (i % 2 == 0) 32767 else 8000 }
        val out = boost().run(sound)
        for (i in 10_000 until 30_000 step 2) {
            assertEquals(32767.0, out[i].toDouble(), 2.0)
            assertEquals(8000.0, out[i + 1].toDouble(), 2.0)
        }
    }

    @Test fun `turned while it plays there's no jump in it`() {
        val sound = ShortArray(48_000 * 2) { 10_000 }
        val out = boost().run(sound) { gain = if (it > 40_000) 1f else if (it > 10_000) 1.5f else 1f }
        assertEquals(10_000, out[8_000].toInt())
        assertEquals(15_000, out[38_000].toInt())
        assertEquals(10_000, out[60_000].toInt())
        var jump = 0
        for (i in 2 until out.size) jump = maxOf(jump, abs(out[i] - out[i - 2]))
        assertTrue("$jump from one sample to the next", jump < 40)
    }

    @Test fun `after a skip nothing of the old place is left`() {
        val b = boost()
        val old = ByteBuffer.allocateDirect(4_000).order(ByteOrder.nativeOrder())
        repeat(2_000) { old.putShort(9_999) }
        old.flip()
        b.queueInput(old)
        b.getOutput()
        b.flush()
        val sound = tone(5_000, 2, 0.5)
        assertArrayEquals(sound, b.run(sound))
    }
}
