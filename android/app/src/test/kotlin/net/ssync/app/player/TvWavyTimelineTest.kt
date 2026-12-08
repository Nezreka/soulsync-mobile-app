package net.ssync.app.player

import net.ssync.player.VideoChapter
import net.ssync.player.VideoMarker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvWavyTimelineTest {
    private fun ch(startMs: Long, title: String) = VideoChapter(startMs, null, title, null)

    @Test
    fun `a held key goes faster, a long film's longest step is a hundredth of it`() {
        assertEquals(10_000L, TimelineMath.step(0, 7_200_000L))
        assertEquals(10_000L, TimelineMath.step(3, 7_200_000L))
        assertEquals(30_000L, TimelineMath.step(4, 7_200_000L))
        assertEquals(72_000L, TimelineMath.step(20, 7_200_000L))
        // a short video never steps less than a minute once held long
        assertEquals(60_000L, TimelineMath.step(20, 1_200_000L))
    }

    @Test
    fun `the chapter is the last one started, a nameless one is no chapter`() {
        val chapters = listOf(ch(0, "Opening"), ch(600_000, "The heist"), ch(1_800_000, ""))
        assertEquals("Opening", TimelineMath.chapterAt(chapters, 10_000)?.title)
        assertEquals("The heist", TimelineMath.chapterAt(chapters, 600_000)?.title)
        assertNull(TimelineMath.chapterAt(chapters, 1_900_000))
        assertNull(TimelineMath.chapterAt(emptyList(), 5_000))
    }

    @Test
    fun `chapter gaps skip the very start and end, and need a length`() {
        val chapters = listOf(ch(0, "a"), ch(1_000_000, "b"), ch(1_999_000, "c"))
        assertEquals(listOf(0.5f), TimelineMath.chapterCuts(chapters, 2_000_000))
        assertEquals(emptyList<Float>(), TimelineMath.chapterCuts(chapters, 0))
    }

    @Test
    fun `intros and credits are fractions of the length, empty spans dropped`() {
        val spans = TimelineMath.markerSpans(
            listOf(VideoMarker("intro", 30.0, 90.0), VideoMarker("credits", 100.0, 100.0)),
            200_000,
        )
        assertEquals(listOf(0.15f to 0.45f), spans)
    }

    @Test
    fun `fractions stay on the track`() {
        assertEquals(0f, TimelineMath.fraction(5_000, 0))
        assertEquals(1f, TimelineMath.fraction(9_000, 5_000))
        assertEquals(0.5f, TimelineMath.fraction(2_500, 5_000))
    }
}
