package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** the same links as the server's video_href */
class YoutubeLinksTest {
    @Test
    fun `a video opens its channel on that video`() {
        assertEquals("/player/youtube/UCabc?video=dQw4w9WgXcQ", YoutubeLinks.videoHref("dQw4w9WgXcQ", "UCabc"))
    }

    @Test
    fun `no channel, no link`() {
        assertNull(YoutubeLinks.videoHref("dQw4w9WgXcQ", null))
        assertNull(YoutubeLinks.videoHref("dQw4w9WgXcQ", ""))
        assertNull(YoutubeLinks.videoHref(null, "UCabc"))
    }

    @Test
    fun `odd ids are escaped like python's quote`() {
        assertEquals("/player/youtube/a%2Fb%20c?video=x%26y", YoutubeLinks.videoHref("x&y", "a/b c"))
    }
}
