package net.ssync.app.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamOfferTest {
    private fun sdp(vararg lines: String) = lines.joinToString("\r\n", postfix = "\r\n")

    @Test fun `the sound is asked for in stereo`() {
        val out = StreamOffer.stereo(sdp("m=audio 9 UDP/TLS/RTP/SAVPF 111 63", "a=rtpmap:111 opus/48000/2", "a=fmtp:111 minptime=10;useinbandfec=1", "a=rtpmap:63 red/48000/2", "a=fmtp:63 111/111"))
        assertTrue("a=fmtp:111 minptime=10;useinbandfec=1;stereo=1\r\n" in out)
        assertTrue("a=fmtp:63 111/111\r\n" in out)
        assertEquals(out, StreamOffer.stereo(out))
    }

    @Test fun `and with nothing else said about it`() {
        assertEquals(
            sdp("a=rtpmap:96 opus/48000/2", "a=fmtp:96 stereo=1", "a=rtpmap:97 PCMU/8000"),
            StreamOffer.stereo(sdp("a=rtpmap:96 opus/48000/2", "a=rtpmap:97 PCMU/8000")),
        )
    }

    @Test fun `what the sender said about stereo isn't ours, and an answer with a choice keeps it`() {
        val other = sdp("a=rtpmap:111 opus/48000/2", "a=fmtp:111 sprop-stereo=1")
        assertTrue("sprop-stereo=1;stereo=1" in StreamOffer.stereo(other))
        val mono = sdp("a=rtpmap:111 opus/48000/2", "a=fmtp:111 stereo=0")
        assertEquals(mono, StreamOffer.stereo(mono))
        val picture = sdp("m=video 9 UDP/TLS/RTP/SAVPF 96", "a=rtpmap:96 H264/90000")
        assertEquals(picture, StreamOffer.stereo(picture))
    }
}
