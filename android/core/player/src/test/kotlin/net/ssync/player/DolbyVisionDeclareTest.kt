package net.ssync.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyVisionDeclareTest {
    @Test fun dolby_vision_is_said_only_with_the_screen_and_a_decoder() {
        val dv = DeviceCaps.DOLBY_VISION_HDR_TYPE
        assertTrue(DeviceCaps.dolbyVision(listOf(2, dv), setOf("video/hevc", "video/dolby-vision")))
        // the screen shows it but nothing decodes it
        assertFalse(DeviceCaps.dolbyVision(listOf(dv), setOf("video/hevc")))
        // a decoder, on an hdr10-only screen
        assertFalse(DeviceCaps.dolbyVision(listOf(2), setOf("video/dolby-vision")))
        assertFalse(DeviceCaps.dolbyVision(emptyList(), emptySet()))
    }
}
