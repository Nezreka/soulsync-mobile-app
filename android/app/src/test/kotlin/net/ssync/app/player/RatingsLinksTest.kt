package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RatingsLinksTest {

    @Test
    fun aReviewNotificationOpensItsTitleWithTheReview() {
        // review_reply and review_of_share link to the title with ?review=<id>
        assertEquals(PlayerDestination.MovieDetail(7), NotificationRoutes.destinationFor("/player/movies/7?review=12"))
        assertEquals(12, ReviewJump.idIn("/player/movies/7?review=12"))
        assertEquals(
            PlayerDestination.AlbumDetail(3, highlightTrackId = 9),
            NotificationRoutes.destinationFor("/player/music/album/3?track=9&review=4"),
        )
        assertEquals(4, ReviewJump.idIn("/player/music/album/3?track=9&review=4"))
        assertEquals(PlayerDestination.EpisodeDetail(2, 55), NotificationRoutes.destinationFor("/player/tv/2/episode/55?review=8"))
        // a season: the show, on that season
        assertEquals(
            PlayerDestination.ShowDetail(showId = 2, initialSeason = 3),
            NotificationRoutes.destinationFor("/player/tv/2?season=3&review=8"),
        )
    }

    @Test
    fun noReviewIdMeansNoJump() {
        assertNull(ReviewJump.idIn("/player/movies/7"))
        assertNull(ReviewJump.idIn("/player/movies/7?review="))
        assertNull(ReviewJump.idIn("/player/movies/7?review=abc"))
        assertNull(ReviewJump.idIn("/player/movies/7?review=0"))
        assertNull(ReviewJump.idIn("/player/movies/7?reviews=3"))
        assertNull(ReviewJump.idIn(null))
        assertEquals(5, ReviewJump.idIn("https://ss.example/player/movies/7?x=1&review=5#top"))
    }

    @Test
    fun yourRatingsHasAPage() {
        assertEquals(PlayerDestination.YourRatings, NotificationRoutes.destinationFor("/player/ratings"))
        assertEquals(PlayerDestination.YourRatings, NotificationRoutes.destinationFor("/player/ratings?kind=movie"))
    }

    @Test
    fun aBookLinkNamesTheBook() {
        assertEquals("B00X1", TitleLinks.audiobookIn("/player/audiobooks/B00X1?review=3"))
        assertEquals(PlayerDestination.Audiobooks, NotificationRoutes.destinationFor("/player/audiobooks/B00X1"))
        assertNull(TitleLinks.audiobookIn("/player/audiobooks"))
        assertNull(TitleLinks.audiobookIn("/player/movies/7"))
    }

    @Test
    fun aReviewIsTakenOnceAndOnlyByItsOwnCard() {
        ReviewJump.request(12)
        assertEquals(false, ReviewJump.take(11))
        assertEquals(true, ReviewJump.take(12))
        assertEquals(false, ReviewJump.take(12))
    }

    @Test
    fun aYoutubeLinkOpensTheChannelOnThatVideo() {
        assertEquals(
            PlayerDestination.YouTubeChannel("UC1", "Channel", focusVideoId = "abc"),
            NotificationRoutes.destinationFor("/player/youtube/UC1?video=abc&review=3"),
        )
        assertEquals(PlayerDestination.YouTubeChannel("UC1", "Channel"), NotificationRoutes.destinationFor("/player/youtube/UC1?video="))
    }
}
