package net.ssync.app.games

import org.junit.Assert.assertEquals
import org.junit.Test
import org.webrtc.EncodedImage
import org.webrtc.VideoCodecStatus
import org.webrtc.VideoDecoder

/**
 * webrtc's native decoding thread calls the decoder with null where its java
 * side allows it. a kotlin non-null parameter threw there and webrtc aborted
 * the app (Shield, Dec 16, starting a PS2 game). called through the java
 * interface the way webrtc does, nothing may throw.
 */
class TimedDecoderNullTest {
    private class Inner : VideoDecoder {
        var decodes = 0
        var gotCallback: VideoDecoder.Callback? = null
        override fun initDecode(settings: VideoDecoder.Settings?, callback: VideoDecoder.Callback?): VideoCodecStatus {
            gotCallback = callback
            return VideoCodecStatus.OK
        }
        override fun release(): VideoCodecStatus = VideoCodecStatus.OK
        override fun decode(frame: EncodedImage?, info: VideoDecoder.DecodeInfo?): VideoCodecStatus {
            decodes++
            return VideoCodecStatus.OK
        }
        override fun getImplementationName(): String = "inner"
    }

    @Test fun `a frame with no decode info is passed on, not thrown on`() {
        val inner = Inner()
        val d: VideoDecoder = TimedDecoder(inner)
        assertEquals(VideoCodecStatus.OK, d.decode(null, null))
        assertEquals(1, inner.decodes)
    }

    @Test fun `init with no settings and a null decoded frame doesn't throw`() {
        val inner = Inner()
        val d: VideoDecoder = TimedDecoder(inner)
        assertEquals(VideoCodecStatus.OK, d.initDecode(null, null))
        inner.gotCallback!!.onDecodedFrame(null, null, null)
    }
}
