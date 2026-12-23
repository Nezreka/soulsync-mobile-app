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

    @Test fun `a chip from before low latency had a name is asked in its maker's words`() {
        assertEquals(2, DirectVideo.makersLowLatency("OMX.qcom.video.decoder.avc").size)
        assertEquals(listOf("vendor.rtc-ext-dec-low-latency.enable"), DirectVideo.makersLowLatency("c2.exynos.h264.decoder"))
        assertEquals(listOf("vendor.low-latency.enable"), DirectVideo.makersLowLatency("OMX.amlogic.avc.decoder.awesome"))
        assertEquals(listOf("vdec-lowlatency"), DirectVideo.makersLowLatency("OMX.MTK.VIDEO.DECODER.AVC"))
        assertEquals(emptyList<String>(), DirectVideo.makersLowLatency("OMX.Nvidia.h264.decode"))
    }
}
