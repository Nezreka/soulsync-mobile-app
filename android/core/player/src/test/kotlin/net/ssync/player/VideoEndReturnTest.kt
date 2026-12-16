package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEndReturnTest {
    @Test
    fun eachKindGoesToItsPage() {
        assertEquals(VideoEndReturn.Page.Movie(7), VideoEndReturn.page("movie", "7", null, live = false))
        assertEquals(
            VideoEndReturn.Page.Show(3, 2, 5),
            VideoEndReturn.page("episode", "41", "3", live = false, showId = 3, season = 2, episodeNumber = 5),
        )
        assertEquals(VideoEndReturn.Page.Channel("UC1", "abc"), VideoEndReturn.page("youtube", "abc", "UC1", live = false))
    }

    @Test
    fun anEpisodeWithoutItsContextStillGoesToTheShow() {
        assertEquals(VideoEndReturn.Page.Show(3, null, null), VideoEndReturn.page("episode", "41", "3", live = false))
        // a number with no season can't be placed: the show alone
        assertEquals(VideoEndReturn.Page.Show(3, null, null), VideoEndReturn.page("episode", "41", "3", live = false, episodeNumber = 5))
    }

    @Test
    fun noPageJustCloses() {
        assertNull(VideoEndReturn.page("movie", "7", null, live = true))
        assertNull(VideoEndReturn.page("home", "9", null, live = false))
        assertNull(VideoEndReturn.page("youtube", "abc", null, live = false))
        assertNull(VideoEndReturn.page("youtube", "abc", "", live = false))
        assertNull(VideoEndReturn.page("episode", "41", null, live = false))
    }

    @Test
    fun somethingNextTheGuideATrailerOrTheMiniPlayerStay() {
        assertTrue(VideoEndReturn.returns(hasNext = false, live = false, itemType = "episode", minimized = false))
        assertFalse(VideoEndReturn.returns(hasNext = true, live = false, itemType = "episode", minimized = false))
        assertFalse(VideoEndReturn.returns(hasNext = false, live = true, itemType = "movie", minimized = false))
        assertFalse(VideoEndReturn.returns(hasNext = false, live = false, itemType = "trailer", minimized = false))
        assertFalse(VideoEndReturn.returns(hasNext = false, live = false, itemType = "movie", minimized = true))
    }

    @Test
    fun aKeyOrTouchAfterTheEndHoldsIt() {
        val end = 100_000L
        assertTrue(VideoEndReturn.due(end, lastActivityMs = end - 5, nowMs = end + VideoEndReturn.AFTER_MS))
        assertFalse(VideoEndReturn.due(end, lastActivityMs = end - 5, nowMs = end + VideoEndReturn.AFTER_MS - 1))
        assertFalse(VideoEndReturn.due(end, lastActivityMs = end + 3_000, nowMs = end + VideoEndReturn.AFTER_MS))
    }
}
