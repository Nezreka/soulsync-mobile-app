package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerLinksTest {
    @Test
    fun `youtube progress links to its channel on that video`() {
        assertEquals("/player/youtube/UCabc?video=vid1", PlayerLinks.progressHref("youtube", "vid1", "UCabc"))
        assertEquals("UCabc", PlayerLinks.progressParentId("youtube", "UCabc"))
    }

    @Test
    fun `youtube progress without a channel keeps the youtube page`() {
        assertEquals("/player/youtube", PlayerLinks.progressHref("youtube", "vid1", null))
        assertNull(PlayerLinks.progressParentId("youtube", null))
    }

    @Test
    fun `other kinds keep their links and send no parent`() {
        assertEquals("/player/movies/12", PlayerLinks.progressHref("movie", "12", null))
        assertEquals("/player/tv/7", PlayerLinks.progressHref("episode", "99", "7"))
        assertEquals("/player/tv", PlayerLinks.progressHref("episode", "99", null))
        assertEquals("/player/music", PlayerLinks.progressHref("track", "5", "3"))
        assertNull(PlayerLinks.progressParentId("episode", "7"))
    }

    @Test
    fun `details on a youtube watching card opens its channel on that video`() {
        assertEquals(
            PlayerDestination.YouTubeChannel("UCabc", "Some Channel", "vid1"),
            PlayerLinks.watchingDetails("youtube", "vid1", "UCabc", "Some Channel"),
        )
        assertEquals(PlayerDestination.YouTube, PlayerLinks.watchingDetails("youtube", "vid1", null, null))
        assertEquals(
            PlayerDestination.YouTubeChannel("UCabc", "Channel", "vid1"),
            PlayerLinks.watchingDetails("youtube", "vid1", "UCabc", " "),
        )
    }

    @Test
    fun `details on other cards are unchanged`() {
        assertEquals(PlayerDestination.MovieDetail(4), PlayerLinks.watchingDetails("movie", "4", null, null))
        assertEquals(PlayerDestination.ShowDetail(7), PlayerLinks.watchingDetails("episode", "99", "7", null))
        assertEquals(PlayerDestination.AlbumDetail(3), PlayerLinks.watchingDetails("track", "5", "3", null))
        assertNull(PlayerLinks.watchingDetails("episode", "99", null, null))
    }
}
