package net.ssync.app.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectVideoTest {
    @Test
    fun theFormatsTheChipDrawsItself() {
        assertEquals("video/avc", DirectVideo.mimeOf("H264"))
        assertEquals("video/hevc", DirectVideo.mimeOf("h265"))
        assertNull(DirectVideo.mimeOf("VP8"))
    }

    @Test
    fun aNewSizeStartsTheDecoderAgainOnAKeyFrameOnly() {
        val now = 1440 to 1080
        assertTrue(DirectVideo.resized(true, 1280, 960, now))
        assertTrue(DirectVideo.resized(true, 1440, 960, now))
        assertFalse(DirectVideo.resized(true, 1440, 1080, now))
        // the pictures between carry no size worth trusting
        assertFalse(DirectVideo.resized(false, 1280, 960, now))
        assertFalse(DirectVideo.resized(true, 0, 0, now))
        // started without knowing its size: the first picture is no change
        assertFalse(DirectVideo.resized(true, 1440, 1080, 0 to 0))
    }
}
