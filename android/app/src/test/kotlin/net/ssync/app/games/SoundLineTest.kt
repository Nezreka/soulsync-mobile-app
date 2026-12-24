package net.ssync.app.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sin

/** a PC's surround sound mustn't come later and later after its picture */
class SoundLineTest {
    /** ten seconds with [waiting] frames in line that only being shorter takes away: what's left of it */
    private fun after(waiting: Int, seconds: Int, line: SoundLine = SoundLine(), wobble: Int = 0): Int {
        var now = waiting
        for (i in 0 until seconds * SoundLine.LOOK) now -= line.shorter(now + if (i % 4 == 0) 0 else wobble)
        return now
    }

    @Test
    fun `what stands in line for nothing goes away and what is needed stays`() {
        assertEquals(SoundLine.SPARE, after(2400, 15))
        assertEquals(400, after(400, 15)) // short already
        assertEquals(SoundLine.SPARE, after(SoundLine.SPARE, 15))
        // the lowest it ever was counts: it swings by twenty milliseconds as the output takes its share
        assertEquals(SoundLine.SPARE, after(1400, 15, wobble = 960))
    }

    @Test
    fun `it goes slowly enough not to be heard`() {
        val line = SoundLine()
        repeat(SoundLine.LOOK - 1) { assertEquals(0, line.shorter(2400)) }
        repeat(50) { assertTrue(line.shorter(2400) <= SoundLine.STEP) }
    }

    @Test
    fun `one that ran dry keeps more from then on`() {
        val line = SoundLine()
        after(2000, 12, line)
        line.ranDry()
        assertEquals(2 * SoundLine.SPARE, after(2000, 12, line))
        repeat(10) { line.ranDry() }
        assertEquals(4 * SoundLine.SPARE, after(2880, 12, line)) // and never without end
    }

    @Test
    fun `ten milliseconds in fewer frames sound the same`() {
        val channels = 6
        fun at(i: Double, c: Int) = 9000 * sin(i * 0.05 * (c + 1))
        val sound = ByteBuffer.allocateDirect(480 * channels * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until 480) for (c in 0 until channels) sound.putShort((i * channels + c) * 2, at(i.toDouble(), c).toInt().toShort())
        val into = ByteBuffer.allocateDirect(2 * 480 * channels * 2).order(ByteOrder.nativeOrder())
        assertEquals(478, SoundLine.shorten(sound, 480, channels, 2, into))
        for (c in 0 until channels) {
            // the ends are where they were, so it fits onto what comes before and after
            assertEquals(sound.getShort(c * 2), into.getShort(c * 2))
            assertEquals(sound.getShort((479 * channels + c) * 2), into.getShort((477 * channels + c) * 2))
            // and every frame is the curve itself, a little further on
            for (i in 0 until 478) assertTrue(abs(into.getShort((i * channels + c) * 2) - at(i * 479.0 / 477, c)) < 120)
        }
    }
}
