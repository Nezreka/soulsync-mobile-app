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
}
