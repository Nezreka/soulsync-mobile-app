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
        assertTrue(VideoEndReturn.returns(hasNext = false, live = false, itemType = "episode", minimized = false, inPip = false))
        assertFalse(VideoEndReturn.returns(hasNext = true, live = false, itemType = "episode", minimized = false, inPip = false))
        assertFalse(VideoEndReturn.returns(hasNext = false, live = true, itemType = "movie", minimized = false, inPip = false))
        assertFalse(VideoEndReturn.returns(hasNext = false, live = false, itemType = "trailer", minimized = false, inPip = false))
        assertFalse(VideoEndReturn.returns(hasNext = false, live = false, itemType = "movie", minimized = true, inPip = false))
        // picture in picture: the small window plays on, nothing navigates under it
        assertFalse(VideoEndReturn.returns(hasNext = false, live = false, itemType = "movie", minimized = false, inPip = true))
    }

    @Test
    fun aKeyOrTouchAfterTheEndHoldsIt() {
        val end = 100_000L
        assertTrue(VideoEndReturn.due(end, lastActivityMs = end - 5, nowMs = end + VideoEndReturn.AFTER_MS, hasNext = false))
        assertFalse(VideoEndReturn.due(end, lastActivityMs = end - 5, nowMs = end + VideoEndReturn.AFTER_MS - 1, hasNext = false))
        assertFalse(VideoEndReturn.due(end, lastActivityMs = end + 3_000, nowMs = end + VideoEndReturn.AFTER_MS, hasNext = false))
        // an up next that landed during the wait: up next takes over
        assertFalse(VideoEndReturn.due(end, lastActivityMs = end - 5, nowMs = end + VideoEndReturn.AFTER_MS, hasNext = true))
    }

    @Test
    fun theWaitSaysWhereItGoesAndAKeyHidesIt() {
        val end = 100_000L
        assertEquals("Back to Lost in 10", VideoEndReturn.countdownText(end, end, end - 1, "Lost", hasPage = true, hasNext = false))
        assertEquals("Back to Lost in 7", VideoEndReturn.countdownText(end + 3_000, end, end - 1, "Lost", hasPage = true, hasNext = false))
        assertEquals("Back to its page in 1", VideoEndReturn.countdownText(end + 9_500, end, 0L, null, hasPage = true, hasNext = false))
        assertEquals("Closing in 10", VideoEndReturn.countdownText(end, end, 0L, null, hasPage = false, hasNext = false))
        // pressed something after the end: it stays, the countdown goes
        assertNull(VideoEndReturn.countdownText(end + 2_000, end, end + 1_000, "Lost", hasPage = true, hasNext = false))
        // something turned up next: the countdown goes, up next shows
        assertNull(VideoEndReturn.countdownText(end + 2_000, end, end - 1, "Lost", hasPage = true, hasNext = true))
    }

    @Test
    fun theNameIsTheShowTheMovieOrTheChannel() {
        assertEquals("Heat", VideoEndReturn.pageName("movie", "Heat", ""))
        assertEquals("Lost", VideoEndReturn.pageName("episode", "Pilot", "Lost • S1E1"))
        assertNull(VideoEndReturn.pageName("episode", "Pilot", "S1 E1"))
        assertEquals("Chan", VideoEndReturn.pageName("youtube", "Clip", "Chan"))
        assertNull(VideoEndReturn.pageName("home", "x", "y"))
    }
}
