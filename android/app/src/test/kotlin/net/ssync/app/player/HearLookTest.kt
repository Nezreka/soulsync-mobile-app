package net.ssync.app.player

import net.ssync.player.HearEar
import net.ssync.player.HearRecording
import net.ssync.player.HearResult
import net.ssync.player.HearSound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HearLookTest {
    private val music = HearSound(FloatArray(HearEar.BANDS) { if (it < 4) 1f else 0.2f }, 0.8f)

    private fun OrbMotion.run(mood: OrbMood, live: HearLive?, seconds: Float, still: Boolean = false) =
        repeat((seconds * 60).toInt()) { step(mood, live, 1 / 60f, still, now = 0) }

    @Test
    fun `the ring is the music, and it's gone when the microphone is off`() {
        val live = HearLive().apply { sound = music }
        val m = OrbMotion()
        m.run(OrbMood.LISTEN, live, 1f)
        assertTrue("low notes at the bottom ${m.bar(1f)} ${m.bar(0f)}", m.bar(1f) > 0.95f && m.bar(0f) < 0.3f)
        assertTrue(m.listen > 0.95f && !m.calm)
        // the last sound is still there: nothing may move to it any more
        m.run(OrbMood.SEARCH, live, 2f)
        assertTrue(m.bars.all { it < 0.01f })
        assertTrue(m.search > 0.95f && m.listen < 0.01f)
        m.run(OrbMood.REST, live, 2f)
        assertTrue(m.calm)
    }

    @Test
    fun `stopped early, the line runs full`() {
        val m = OrbMotion()
        m.run(OrbMood.SEARCH, HearLive(), 2f)
        assertEquals(1f, m.part, 0.01f)
        m.run(OrbMood.REST, null, 0.1f)
        assertEquals(0f, m.part, 0f)
    }

    @Test
    fun `where motion is off nothing goes round or breathes`() {
        val m = OrbMotion()
        m.run(OrbMood.SEARCH, HearLive(), 1f, still = true)
        assertEquals(0f, m.time, 0f)
        assertEquals("it's there at once", 1f, m.search, 0f)
    }

    @Test
    fun `how much of the listen is over`() {
        val live = HearLive()
        assertEquals("the microphone isn't on yet", 0f, live.part(9_000), 0f)
        live.since = 1_000
        assertEquals(0.5f, live.part(1_000 + HearRecorder.MAX_SECONDS * 500L), 0.001f)
        assertEquals(1f, live.part(90_000), 0f)
        live.reset()
        assertEquals(0f, live.part(90_000), 0f)
    }

    @Test
    fun `while the microphone is on the page says so`() {
        assertEquals("Listening...", HearUi.Listening(searching = false).says(false).title)
        assertEquals("others are asked while it still listens", "Listening...", HearUi.Listening(searching = false, others = true).says(true).title)
        assertEquals("Searching...", HearUi.Listening(searching = true, others = true).says(false).title)
        assertTrue(HearUi.Listening(searching = false).says(tooQuiet = true).text!!.contains("closer"))
        assertEquals("why", HearUi.Failed("why").says(false).text)
        assertEquals("Tap to listen", HearUi.Idle.says(false).title)
    }

    @Test
    fun `the cover leaves room for the button on every phone`() {
        assertEquals("a small phone", 170, hearCoverSide(360, 640))
        assertEquals("a tall one", 295, hearCoverSide(411, 915))
        assertEquals("a tablet", 296, hearCoverSide(800, 1280))
        assertEquals("on its side the page scrolls", 148, hearCoverSide(800, 360))
    }

    @Test
    fun `the line that's sung`() {
        val lines = listOf(1_000L, 4_000L, 9_000L).map { SyncedLyricLine(it, "line $it") }
        assertEquals(listOf(-1, 0, 0, 1, 2), listOf(0L, 1_000L, 3_999L, 4_000L, 60_000L).map { SungNow.line(lines, it) })
        assertEquals(-1, SungNow.line(emptyList(), 5))
        assertEquals("1:04", SungNow.clock(64_900))
    }

    @Test
    fun `only a song that was just heard has a place`() {
        val song = HearResult(recording = HearRecording(title = "a", artist = "b"), songAtS = 10.0)
        assertNull(song.placeNow(50_000))
        assertEquals(15_000L, song.copy(micAt = 45_000).placeNow(50_000))
    }
}
