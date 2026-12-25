package androidx.media3.exoplayer.audio

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import com.google.common.collect.ImmutableList
import net.ssync.player.VolumeBoost
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * The stock sound output (DefaultAudioSink 1.5.1) as far as a test needs it: an
 * android phone isn't there. The order of things is copied from it: what is set
 * up waits for the next buffer, its processors are drained and flushed at every
 * change, the real one that trims an mp3's ends is in there, and the clock goes
 * by the times it's given. [heard] is what comes out of the speaker.
 */
class OutputForTests(private val holdsFrames: Int = 22_050) {
    class Segment(val rate: Int, val sound: ArrayList<Short> = ArrayList())

    /** one for each time the output had to be opened anew: a gap */
    val heard = ArrayList<Segment>()
    var discontinuities = 0

    /** what is played, in frames of the present segment */
    var played = 0L

    private val trim = TrimmingAudioProcessor()
    private val boost = VolumeBoost { 1f }

    private class Setup(val format: Format, val pipeline: AudioProcessingPipeline)

    private var now: Setup? = null
    private var next: Setup? = null
    private var open = false
    private var input: ByteBuffer? = null
    private var output: ByteBuffer? = null
    private var submitted = 0L
    private var needsInit = false
    private var needsSync = false
    private var startUs = 0L
    private class Mark(val mediaUs: Long, val frame: Long)
    private val marks = ArrayList<Mark>()

    private fun rate() = now!!.format.sampleRate.toLong()
    private val written: Long get() = heard.lastOrNull()?.sound?.size?.div(2)?.toLong() ?: 0L

    fun configure(f: Format) {
        require(f.pcmEncoding == C.ENCODING_PCM_16BIT && f.channelCount == 2) { "the tests' output takes two channels" }
        trim.setTrimFrameCount(f.encoderDelay.coerceAtLeast(0), f.encoderPadding.coerceAtLeast(0))
        val pipeline = AudioProcessingPipeline(ImmutableList.of<AudioProcessor>(trim, boost))
        pipeline.configure(AudioProcessor.AudioFormat(f.sampleRate, f.channelCount, f.pcmEncoding))
        if (open) next = Setup(f, pipeline) else now = Setup(f, pipeline)
    }

    fun handleDiscontinuity() { needsSync = true }

    fun handleBuffer(buffer: ByteBuffer, timeUs: Long): Boolean {
        check(input == null || input === buffer) { "another buffer before the last was taken" }
        next?.let { n ->
            if (!drain()) return false
            if (n.format.sampleRate != now!!.format.sampleRate) {
                if (played < written) return false
                flush()
            } else {
                now = n
                next = null
            }
            mark(timeUs)
        }
        if (!open) {
            open = true
            heard += Segment(now!!.format.sampleRate)
            now!!.pipeline.flush()
            needsInit = true
        }
        if (needsInit) {
            startUs = maxOf(0, timeUs)
            needsSync = false
            needsInit = false
            mark(timeUs)
        }
        if (input == null) {
            if (!buffer.hasRemaining()) return true
            val expected = startUs + (submitted - trim.trimmedFrameCount) * 1_000_000 / rate()
            if (!needsSync && abs(expected - timeUs) > 200_000) {
                discontinuities++
                needsSync = true
            }
            if (needsSync) {
                if (!drain()) return false
                startUs += timeUs - expected
                needsSync = false
                mark(timeUs)
            }
            submitted += buffer.remaining() / 4
            input = buffer
        }
        process()
        if (!input!!.hasRemaining()) {
            input = null
            return true
        }
        return false
    }

    private fun mark(timeUs: Long) {
        marks += Mark(maxOf(0, timeUs), written)
        now!!.pipeline.flush()
    }

    private fun write(): Boolean {
        val o = output ?: return true
        val to = heard.last().sound
        o.order(ByteOrder.nativeOrder())
        while (o.remaining() >= 2 && written - played < holdsFrames) {
            to += o.short
            to += o.short
        }
        if (o.hasRemaining()) return false
        output = null
        return true
    }

    private fun process() {
        if (!write()) return
        val p = now!!.pipeline
        while (!p.isEnded) {
            while (true) {
                val o = p.output
                if (!o.hasRemaining()) break
                output = o
                if (!write()) return
            }
            val i = input
            if (i == null || !i.hasRemaining()) return
            p.queueInput(i)
        }
    }

    private fun drain(): Boolean {
        now!!.pipeline.queueEndOfStream()
        process()
        return now!!.pipeline.isEnded && output == null
    }

    fun end(): Boolean = !open || drain()

    fun flush() {
        if (open) {
            next?.let { now = it }
            next = null
            submitted = 0
            input = null
            output = null
            marks.clear()
            startUs = 0
            trim.resetTrimmedFrameCount()
            now!!.pipeline.flush()
            open = false
            played = 0
        }
    }

    fun positionUs(): Long {
        if (!open || marks.isEmpty()) return Long.MIN_VALUE
        val at = marks.last { it.frame <= played }
        return at.mediaUs + (played - at.frame) * 1_000_000 / rate()
    }

    /** as the player's renderer sees it */
    val sink: AudioSink = Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, method, args ->
        when (method.name) {
            "configure" -> { configure(args[0] as Format); null }
            "handleBuffer" -> handleBuffer(args[0] as ByteBuffer, args[1] as Long)
            "handleDiscontinuity" -> { handleDiscontinuity(); null }
            "getCurrentPositionUs" -> positionUs()
            "playToEndOfStream" -> { end(); null }
            "isEnded" -> !open || (written == played && end())
            "hasPendingData" -> open && written > played
            "flush", "reset", "release" -> { flush(); null }
            "setOutputStreamOffsetUs" -> null
            else -> error("the tests' output doesn't know ${method.name}")
        }
    } as AudioSink
}
