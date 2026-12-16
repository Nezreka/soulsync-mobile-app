package net.ssync.app.games

import org.webrtc.EglBase
import org.webrtc.EncodedImage
import org.webrtc.HardwareVideoDecoderFactory
import org.webrtc.PlatformSoftwareVideoDecoderFactory
import org.webrtc.SoftwareVideoDecoderFactory
import org.webrtc.VideoCodecInfo
import org.webrtc.VideoCodecStatus
import org.webrtc.VideoDecoder
import org.webrtc.VideoDecoderFactory
import org.webrtc.VideoDecoderFallback
import org.webrtc.VideoFrame
import org.webrtc.VideoSink

/**
 * Press to screen, measured as the web player does (input-latency.ts): the
 * game host echoes each frame's input seq with the frame's RTP timestamp
 * ({"type":"frame","slot","seq","rtp"}), and this times a change from sending
 * it to a frame that read it reaching the screen. Both ends on this device's
 * clock (ns), so no clock sync and no guess about the network.
 *
 * Android's VideoSink never says which RTP frame it's given, so frames are
 * known by the decoder: WebRTC hands a Java decoder each frame with
 * captureTimeNs = RTP timestamp / 90 (ms), and the decoded frame keeps it
 * ([TimedDecoderFactory]). The frames then reach the screen's sink in that
 * order ([TimedSink]). Frames are matched in ms of RTP time: [rtpMs].
 */
class InputLatencyMeter(private val size: Int = 60) {
    private val sent = LinkedHashMap<Long, Long>()
    private val shownByRtp = LinkedHashMap<Long, Long>()
    private val seqByRtp = LinkedHashMap<Long, Long>()
    private val samples = ArrayDeque<Double>()

    /** an input change went out with this seq at [atNs] */
    @Synchronized fun noteSent(seq: Long, atNs: Long) {
        sent[seq] = atNs
        trim(sent)
    }

    /** the host's echo: the frame at this RTP time (ms) read input up to [seq] */
    @Synchronized fun noteAck(seq: Long, rtpMs: Long) {
        val shown = shownByRtp[rtpMs]
        if (shown != null) resolve(seq, shown) else {
            seqByRtp[rtpMs] = seq
            trim(seqByRtp)
        }
    }

    /** the frame at this RTP time (ms) is on screen at [atNs] */
    @Synchronized fun notePresented(rtpMs: Long, atNs: Long) {
        shownByRtp[rtpMs] = atNs
        trim(shownByRtp)
        val seq = seqByRtp.remove(rtpMs) ?: return
        resolve(seq, atNs)
    }

    private fun resolve(seq: Long, shownNs: Long) {
        val it = sent.entries.iterator()
        while (it.hasNext()) {
            val (s, at) = it.next()
            if (s > seq) continue
            it.remove()
            val ms = (shownNs - at) / 1e6
            // a change older than a second was lost on the way (unreliable channel)
            if (ms in 0.0..1000.0) {
                samples.addLast(ms)
                if (samples.size > size) samples.removeFirst()
            }
        }
    }

    @get:Synchronized val count: Int get() = samples.size

    /** the p-th percentile of the recent samples (ms), null with none */
    @Synchronized fun percentile(p: Double): Int? {
        if (samples.isEmpty()) return null
        val sorted = samples.sorted()
        return Math.round(sorted[minOf(sorted.size - 1, (p * sorted.size).toInt())]).toInt()
    }

    private fun <V> trim(m: LinkedHashMap<Long, V>) {
        while (m.size > 300) m.remove(m.keys.first())
    }

    companion object {
        /** an RTP timestamp (90 kHz, unsigned 32 bit) as the decoder sees it: whole ms */
        fun rtpMs(rtp: Long): Long = (rtp and 0xFFFFFFFFL) / 90L
    }
}

/**
 * Decoded frames on their way to the screen, oldest first: the decoder adds
 * each one ([onDecoded]), the screen's sink takes them in order ([onShown]).
 * A frame the renderer never got (dropped) is let go after [STALE_NS].
 */
object GameFrameClock {
    private const val STALE_NS = 150_000_000L
    private val decoded = ArrayDeque<LongArray>()
    @Volatile var meter: InputLatencyMeter? = null

    @Synchronized fun onDecoded(rtpMs: Long, atNs: Long) {
        decoded.addLast(longArrayOf(rtpMs, atNs))
        while (decoded.size > 30) decoded.removeFirst()
    }

    /** a frame reached the screen's sink at [atNs]: the RTP time (ms) it carries, or null */
    @Synchronized fun onShown(atNs: Long): Long? {
        while (decoded.isNotEmpty() && atNs - decoded.first()[1] > STALE_NS) decoded.removeFirst()
        val next = decoded.removeFirstOrNull() ?: return null
        meter?.notePresented(next[0], atNs)
        return next[0]
    }

    @Synchronized fun clear() = decoded.clear()
}

/** the screen's sink, noting when each frame reaches it */
class TimedSink(val target: VideoSink) : VideoSink {
    override fun onFrame(frame: VideoFrame) {
        GameFrameClock.onShown(System.nanoTime())
        target.onFrame(frame)
    }
}

/**
 * DefaultVideoDecoderFactory's choice (the hardware decoder, software behind it)
 * with the hardware decoder wrapped to note each decoded frame's RTP time.
 * Everything else passes straight through.
 */
class TimedDecoderFactory(egl: EglBase.Context?) : VideoDecoderFactory {
    private val hardware = HardwareVideoDecoderFactory(egl)
    private val software = SoftwareVideoDecoderFactory()
    private val platformSoftware = PlatformSoftwareVideoDecoderFactory(egl)

    override fun createDecoder(info: VideoCodecInfo): VideoDecoder? {
        val sw = software.createDecoder(info) ?: platformSoftware.createDecoder(info)
        val hw = hardware.createDecoder(info)?.let { TimedDecoder(it) }
        return when {
            hw != null && sw != null -> VideoDecoderFallback(sw, hw)
            else -> hw ?: sw
        }
    }

    override fun getSupportedCodecs(): Array<VideoCodecInfo> {
        val all = LinkedHashSet<VideoCodecInfo>()
        all.addAll(software.supportedCodecs)
        all.addAll(hardware.supportedCodecs)
        all.addAll(platformSoftware.supportedCodecs)
        return all.toTypedArray()
    }
}

private class TimedDecoder(private val inner: VideoDecoder) : VideoDecoder {
    override fun initDecode(settings: VideoDecoder.Settings, callback: VideoDecoder.Callback): VideoCodecStatus =
        inner.initDecode(settings) { frame, decodeTimeMs, qp ->
            // the decoded frame's timestamp is the input's captureTimeNs: RTP / 90, in ms
            GameFrameClock.onDecoded(frame.timestampNs / 1_000_000L, System.nanoTime())
            callback.onDecodedFrame(frame, decodeTimeMs, qp)
        }

    override fun release(): VideoCodecStatus = inner.release()
    override fun decode(frame: EncodedImage, info: VideoDecoder.DecodeInfo): VideoCodecStatus = inner.decode(frame, info)
    override fun getImplementationName(): String = inner.implementationName
}

/**
 * The host's answer puts picture and sound in one stream, which ties them into
 * one WebRTC sync group. With the sender reports the host now sends, Android's
 * WebRTC would then hold every video frame back to match the sound, by a
 * playout delay its Java audio layer never measures: it reports a fixed 75 ms
 * (half its 150 ms "high latency" guess) whatever the device does. That's
 * ~80-100 ms on every frame, press to screen. A game wants the picture now and
 * the sound kept short instead (low-latency audio, a small jitter buffer): so
 * here the sound gets a stream of its own, and no sync group.
 */
object GameSdp {
    fun separateAudioSync(sdp: String): String {
        val eol = if (sdp.contains("\r\n")) "\r\n" else "\n"
        val out = StringBuilder()
        var inAudio = false
        for (line in sdp.split(eol)) {
            if (line.startsWith("m=")) inAudio = line.startsWith("m=audio")
            val fixed = if (inAudio && (line.startsWith("a=msid:") || (line.startsWith("a=ssrc:") && line.contains(" msid:")))) {
                Regex("msid:(\\S+)").replace(line) { "msid:${it.groupValues[1]}-audio" }
            } else line
            if (out.isNotEmpty()) out.append(eol)
            out.append(fixed)
        }
        return out.toString()
    }
}

/** a receiver's numbers between two getStats() samples (the web player's input-latency.ts twins) */
object StreamReport {
    private fun num(m: Map<String, Any>?, k: String): Double = (m?.get(k) as? Number)?.toDouble() ?: 0.0

    /**
     * the share of packets lost since the last sample (%), for the host's
     * bitrate. a packet NACK brought back isn't lost, but asking for it is the
     * same sign of a full link: the larger of the two counts
     */
    fun lossPct(prev: Map<String, Any>?, cur: Map<String, Any>): Double {
        if (prev == null) return 0.0
        val lost = maxOf(
            0.0,
            num(cur, "packetsLost") - num(prev, "packetsLost"),
            num(cur, "nackCount") - num(prev, "nackCount"),
        )
        val recv = maxOf(0.0, num(cur, "packetsReceived") - num(prev, "packetsReceived"))
        return if (lost + recv > 0) Math.round(lost * 1000.0 / (lost + recv)) / 10.0 else 0.0
    }

    /** how long a frame or a sound packet waited in the receiver's buffer lately (ms) */
    fun bufferMs(prev: Map<String, Any>?, cur: Map<String, Any>): Int? {
        if (prev == null) return null
        val n = num(cur, "jitterBufferEmittedCount") - num(prev, "jitterBufferEmittedCount")
        if (n <= 0) return null
        return Math.round((num(cur, "jitterBufferDelay") - num(prev, "jitterBufferDelay")) * 1000.0 / n).toInt()
    }
}
