package net.ssync.app.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamTimingTest {
    @Test fun displayHintPreservesFractionalCadence() {
        assertEquals(59.94f, StreamReport.displayRate(59.94))
        assertEquals(50f, StreamReport.displayRate(50.0))
        assertNull(StreamReport.displayRate(null))
        assertNull(StreamReport.displayRate(Double.NaN))
        assertNull(StreamReport.displayRate(0.0))
    }

    @Test fun intervalMetricsIgnoreMissingAndResetCounters() {
        val a = mapOf("sum" to 10, "n" to 100)
        val b = mapOf("sum" to 12, "n" to 110)
        assertEquals(0.2, StreamReport.intervalRatio(a, b, "sum", "n")!!, 0.0001)
        assertNull(StreamReport.intervalRatio(a, b, "missing", "n"))
        assertNull(StreamReport.intervalRatio(b, a, "sum", "n"))
        assertNull(StreamReport.intervalRatio(a, a, "sum", "n"))
    }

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
        // NACK repaired every loss: nothing lost, whatever the NACK count
        assertEquals(
            0.0,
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

    private fun video(bytes: Long, decoded: Long, lost: Long, got: Long) = Triple<String, String, Map<String, Any>>(
        "inbound-rtp", "v",
        mapOf(
            "kind" to "video", "bytesReceived" to bytes, "framesPerSecond" to 60.0, "framesDecoded" to decoded, "totalDecodeTime" to decoded * 0.004,
            "packetsLost" to lost, "packetsReceived" to got, "frameWidth" to 1280L, "frameHeight" to 720L, "jitter" to 0.0021,
        ),
    )

    private fun pair(id: String, rtt: Double, nominated: Boolean = false) = Triple<String, String, Map<String, Any>>(
        "candidate-pair", id, mapOf("state" to "succeeded", "currentRoundTripTime" to rtt, "nominated" to nominated),
    )

    @Test fun `a second of the stream reads as what happened in it, on the path in use`() {
        val r = StreamStatsReader()
        val on = Triple<String, String, Map<String, Any>>("transport", "t", mapOf("selectedCandidatePairId" to "wifi"))
        val first = r.read(listOf(pair("mobile", 0.2, nominated = true), pair("wifi", 0.004), on, video(1_000_000, 60, 0, 1000)), 1_000_000.0)
        assertEquals(4, first.rttMs)
        assertEquals(0, first.bitrateKbps)
        assertNull(first.decodeMs)
        val next = r.read(listOf(pair("mobile", 0.2, nominated = true), pair("wifi", 0.004), on, video(2_250_000, 120, 10, 1990)), 2_000_000.0)
        assertEquals(10_000, next.bitrateKbps)
        assertEquals(1.0, next.lossPct, 0.001)
        assertEquals(4.0, next.decodeMs!!, 0.001)
        assertEquals(2.1, next.jitterMs, 0.001)
        assertEquals("1280×720", next.resolution)
        assertEquals(200, r.read(listOf(pair("mobile", 0.2, nominated = true), pair("wifi", 0.004)), 3_000_000.0).rttMs)
    }
}
