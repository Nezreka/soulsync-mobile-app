package net.ssync.player.speakers

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundMixTest {
    private val rate = 1000 // margin: 120 frames

    private fun sound(frames: Int, channels: Int = 2, at: (Int) -> Int): ByteBuffer {
        val b = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) repeat(channels) { b.putShort(at(i).toShort()) }
        b.flip()
        return b
    }

    private fun left(s: ShortArray) = IntArray(s.size / 2) { s[it * 2].toInt() }

    @Test
    fun `only what the phone has played goes out, all of it and in order`() {
        val mix = SoundMix(rate)
        var played = 0L
        val lane = mix.lane(rate, 2) { played }
        val song = sound(1000) { it + 1 }
        lane.write(song, song.remaining())
        assertEquals("the buffer stays where it was", 4000, song.remaining())
        // nothing played: silence, though a second of it is here
        assertArrayEquals(IntArray(50), left(mix.take(50)))
        played = 100
        assertArrayEquals("not enough ahead yet", IntArray(50), left(mix.take(50)))
        played = 150
        assertArrayEquals(IntArray(50) { it + 1 }, left(mix.take(50)))
        played = 200
        assertArrayEquals(IntArray(50) { it + 51 }, left(mix.take(50)))
        // paused: what it had played still comes, then silence, then it goes on where it was
        val rest = left(mix.take(200))
        assertArrayEquals(IntArray(200) { if (it < 100) it + 101 else 0 }, rest)
        played = 350
        assertArrayEquals(IntArray(100) { it + 201 }, left(mix.take(100)))
    }

    @Test
    fun `two decks are one sound, each as loud as it's set`() {
        val mix = SoundMix(rate)
        val a = mix.lane(rate, 2) { 1000L }
        val b = mix.lane(rate, 1) { 1000L }
        a.gain = 0.5f
        a.write(sound(500) { 1000 }, 2000)
        b.write(sound(500, channels = 1) { 300 }, 1000)
        assertArrayEquals(IntArray(100) { 800 }, left(mix.take(100)))
        // a fade is a slope, not a step
        a.gain = 0f
        val fade = left(mix.take(100))
        assertEquals(800, fade[0])
        assertTrue(fade.toList().zipWithNext().all { (x, y) -> y <= x && x - y <= 6 })
        assertArrayEquals(IntArray(100) { 300 }, left(mix.take(100)))
        // louder than there's room for doesn't wrap round
        a.gain = 1f
        a.write(sound(500) { 32000 }, 2000)
        b.write(sound(500, channels = 1) { 32000 }, 1000)
        repeat(3) { mix.take(100) }
        assertEquals(32767, left(mix.take(100))[99])
    }

    @Test
    fun `the end of a song is played out, a cut is a cut`() {
        val mix = SoundMix(rate)
        var played = 200L
        val lane = mix.lane(rate, 2) { played }
        lane.write(sound(300) { 7 }, 1200)
        mix.take(100)
        lane.ends()
        // the phone's count starts over when it's told to stop
        played = 0
        lane.close()
        assertArrayEquals(IntArray(250) { if (it < 200) 7 else 0 }, left(mix.take(250)))
        assertNull("nobody plays", mix.ahead())

        val cut = mix.lane(rate, 2) { 1000L }
        cut.write(sound(300) { 9 }, 1200)
        assertEquals(180, mix.ahead())
        cut.close()
        assertArrayEquals(IntArray(100), left(mix.take(100)))
        assertEquals(100, mix.silentMs)
    }

    @Test
    fun `another rate is the same sound`() {
        for ((from, to) in listOf(48000 to 44100, 96000 to 44100, 22050 to 44100)) {
            val turn = RateTurner(from, to)
            val hz = 1000.0
            val out = ArrayList<Float>()
            // in uneven pieces, as a player gives them
            var at = 0
            for (piece in generateSequence(1) { it % 700 + 131 }.takeWhile { at < from }) {
                out += turn.turn(FloatArray(piece * 2) { (10000 * sin(2 * PI * hz * (at + it / 2) / from)).toFloat() }.also { at += piece }).toList()
            }
            val left = out.filterIndexed { i, _ -> i % 2 == 0 }
            assertEquals("$from: as long as it was", at.toDouble() * to / from, left.size.toDouble(), 80.0)
            // against the best fitting pure tone: what's left over is noise
            val some = left.subList(1000, 1000 + to / 10)
            val s = some.indices.sumOf { some[it] * sin(2 * PI * hz * it / to) } * 2 / some.size
            val c = some.indices.sumOf { some[it] * sin(2 * PI * hz * it / to + PI / 2) } * 2 / some.size
            assertEquals("$from: as loud as it was", 10000.0, sqrt(s * s + c * c), 30.0)
            val worst = some.indices.maxOf { abs(some[it] - s * sin(2 * PI * hz * it / to) - c * sin(2 * PI * hz * it / to + PI / 2)) }
            assertTrue("$from: clean, was $worst", worst < 12)
        }
    }

    @Test
    fun `what the new rate can't hold is taken out, not folded back`() {
        val turn = RateTurner(96000, 44100)
        val out = turn.turn(FloatArray(96000 * 2) { (10000 * sin(2 * PI * 30000.0 * (it / 2) / 96000)).toFloat() })
        assertTrue(out.drop(400).dropLast(400).maxOf { abs(it) } < 30)
    }

    @Test
    fun `as much goes out as time goes by, a hair more when the phone is quicker`() {
        val even = SoundPace(44100)
        assertEquals(0, even.due(5_000_000_000, null))
        assertEquals(441000, (1..1000).sumOf { even.due(5_000_000_000 + it * 10_000_000L, 0) })
        val ahead = SoundPace(44100).also { it.due(0, null) }
        val more = (1..1000).sumOf { ahead.due(it * 10_000_000L, 44100) }
        assertEquals(441000 * 1.005, more.toDouble(), 2.0)
        // asleep for a minute: it doesn't send a minute at once
        assertEquals(44100, SoundPace(44100).also { it.due(0, null) }.due(60_000_000_000, null))
    }

    @Test
    fun `a wav says how long it is`() {
        val head = ByteBuffer.wrap(Wav.head(44100, SoundServer.ENDLESS)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(head.array(), 0, 4))
        assertEquals(44100, head.getInt(24))
        assertEquals(176400, head.getInt(28))
        assertEquals(SoundServer.ENDLESS, head.getInt(40).toLong() and 0xFFFFFFFFL)
        assertEquals("whole frames", 0L, SoundServer.ENDLESS % 4)
        val chime = Wav.chime(44100)
        assertEquals(chime.size - 44, ByteBuffer.wrap(chime).order(ByteOrder.LITTLE_ENDIAN).getInt(40))
    }
}
