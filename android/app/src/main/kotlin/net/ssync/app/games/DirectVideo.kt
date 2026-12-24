package net.ssync.app.games

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import org.webrtc.EncodedImage
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoCodecStatus
import org.webrtc.VideoDecoder
import org.webrtc.VideoFrame
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit

/**
 * A stream decoded straight onto its own surface: the video chip draws into
 * what the display shows, with no GL copy between.
 *
 * WebRTC's way copies each picture through a texture. A Shield's decoder hands
 * a picture over before it has finished drawing it (a 54 KB 1080p frame "done"
 * in 2 ms), so the copy caught busy ones half drawn: the new picture down to a
 * line, an old one under it. The display's own path waits for the chip.
 */
object DirectVideo {
    /** where the next decoder draws; null: WebRTC's own way */
    @Volatile var surface: Surface? = null

    /** how many pictures a second it will be asked for: more than 60 has to be said up front */
    @Volatile var rate: Int = 60

    /**
     * the chip maker's own words for "hand over each picture at once", from before
     * Android had one for it (30), and for chips that never learned that one
     */
    internal fun makersLowLatency(decoder: String): List<String> {
        val name = decoder.lowercase()
        fun by(vararg makers: String) = makers.any { name.startsWith("omx.$it") || name.startsWith("c2.$it") }
        return when {
            by("qcom", "qti") -> listOf("vendor.qti-ext-dec-picture-order.enable", "vendor.qti-ext-dec-low-latency.enable")
            by("exynos") -> listOf("vendor.rtc-ext-dec-low-latency.enable")
            by("amlogic") -> listOf("vendor.low-latency.enable")
            by("mtk") -> listOf("vdec-lowlatency")
            else -> emptyList()
        }
    }

    /** the last picture's size ("1920×1080"), for the overlay: WebRTC only sees stand-ins */
    @Volatile var size: String? = null

    /** the chip says it's drawing HDR */
    @Volatile var hdr: Boolean = false

    /** the picture's size, once the decoder knows it */
    @Volatile var onSize: ((Int, Int) -> Unit)? = null

    /** the chip wouldn't take it: nothing will be drawn here, use WebRTC's own way */
    @Volatile var onFail: (() -> Unit)? = null

    /** what the chip calls a stream's format; null: not one it's asked to draw itself */
    internal fun mimeOf(codec: String): String? = when (codec.uppercase()) {
        "H264" -> MediaFormat.MIMETYPE_VIDEO_AVC
        "H265", "HEVC" -> MediaFormat.MIMETYPE_VIDEO_HEVC
        else -> null
    }

    /** does a picture of this size need the decoder started again? a game changes its
     *  picture mid-stream (a PS1's menu and its race), and only a key frame says so */
    internal fun resized(key: Boolean, width: Int, height: Int, now: Pair<Int, Int>): Boolean =
        key && width > 16 && height > 16 && now.first > 16 && (width != now.first || height != now.second)

    /** room for one picture on its way in: a 4K one fresh from the start is a few hundred KB */
    internal fun roomFor(height: Int): Int = (if (height > 1440) 4 else 2) * 1024 * 1024
}

/** the pictures the chip has, in the order they went in */
internal class InTheChip {
    class Sent(val us: Long, val captureNs: Long, val atNs: Long)

    private val all = ArrayDeque<Sent>()

    @Synchronized fun went(us: Long, captureNs: Long, atNs: Long) {
        all.addLast(Sent(us, captureNs, atNs))
        if (all.size > 120) all.removeFirst()
    }

    /**
     * this one came out: when it went in, and how many are still behind it. any
     * from before it won't come any more: counted on, three the chip never gave
     * back were a pile that no picture was shown for. null: it isn't one of ours
     */
    @Synchronized fun came(us: Long): Pair<Sent, Int>? {
        if (all.none { it.us == us }) return null
        while (true) {
            val s = all.removeFirst()
            if (s.us == us) return s to all.size
        }
    }

    @Synchronized fun clear() = all.clear()
}

/** [hdr]: ten bits a colour, in the wide range a PC's or a PS5's HDR is sent in */
internal class DirectDecoder(private val surface: Surface, private val mime: String, private val hdr: Boolean = false) : VideoDecoder {
    private var codec: MediaCodec? = null
    private var thread: HandlerThread? = null
    private var callback: VideoDecoder.Callback? = null
    private val free = LinkedBlockingDeque<Int>()
    private val inside = InTheChip()
    @Volatile private var broken = false
    /** a picture came out since it was started */
    @Volatile private var seen = false
    private var fits = 0 to 0

    /** WebRTC counts frames it's given; the picture itself is already on its way to the screen */
    private val stub = JavaI420Buffer.allocate(16, 16)

    override fun initDecode(settings: VideoDecoder.Settings?, callback: VideoDecoder.Callback?): VideoCodecStatus {
        this.callback = callback
        return begin(settings?.width ?: 0, settings?.height ?: 0)
    }

    private fun begin(width: Int, height: Int): VideoCodecStatus {
        // with everything asked for first; a chip that won't have it is asked plainly
        for (plain in listOf(false, true)) {
            try {
                open(width, height, plain)
                return VideoCodecStatus.OK
            } catch (e: Exception) {
                android.util.Log.w(TAG, "couldn't start" + if (plain) "" else ", once more without the extras", e)
                shut()
            }
        }
        DirectVideo.onFail?.invoke()
        return VideoCodecStatus.FALLBACK_SOFTWARE
    }

    private fun open(width: Int, height: Int, plain: Boolean) {
        broken = false
        seen = false
        fits = width to height
        val c = MediaCodec.createDecoderByType(mime)
        codec = c // shut() lets it go, whatever happens below
        val t = HandlerThread("game-video", android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
        thread = t
        c.setCallback(events, Handler(t.looper))
        val f = MediaFormat.createVideoFormat(mime, width.takeIf { it > 16 } ?: 1920, height.takeIf { it > 16 } ?: 1080)
        f.setInteger(MediaFormat.KEY_PRIORITY, 0)
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, DirectVideo.roomFor(height))
        if (hdr) {
            // for a chip that doesn't read it off the stream itself
            f.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
            f.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_ST2084)
            f.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        }
        if (!plain) {
            if (DirectVideo.rate > 60) f.setInteger(MediaFormat.KEY_OPERATING_RATE, DirectVideo.rate)
            if (Build.VERSION.SDK_INT >= 30 && runCatching {
                    c.codecInfo.getCapabilitiesForType(mime).isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)
                }.getOrDefault(false)
            ) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            else if (Build.VERSION.SDK_INT >= 26) DirectVideo.makersLowLatency(c.name).forEach { f.setInteger(it, 1) }
        }
        c.configure(f, surface, null, 0)
        c.setVideoScalingMode(MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT)
        c.start()
    }

    override fun decode(frame: EncodedImage?, info: VideoDecoder.DecodeInfo?): VideoCodecStatus {
        if (codec == null || broken) {
            DirectVideo.onFail?.invoke()
            return VideoCodecStatus.FALLBACK_SOFTWARE
        }
        val data = frame?.buffer ?: return VideoCodecStatus.ERR_PARAMETER
        val key = frame.frameType == EncodedImage.FrameType.VideoFrameKey
        if (DirectVideo.resized(key, frame.encodedWidth, frame.encodedHeight, fits)) {
            shut()
            val again = begin(frame.encodedWidth, frame.encodedHeight)
            if (again != VideoCodecStatus.OK) return again
        } else if (key && fits.first <= 16) {
            fits = frame.encodedWidth to frame.encodedHeight
        }
        val c = codec ?: return VideoCodecStatus.ERROR
        // a decoder this far behind has lost the picture: ask for a fresh one. one
        // that only just started gets longer: a 4K one takes a quarter of a second,
        // and WebRTC answers a no by starting it all over (3 s of a frozen picture)
        val index = free.poll(if (seen) LOST_MS else STARTING_MS, TimeUnit.MILLISECONDS) ?: return VideoCodecStatus.ERROR
        return try {
            val into = c.getInputBuffer(index) ?: return VideoCodecStatus.ERROR
            val size = data.remaining()
            into.clear()
            if (size > into.capacity()) {
                android.util.Log.w(TAG, "a picture of $size bytes, and room for ${into.capacity()}")
                free.offerFirst(index)
                return VideoCodecStatus.ERROR
            }
            into.put(data.duplicate())
            val us = frame.captureTimeNs / 1000
            inside.went(us, frame.captureTimeNs, System.nanoTime())
            c.queueInputBuffer(index, 0, size, us, 0)
            VideoCodecStatus.OK
        } catch (e: Exception) {
            android.util.Log.w(TAG, "decode", e)
            broken = true
            VideoCodecStatus.ERROR
        }
    }

    private val events = object : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
            free.offer(index)
        }

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            val now = System.nanoTime()
            // shown the moment it's done, unless pictures are piling up behind it
            // (the TV changing its refresh rate holds them back a moment): the chip
            // has few spare buffers, so a pile only drains by letting stale ones go
            // unshown. waited out one a refresh, eleven stood in line for good
            val out = inside.came(info.presentationTimeUs)
            val stale = out != null && out.second >= BEHIND
            runCatching { if (stale) codec.releaseOutputBuffer(index, false) else codec.releaseOutputBuffer(index, now) }
            val s = out?.first ?: return
            seen = true
            val f = VideoFrame(stub.also { it.retain() }, 0, s.captureNs)
            runCatching { callback?.onDecodedFrame(f, ((now - s.atNs) / 1_000_000).toInt(), null) }
            f.release()
        }

        override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
            android.util.Log.w(TAG, "codec", e)
            broken = true
        }

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
            fun n(k: String) = if (format.containsKey(k)) format.getInteger(k) else null
            val right = n("crop-right")
            val w = if (right != null) right - (n("crop-left") ?: 0) + 1 else format.getInteger(MediaFormat.KEY_WIDTH)
            val bottom = n("crop-bottom")
            val h = if (bottom != null) bottom - (n("crop-top") ?: 0) + 1 else format.getInteger(MediaFormat.KEY_HEIGHT)
            DirectVideo.hdr = n(MediaFormat.KEY_COLOR_TRANSFER) == MediaFormat.COLOR_TRANSFER_ST2084
            if (w > 0 && h > 0) {
                DirectVideo.size = "${w}×$h"
                DirectVideo.onSize?.invoke(w, h)
            }
        }
    }

    private fun shut() {
        val c = codec
        codec = null
        runCatching { c?.stop() }
        runCatching { c?.release() }
        thread?.quitSafely()
        thread = null
        free.clear()
        inside.clear()
    }

    override fun release(): VideoCodecStatus {
        shut()
        return VideoCodecStatus.OK
    }

    override fun getImplementationName() = "Direct (${runCatching { codec?.name }.getOrNull() ?: "MediaCodec"})"

    private companion object {
        const val TAG = "DirectVideo"
        /** pictures in the chip behind the one that's done: one is being drawn, two is a pile */
        const val BEHIND = 2
        /** no room for a picture in this long: the decoder lost its way, or it's still starting */
        const val LOST_MS = 100L
        const val STARTING_MS = 700L
    }
}
