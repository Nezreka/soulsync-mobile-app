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

    @Test fun `a picture the chip kept isn't waited for`() {
        val chip = InTheChip()
        for (i in 1L..4L) chip.went(us = i * 16_683, captureNs = i, atNs = i * 10)
        // the first two never came out: the third is on time, with one behind it
        val (third, behind) = chip.came(3 * 16_683)!!
        assertEquals(3L to 30L, third.captureNs to third.atNs)
        assertEquals(1, behind)
        assertNull(chip.came(16_683)) // too late now, and no pile
        assertEquals(0, chip.came(4 * 16_683)!!.second)
        assertNull(chip.came(99))
    }

    @Test fun `the clock of the stream may start over`() {
        val chip = InTheChip()
        chip.went(47_721_858_000, 1, 1)
        chip.went(0, 2, 2)
        chip.went(16_683, 3, 3)
        assertEquals(1, chip.came(0)!!.second)
        assertEquals(0, chip.came(16_683)!!.second)
    }

    @Test fun `room for a 4K picture`() {
        assertEquals(4 * 1024 * 1024, DirectVideo.roomFor(2160))
        assertEquals(2 * 1024 * 1024, DirectVideo.roomFor(1080))
        assertEquals(2 * 1024 * 1024, DirectVideo.roomFor(0))
    }
}
