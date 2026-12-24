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

    private val fiveOne = net.ssync.player.SurroundSound(channels = 6, streams = 4, coupled = 2, mapping = listOf(0, 1, 4, 5, 2, 3))

    @Test fun `surround is asked for first, in the bridge's own words`() {
        val out = StreamOffer.surround(
            sdp("m=video 9 UDP/TLS/RTP/SAVPF 96 97", "a=rtpmap:96 H264/90000", "a=rtpmap:97 rtx/90000", "m=audio 9 UDP/TLS/RTP/SAVPF 111 63", "a=mid:1", "a=rtpmap:111 opus/48000/2", "a=fmtp:111 stereo=1", "a=rtpmap:63 red/48000/2"),
            fiveOne,
        )
        assertEquals(
            sdp(
                "m=video 9 UDP/TLS/RTP/SAVPF 96 97", "a=rtpmap:96 H264/90000", "a=rtpmap:97 rtx/90000",
                // a number neither the picture nor the sound has: they share the connection
                "m=audio 9 UDP/TLS/RTP/SAVPF 98 111 63", "a=mid:1", "a=rtpmap:98 multiopus/48000/6",
                "a=fmtp:98 channel_mapping=0,1,4,5,2,3;coupled_streams=2;minptime=5;num_streams=4;useinbandfec=1",
                "a=rtpmap:111 opus/48000/2", "a=fmtp:111 stereo=1", "a=rtpmap:63 red/48000/2",
            ),
            out,
        )
    }

    @Test fun `with every usual number taken it finds another, and with no sound it leaves it be`() {
        val all = (96..127).map { "a=rtpmap:$it x/90000" }.toTypedArray()
        val out = StreamOffer.surround(sdp("m=video 9 X 96", *all, "m=audio 9 X 9", "a=rtpmap:9 G722/8000"), fiveOne)
        assertTrue("m=audio 9 X 35 9\r\na=rtpmap:35 multiopus/48000/6\r\n" in out)
        val picture = sdp("m=video 9 UDP/TLS/RTP/SAVPF 96", "a=rtpmap:96 H264/90000")
        assertEquals(picture, StreamOffer.surround(picture, fiveOne))
    }
}
