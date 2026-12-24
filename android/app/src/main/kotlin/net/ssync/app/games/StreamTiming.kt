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
 * Press to renderer, measured as the web player does (input-latency.ts): the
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
 *
 * It stops where the frame reaches the renderer's sink, not the glass: the
 * GL draw, the compositor and the TV's own processing come after (the web
 * player's rVFC counts up to the expected display time). So it's labelled
 * "to renderer" in the menu.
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
class TimedSink(val target: VideoSink, private val shown: () -> Unit = {}) : VideoSink {
    override fun onFrame(frame: VideoFrame) {
        GameFrameClock.onShown(System.nanoTime())
        shown()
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
        val straight = DirectVideo.surface
        if (straight != null && straight.isValid) {
            val mime = DirectVideo.mimeOf(info.name)
            if (mime != null) return TimedDecoder(DirectDecoder(straight, mime, hdr = StreamCodecs.tenBit(info.name, info.params)))
            // nothing would reach the screen: it's drawn WebRTC's way instead
            DirectVideo.onFail?.invoke()
        }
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
        // what WebRTC says of HEVC by itself leaves the ten bits HDR needs out
        val chip = StreamScreen.hevc(60)
        return (all.filter { !StreamCodecs.isHevc(it.name) } + StreamCodecs.hevc(chip != null, chip?.tenBit == true)
            .map { VideoCodecInfo("H265", it, emptyList()) }).toTypedArray()
    }
}

/** HEVC as an offer says it */
internal object StreamCodecs {
    fun isHevc(name: String): Boolean = name.equals("H265", true) || name.equals("HEVC", true)

    /** ten bits a colour: HDR comes in that, and nothing else does */
    fun tenBit(name: String, params: Map<String, String>?): Boolean = isHevc(name) && params?.get("profile-id") == MAIN10

    /** plain first, ten bits after it: a bridge takes the one its stream is in. level 5.1: 4K at 60 */
    fun hevc(chip: Boolean, tenBit: Boolean): List<Map<String, String>> =
        listOfNotNull(MAIN.takeIf { chip }, MAIN10.takeIf { chip && tenBit })
            .map { mapOf("profile-id" to it, "tier-flag" to "0", "level-id" to "153", "tx-mode" to "SRST") }

    private const val MAIN = "1"
    private const val MAIN10 = "2"
}

// webrtc calls these from its native decoding thread and passes null where
// its java side allows it (the DecodeInfo of a frame, for one). a kotlin
// non-null parameter throws there, and webrtc aborts the whole app on any
// exception from a decoder (Shield, Dec 16: a PS2 game's first 1440x1080
// frame). so every parameter takes null, and the timing note, which is only
// for the stats, can never take the stream down.
internal class TimedDecoder(private val inner: VideoDecoder) : VideoDecoder {
    override fun initDecode(settings: VideoDecoder.Settings?, callback: VideoDecoder.Callback?): VideoCodecStatus =
        inner.initDecode(settings) { frame: VideoFrame?, decodeTimeMs: Int?, qp: Int? ->
            // the decoded frame's timestamp is the input's captureTimeNs: RTP / 90, in ms
            if (frame != null) {
                try {
                    GameFrameClock.onDecoded(frame.timestampNs / 1_000_000L, System.nanoTime())
                } catch (_: Throwable) {
                }
            }
            callback?.onDecodedFrame(frame, decodeTimeMs, qp)
        }

    override fun release(): VideoCodecStatus = inner.release()
    override fun decode(frame: EncodedImage?, info: VideoDecoder.DecodeInfo?): VideoCodecStatus = inner.decode(frame, info)
    override fun getImplementationName(): String = inner.implementationName
}

/** a connection's getStats() reports, once a second, as what happened since the last one */
internal class StreamStatsReader {
    private var video: Map<String, Any>? = null
    private var audio: Map<String, Any>? = null
    private var bytes = 0L
    private var at = 0.0

    fun read(report: org.webrtc.RTCStatsReport): StreamStats = read(report.statsMap.values.map { Triple(it.type, it.id, it.members) }, report.timestampUs)

    fun read(stats: List<Triple<String, String, Map<String, Any>>>, timestampUs: Double): StreamStats {
        var out = StreamStats()
        // the pair in use: a phone on wifi and mobile data has others that work too
        val using = stats.firstOrNull { it.first == "transport" }?.third?.get("selectedCandidatePairId")
        val pairs = stats.filter { it.first == "candidate-pair" && it.third["state"] == "succeeded" }
        val pair = pairs.firstOrNull { it.second == using } ?: pairs.firstOrNull { it.third["nominated"] == true } ?: pairs.firstOrNull()
        (pair?.third?.get("currentRoundTripTime") as? Number)?.let { out = out.copy(rttMs = (it.toDouble() * 1000).toInt()) }
        val formats = stats.filter { it.first == "codec" }.associate { it.second to (it.third["mimeType"] as? String).orEmpty().substringAfter('/') }
        for ((type, _, m) in stats) {
            if (type != "inbound-rtp") continue
            if (m["kind"] == "audio") {
                out = out.copy(
                    audioBufferMs = StreamReport.bufferMs(audio, m),
                    concealedPct = StreamReport.intervalRatio(audio, m, "concealedSamples", "totalSamplesReceived")?.times(100),
                )
                audio = m
            } else if (m["kind"] == "video") {
                val w = (m["frameWidth"] as? Number)?.toInt()
                val h = (m["frameHeight"] as? Number)?.toInt()
                val got = (m["bytesReceived"] as? Number)?.toLong() ?: 0
                val ms = timestampUs / 1000.0
                out = out.copy(
                    fps = (m["framesPerSecond"] as? Number)?.toInt() ?: 0,
                    bitrateKbps = if (at > 0 && ms > at) ((got - bytes).coerceAtLeast(0) * 8 / (ms - at)).toInt() else 0,
                    jitterMs = Math.round(((m["jitter"] as? Number)?.toDouble() ?: 0.0) * 10_000) / 10.0,
                    lossPct = StreamReport.lossPct(video, m),
                    videoBufferMs = StreamReport.bufferMs(video, m),
                    decodeMs = StreamReport.intervalRatio(video, m, "totalDecodeTime", "framesDecoded")?.times(1000),
                    resolution = if (w != null && h != null) DirectVideo.size ?: "${w}×$h" else null,
                    codec = formats[m["codecId"]]?.let { if (StreamCodecs.isHevc(it)) "HEVC" else it }?.ifBlank { null },
                    hdr = DirectVideo.hdr,
                    dropped = (m["framesDropped"] as? Number)?.toInt(),
                )
                bytes = got
                at = ms
                video = m
            }
        }
        return out
    }
}

/** a receiver's numbers between two getStats() samples (the web player's input-latency.ts twins) */
object StreamReport {
    // Follow the stable core clock, never a transient network FPS dip.
    fun displayRate(target: Double?): Float? =
        target?.takeIf { it in 20.0..120.0 }?.toFloat()

    private fun num(m: Map<String, Any>?, k: String): Double = (m?.get(k) as? Number)?.toDouble() ?: 0.0

    /**
     * the share of packets lost since the last sample (%), for the host's
     * bitrate: what NACK couldn't bring back. nackCount isn't loss (it counts
     * NACK messages, and a repaired packet cost the picture nothing)
     */
    fun lossPct(prev: Map<String, Any>?, cur: Map<String, Any>): Double {
        if (prev == null) return 0.0
        val lost = maxOf(0.0, num(cur, "packetsLost") - num(prev, "packetsLost"))
        val recv = maxOf(0.0, num(cur, "packetsReceived") - num(prev, "packetsReceived"))
        return if (lost + recv > 0) Math.round(lost * 1000.0 / (lost + recv)) / 10.0 else 0.0
    }

    /** Ratios from the same reporting interval. Missing or reset counters aren't zero latency. */
    fun intervalRatio(prev: Map<String, Any>?, cur: Map<String, Any>, value: String, count: String): Double? {
        if (prev == null) return null
        fun delta(key: String): Double? {
            val end = (cur[key] as? Number)?.toDouble() ?: return null
            val start = (prev[key] as? Number)?.toDouble() ?: return null
            return (end - start).takeIf { it.isFinite() && it >= 0 }
        }
        val n = delta(count)?.takeIf { it > 0 } ?: return null
        return delta(value)?.div(n)
    }

    /** how long a frame or a sound packet waited in the receiver's buffer lately (ms) */
    fun bufferMs(prev: Map<String, Any>?, cur: Map<String, Any>): Int? {
        if (prev == null) return null
        val n = num(cur, "jitterBufferEmittedCount") - num(prev, "jitterBufferEmittedCount")
        if (n <= 0) return null
        return Math.round((num(cur, "jitterBufferDelay") - num(prev, "jitterBufferDelay")) * 1000.0 / n).toInt()
    }
}
