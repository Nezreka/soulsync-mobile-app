package net.ssync.app.player

import androidx.compose.ui.Alignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureBarsTest {
    @Test
    fun aYoutubeStillSitsInTheMiddleSoItsBarsAreOutside() {
        assertTrue(hasBars("https://i.ytimg.com/vi/abc123/hqdefault.jpg"))
        assertTrue(hasBars("https://i.ytimg.com/vi/abc123/sddefault.jpg"))
        assertFalse("these are wide themselves", hasBars("https://i.ytimg.com/vi/abc123/maxresdefault.jpg"))
        assertFalse(hasBars("https://i.ytimg.com/vi/abc123/mqdefault.jpg"))
        assertFalse(hasBars("https://i.ytimg.com/vi/abc123/hq720.jpg"))
        assertFalse(hasBars("https://home:8443/api/video/backdrop/movie/7?w=1280"))
        assertFalse(hasBars(null))
        assertEquals(Alignment.Center, bigPictureAt("https://i.ytimg.com/vi/abc123/hqdefault.jpg"))
        assertEquals(Alignment.TopCenter, bigPictureAt("https://home/api/video/backdrop/show/7"))
    }

    @Test
    fun aVideosPictureIsNeverItsChannelsLogo() {
        val still = "https://i.ytimg.com/vi/abc123/hqdefault.jpg"
        assertEquals(still, videoPicture(null, "https://yt3.googleusercontent.com/x=s512", still))
        assertEquals(still, videoPicture("", "https://yt3.ggpht.com/x", still))
        assertEquals("/api/video/youtube/thumb/7", videoPicture("/api/video/youtube/thumb/7", still))
        assertEquals(null, videoPicture("https://home/api/image-proxy?url=x", "file:///x.jpg", null))
    }
}
