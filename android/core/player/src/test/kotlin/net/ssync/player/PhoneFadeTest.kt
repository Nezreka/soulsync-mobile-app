package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** the ordinary crossfade: the first song's end over the second's start, and nothing missing in between */
class PhoneFadeTest {
    private val rate = 44_100

    /** left and right differ, and no two moments are the same */
    private fun song(frames: Int, seed: Int, channels: Int = 2, rate: Int = this.rate) = MixDecoder.Sound(
        rate, channels,
        ShortArray(frames * channels) { i ->
            val t = i / channels
            (9_000 * sin(t * (0.02 + seed * 0.007) + t.toDouble() * t * 1e-9) * (if (i % channels == 0) 1.0 else 0.5)).toInt().toShort()
        },
    )

    private fun loudness(s: SongMix, from: Double, to: Double): Double {
        val a = (from * s.rate).toInt() * 2
        val b = (to * s.rate).toInt() * 2
        return sqrt((a until b).sumOf { s.sound[it].toDouble() * s.sound[it] } / (b - a))
    }

    @Test fun `it begins as the first song, ends as the second, and both are in between`() {
        val end = song(rate * 8, 1)
        val start = song(rate * 6, 2)
        val m = PhoneFade.mix(end, start, 200.0, 4, rate)!!
        assertEquals(200.0 - 6.5, m.times.outS, 1e-9)
        assertEquals(6.0, m.times.inS, 1e-9)
        assertEquals((8.5 * rate).toInt(), m.frames)
        // the first song's last sample is where its fade ends
        val first = end.samples.size / 2 - (6.5 * rate).toInt()
        for (i in 0 until (2.5 * rate).toInt() * 2 step 997) assertEquals(end.samples[first * 2 + i], m.sound[i])
        for (i in 0 until 2 * rate * 2 step 997) assertEquals(start.samples[4 * rate * 2 + i], m.sound[(6.5 * rate).toInt() * 2 + i])
        val at = (4.5 * rate).toInt()
        val half = PI / 4
        val wanted = end.samples[(first + at) * 2] * cos(half) + start.samples[2 * rate * 2] * sin(half)
        assertTrue(abs(m.sound[at * 2] - wanted) < 3)
        // two different sounds stay as loud all the way through
        val steady = loudness(m, 0.0, 2.5)
        for (s in 0..15) assertEquals("at ${2.5 + s * 0.25}", steady, loudness(m, 2.5 + s * 0.25, 2.75 + s * 0.25), steady * 0.12)
    }

    @Test fun `each is as loud as it plays by itself`() {
        val m = PhoneFade.mix(song(rate * 8, 1), song(rate * 6, 2), 200.0, 4, rate, fromDb = -6.0206f, toDb = -12.0412f)!!
        val plain = PhoneFade.mix(song(rate * 8, 1), song(rate * 6, 2), 200.0, 4, rate)!!
        assertEquals(loudness(plain, 0.0, 2.0) / 2, loudness(m, 0.0, 2.0), 5.0)
        assertEquals(loudness(plain, 7.0, 8.0) / 4, loudness(m, 7.0, 8.0), 5.0)
        // turned up further than there is room
        val loud = PhoneFade.mix(song(rate * 8, 1), song(rate * 6, 2), 200.0, 4, rate, fromDb = 14f, toDb = 14f)!!
        assertEquals(32767, loud.sound.maxOf { it.toInt() })
    }

    @Test fun `one channel, and another rate`() {
        val m = PhoneFade.mix(song(48_000 * 8, 1, rate = 48_000), song(rate * 6, 2, channels = 1), 200.0, 4, rate)!!
        assertEquals((8.5 * rate).toInt(), m.frames)
        assertEquals(m.sound[(8 * rate) * 2], m.sound[(8 * rate) * 2 + 1])
        assertNull("five channels", PhoneFade.mix(song(rate * 8, 1, channels = 6), song(rate * 6, 2), 200.0, 4, rate))
    }

    @Test fun `songs too short for it`() {
        assertNull(PhoneFade.mix(song(rate * 8, 1), song(rate * 6, 2), 12.0, 4, rate))
        assertNotNull(PhoneFade.mix(song(rate * 8, 1), song(rate * 6, 2), 13.0, 4, rate))
        assertNull("the next is over before the fade is", PhoneFade.mix(song(rate * 8, 1), song(rate * 5, 2), 200.0, 4, rate))
        assertNull("not all of the end is there", PhoneFade.mix(song(rate * 5, 1), song(rate * 6, 2), 200.0, 4, rate))
        assertNull(PhoneFade.mix(song(rate * 8, 1), song(rate * 6, 2), 200.0, 0, rate))
    }
}
