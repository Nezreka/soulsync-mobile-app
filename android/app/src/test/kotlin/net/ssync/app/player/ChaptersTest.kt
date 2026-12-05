package net.ssync.app.player

import net.ssync.player.VideoChapter
import org.junit.Assert.assertEquals
import org.junit.Test

/** the chapter picker: which chapter is playing, and how a start reads */
class ChaptersTest {
    private val chapters = listOf(
        VideoChapter(0, 60_000, "Cold open", null),
        VideoChapter(60_000, 600_000, "Act one", null),
        VideoChapter(600_000, null, "Act two", null),
    )

    @Test
    fun theChapterPlayingIsTheLastOneStartedAtOrBefore() {
        assertEquals(0, Chapters.currentIndex(chapters, 0))
        assertEquals(0, Chapters.currentIndex(chapters, 59_999))
        assertEquals(1, Chapters.currentIndex(chapters, 60_000))
        assertEquals(2, Chapters.currentIndex(chapters, 3_600_000))
        assertEquals(-1, Chapters.currentIndex(listOf(VideoChapter(5_000, null, "late", null)), 1_000))
        assertEquals(-1, Chapters.currentIndex(emptyList(), 1_000))
    }

    @Test
    fun aStartReadsLikeAClock() {
        assertEquals("0:00", Chapters.clock(0))
        assertEquals("4:05", Chapters.clock(245_000))
        assertEquals("1:02:09", Chapters.clock(3_729_000))
    }
}
