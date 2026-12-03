package net.ssync.player

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndRatingTest {

    private val credits = VideoMarker(kind = "credits", start = 1300.0, end = 1400.0)
    private val withScene = credits.copy(end = 1370.0, postCredits = MarkerSpan(1370.0, 1400.0))
    private val can = RateCan(rate = true, review = true, words = true)

    @After
    fun tearDown() = EndRating.forget()

    @Test
    fun theCreditsByTheirMarkerOrTheEndNeverTheLastScene() {
        val m = listOf(credits)
        assertFalse(EndRating.moment("movie", false, m, 1200.0, ended = false))
        assertTrue(EndRating.moment("movie", false, m, 1300.0, ended = false))
        assertTrue(EndRating.moment("episode", false, m, 1350.0, ended = false))
        // no marker: the last seconds may be the last scene, wait for the end
        assertFalse(EndRating.moment("movie", false, emptyList(), 1395.0, ended = false))
        assertTrue(EndRating.moment("movie", false, emptyList(), 1400.0, ended = true))
        // a scene after the credits: not over it
        assertTrue(EndRating.moment("movie", false, listOf(withScene), 1310.0, ended = false))
        assertFalse(EndRating.moment("movie", false, listOf(withScene), 1375.0, ended = false))
        // a song, a youtube video, a live channel: not here
        assertFalse(EndRating.moment("youtube", false, m, 1350.0, ended = true))
        assertFalse(EndRating.moment("movie", true, m, 1350.0, ended = false))
    }

    @Test
    fun asksOnlyWhenTheServerSaysSoAndSaysWhatYouGave() {
        val fresh = TitleRating(rating = null, can = can)
        assertEquals(EndRating.Show.Ask, EndRating.show(true, true, false, fresh, serverAsks = true))
        assertEquals(EndRating.Show.Nothing, EndRating.show(true, true, false, fresh, serverAsks = false))
        assertEquals(EndRating.Show.Nothing, EndRating.show(true, true, false, fresh, serverAsks = null))
        val rated = TitleRating(rating = 4.0, can = can)
        assertEquals(EndRating.Show.Gave(4.0), EndRating.show(true, true, false, rated, serverAsks = null))
        assertTrue(EndRating.shouldAskServer(true, true, false, fresh))
        assertFalse(EndRating.shouldAskServer(true, true, false, rated))
    }

    @Test
    fun nothingWhenOffForTheGuestInAPartyOrWhenItCantRate() {
        val fresh = TitleRating(rating = null, can = can)
        val rated = TitleRating(rating = 4.0, can = can)
        // Don't ask me
        assertEquals(EndRating.Show.Nothing, EndRating.show(true, false, false, rated, true))
        assertFalse(EndRating.shouldAskServer(true, false, false, fresh))
        // the guest: no social at all
        assertEquals(EndRating.Show.Nothing, EndRating.show(false, true, false, rated, true))
        assertFalse(EndRating.shouldAskServer(false, true, false, fresh))
        // a watch party
        assertEquals(EndRating.Show.Nothing, EndRating.show(true, true, true, rated, true))
        assertFalse(EndRating.shouldAskServer(true, true, true, fresh))
        // the server's can
        val cant = TitleRating(rating = null, can = RateCan())
        assertEquals(EndRating.Show.Nothing, EndRating.show(true, true, false, cant, true))
        assertFalse(EndRating.shouldAskServer(true, true, false, cant))
        // not loaded yet
        assertEquals(EndRating.Show.Nothing, EndRating.show(true, true, false, null, true))
    }

    @Test
    fun youtubeIsNeverAskedOrOfferedARating() {
        assertFalse("youtube" in PROMPT_KINDS)
        assertFalse("youtube" in MENU_RATE_KINDS)
        // the stored ratings stay readable (Your ratings lists them)
        assertTrue("youtube" in RATE_KINDS)
        assertTrue("movie" in MENU_RATE_KINDS && "movie" in PROMPT_KINDS)
    }

    @Test
    fun aTitleAskedHereIsNoted() {
        assertFalse(EndRating.askedAtEnd("movie", "7"))
        EndRating.noteAsked("movie", "7")
        assertTrue(EndRating.askedAtEnd("movie", "7"))
        assertFalse(EndRating.askedAtEnd("episode", "7"))
    }
}
