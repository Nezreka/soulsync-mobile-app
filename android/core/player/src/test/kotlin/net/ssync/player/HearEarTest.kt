package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class HearEarTest {
    private val step = HearWav.SAMPLE_RATE / 20

    private fun tone(hz: Double, strength: Double, from: Int = 0) =
        ShortArray(step) { (sin(2 * PI * hz * (from + it) / HearWav.SAMPLE_RATE) * strength * 32767).toInt().toShort() }

    private fun HearEar.listen(hz: Double, strength: Double, steps: Int = 10): HearSound {
        var said = HearSound.NOTHING
        repeat(steps) { said = hear(tone(hz, strength, it * step), step) }
        return said
    }

    private fun HearSound.highest() = bands.indices.maxBy { bands[it] }

    @Test
    fun `a low note is on the left and a high one on the right`() {
        val low = HearEar().listen(150.0, 0.3).highest()
        val middle = HearEar().listen(900.0, 0.3).highest()
        val high = HearEar().listen(5_000.0, 0.3).highest()
        assertTrue("$low $middle $high", low < 6 && middle in 10..15 && high > 20)
    }

    @Test
    fun `one note is no wall of bars`() {
        val said = HearEar().listen(900.0, 0.3)
        assertEquals(1f, said.bands[said.highest()], 0.01f)
        assertTrue(said.bands.count { it > 0.5f } <= 6)
    }

    @Test
    fun `across the room it still moves, and in silence nothing does`() {
        val far = HearEar().listen(900.0, 0.02)
        assertTrue("${far.bands.max()}", far.bands.max() > 0.9f)
        assertTrue(far.loud < HearEar().listen(900.0, 0.3).loud)
        // the hum of a microphone
        val still = HearEar().listen(900.0, 0.0004)
        assertTrue("${still.bands.max()}", still.bands.max() < 0.05f)
        assertEquals(0f, still.loud, 0.05f)
    }

    @Test
    fun `after a loud song a quiet one fills the ring again`() {
        val ear = HearEar()
        ear.listen(900.0, 0.8)
        val first = ear.hear(tone(900.0, 0.03), step).bands.max()
        val later = ear.listen(900.0, 0.03, steps = 120).bands.max()
        assertTrue("$first then $later", later > first + 0.2f)
    }

    @Test
    fun `odd pieces of sound are fine`() {
        val ear = HearEar()
        assertEquals(0f, ear.hear(ShortArray(0), 0).loud, 0f)
        ear.hear(ShortArray(10), 10)
        ear.hear(ShortArray(5_000), 5_000)
        assertTrue(ear.hear(ShortArray(800), 4_000).bands.all { it.isFinite() })
    }

    @Test
    fun `a bar jumps up and sinks`() {
        val up = HearEar.ease(0f, 1f, 0.05f)
        val down = 1f - HearEar.ease(1f, 0f, 0.05f)
        assertTrue(up > 2 * down)
        assertTrue(abs(HearEar.ease(0.4f, 0.4f, 1f) - 0.4f) < 1e-6)
    }
}
