package net.ssync.app.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamTimingTest {
    private fun ms(v: Long) = v * 1_000_000L

    @Test fun `press to screen runs from sending a change to the frame that read it being shown`() {
        val m = InputLatencyMeter()
        m.noteSent(5, ms(1000))
        m.noteAck(5, 100)
        m.notePresented(100, ms(1042))
        assertEquals(42, m.percentile(0.5))
    }

    @Test fun `the frame can show before its echo arrives`() {
        val m = InputLatencyMeter()
        m.noteSent(7, ms(2000))
        m.notePresented(200, ms(2031))
        m.noteAck(7, 200)
        assertEquals(31, m.percentile(0.5))
    }

    @Test fun `a later seq answers every earlier change, a heartbeat is never timed, a lost change is dropped`() {
        val m = InputLatencyMeter()
        m.noteSent(1, ms(0))
        m.noteSent(2, ms(10))
        m.noteAck(3, 500)
        m.notePresented(500, ms(50))
        assertEquals(2, m.count)
        m.noteSent(10, ms(100))
        m.noteAck(9, 700) // read input before the change: nothing
        m.notePresented(700, ms(120))
        assertEquals(2, m.count)
        m.noteSent(11, ms(5000))
        m.noteAck(11, 800)
        m.notePresented(800, ms(5600)) // the 100 ms change is 5.5 s old: lost
        assertEquals(3, m.count)
        assertEquals(600, m.percentile(0.99))
    }

    @Test fun `rtp time in whole ms, as the decoder sees it, wrapping at 32 bits`() {
        assertEquals(1000L, InputLatencyMeter.rtpMs(90_000L))
        assertEquals(1000L, InputLatencyMeter.rtpMs(90_089L))
        assertEquals(0xFFFFFFFFL / 90, InputLatencyMeter.rtpMs(-1L))
    }

    @Test fun `decoded frames meet the screen in order, a dropped one let go`() {
        val m = InputLatencyMeter()
        GameFrameClock.clear()
        GameFrameClock.meter = m
        m.noteSent(1, ms(0))
        m.noteAck(1, 33)
        GameFrameClock.onDecoded(16, ms(10))
        GameFrameClock.onDecoded(33, ms(30))
        // the frame at 16 never reached the screen: 160 ms on, it's stale
        assertEquals(33L, GameFrameClock.onShown(ms(170)))
        assertEquals(170, m.percentile(0.5))
        assertNull(GameFrameClock.onShown(ms(180)))
        GameFrameClock.meter = null
    }

    @Test fun `the sound gets a stream of its own, the picture keeps its`() {
        val answer = listOf(
            "v=0", "m=video 9 UDP/TLS/RTP/SAVPF 96", "a=ssrc:4201 msid:soulsync-game video", "a=msid:soulsync-game video",
            "m=audio 9 UDP/TLS/RTP/SAVPF 111", "a=ssrc:4202 cname:soulsync", "a=ssrc:4202 msid:soulsync-game audio",
            "a=msid:soulsync-game audio", "m=application 9 UDP/DTLS/SCTP webrtc-datachannel", "",
        ).joinToString("\r\n")
        val out = GameSdp.separateAudioSync(answer)
        assertTrue(out.contains("a=msid:soulsync-game video"))
        assertTrue(out.contains("a=ssrc:4201 msid:soulsync-game video"))
        assertTrue(out.contains("a=msid:soulsync-game-audio audio"))
        assertTrue(out.contains("a=ssrc:4202 msid:soulsync-game-audio audio"))
        assertTrue(out.contains("a=ssrc:4202 cname:soulsync"))
        assertFalse(out.contains("\r\r"))
        assertTrue(out.endsWith("\r\n"))
    }

    @Test fun `the receiver report is this interval, not since the start`() {
        assertEquals(0.0, StreamReport.lossPct(null, mapOf("packetsLost" to 5, "packetsReceived" to 95)), 0.0)
        assertEquals(
            10.0,
            StreamReport.lossPct(
                mapOf("packetsLost" to 5L, "packetsReceived" to 95L),
                mapOf("packetsLost" to 15L, "packetsReceived" to 185L),
            ),
            0.0,
        )
        // NACK repaired every loss: the asks still count
        assertEquals(
            4.8,
            StreamReport.lossPct(
                mapOf("packetsLost" to 0L, "packetsReceived" to 100L, "nackCount" to 2L),
                mapOf("packetsLost" to 0L, "packetsReceived" to 200L, "nackCount" to 7L),
            ),
            0.0,
        )
        assertNull(StreamReport.bufferMs(null, mapOf("jitterBufferDelay" to 1.0)))
        assertEquals(
            40,
            StreamReport.bufferMs(
                mapOf("jitterBufferDelay" to 1.0, "jitterBufferEmittedCount" to 10L),
                mapOf("jitterBufferDelay" to 3.4, "jitterBufferEmittedCount" to 70L),
            ),
        )
    }
}
