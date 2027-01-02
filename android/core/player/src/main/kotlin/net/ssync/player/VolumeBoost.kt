package net.ssync.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Louder than the original, without the crackle: turned up by [gain], and where
 * that would go past full scale it eases off in time. It hears 5 ms ahead, so
 * the gain is already down when the peak comes, and comes back up over a tenth
 * of a second. All channels together, or the picture of the sound would wander.
 *
 * Quieter than the original isn't done here: the audio track does that itself,
 * at once and for nothing ([VolumeSink]). At 100 every sample stays as it is,
 * unless [film] does something to it: then this keeps that from going over.
 */
@OptIn(UnstableApi::class)
class VolumeBoost(private val film: FilmShaper? = null, private val gain: () -> Float) : BaseAudioProcessor() {
    private var channels = 0
    private var ahead = 0
    private var back = 0f

    /** the last [ahead] frames, waiting for their gain, and how many there are */
    private var frames = FloatArray(0)
    private var inside = 0
    private var at = 0

    /** the frame just read */
    private var taken = FloatArray(2)
    private var shaping = false

    /** the smallest gain of the last [ahead] frames: candidates in rising order, the oldest first */
    private var low = FloatArray(0)
    private var lowAt = LongArray(0)
    private var lowFrom = 0
    private var lowCount = 0
    private var count = 0L

    /** the last [ahead] of those, for their mean: a slope instead of a step */
    private var slope = FloatArray(0)
    private var sum = 0.0
    /** how many of them are exactly 1: when all are, nothing is touched */
    private var ones = 0
    private var eased = 1f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush() {
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val rate = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        ahead = rate * AHEAD_MS / 1000
        back = (1.0 / (rate * BACK_S)).toFloat()
        if (frames.size != ahead * channels) frames = FloatArray(ahead * channels)
        if (taken.size != channels) taken = FloatArray(channels)
        film?.start(rate, channels)
        if (low.size != ahead) {
            low = FloatArray(ahead)
            lowAt = LongArray(ahead)
            slope = FloatArray(ahead)
        }
        inside = 0
        at = 0
        lowFrom = 0
        lowCount = 0
        count = 0L
        eased = gain().coerceAtLeast(1f)
        slope.fill(eased)
        sum = eased.toDouble() * ahead
        ones = if (eased == 1f) ahead else 0
    }

    override fun onReset() {
        frames = FloatArray(0)
        low = FloatArray(0)
        lowAt = LongArray(0)
        slope = FloatArray(0)
        inside = 0
        ahead = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = channels * 2
        val n = inputBuffer.remaining() / size
        if (n == 0) return
        val out = replaceOutputBuffer(n * size)
        val want = gain().coerceAtLeast(1f)
        shaping = film?.ready() == true
        inputBuffer.order(ByteOrder.nativeOrder())
        repeat(n) { push(inputBuffer, out, want) }
        out.flip()
    }

    /** [from] is null at the end: the frames still inside come out */
    private fun push(from: ByteBuffer?, out: ByteBuffer, want: Float) {
        val slot = at * channels
        val g = slide(from, want)
        if (inside == ahead || from == null) {
            for (c in 0 until channels) out.putShort(scaled(frames[slot + c], g))
        } else {
            inside++
        }
        if (from != null) for (c in 0 until channels) frames[slot + c] = taken[c]
        at = if (at + 1 == ahead) 0 else at + 1
    }

    private fun scaled(sample: Float, g: Float): Short = Math.round(sample * g).coerceIn(-32768, 32767).toShort()

    /** the new frame's own gain goes in, the gain for the one that comes out is the answer */
    private fun slide(from: ByteBuffer?, want: Float): Float {
        // the frame that comes out now was measured [ahead] frames ago: its gain has to be in the mean before it goes
        val g = if (ones == ahead) 1f else (sum / ahead).toFloat()
        var need = want
        if (from != null) {
            var peak = 0f
            for (c in 0 until channels) {
                val s = from.short.toFloat()
                taken[c] = s
                val a = abs(s)
                if (a > peak) peak = a
            }
            if (shaping) peak = film!!.next(taken)
            // as it came it's never over by itself: 32768 is the same as 32767 here
            if (peak * want > FULL_SCALE) need = if (shaping) FULL_SCALE / peak else (FULL_SCALE / peak).coerceAtLeast(1f)
        }
        // the smallest of the window
        while (lowCount > 0 && low[(lowFrom + lowCount - 1) % ahead] >= need) lowCount--
        low[(lowFrom + lowCount) % ahead] = need
        lowAt[(lowFrom + lowCount) % ahead] = count
        lowCount++
        while (lowAt[lowFrom] <= count - ahead) {
            lowFrom = (lowFrom + 1) % ahead
            lowCount--
        }
        val least = low[lowFrom]
        // down at once (the mean makes a slope of it), up slowly
        eased = if (least <= eased) least else (eased + (want - 1f).coerceAtLeast(if (film == null) MIN_RISE else FILM_RISE) * back).coerceAtMost(least)
        val i = (count % ahead).toInt()
        sum += (eased - slope[i]).toDouble()
        if (slope[i] == 1f) ones--
        if (eased == 1f) ones++
        slope[i] = eased
        if (ones == ahead) sum = ahead.toDouble()
        count++
        return g
    }

    override fun getOutput(): ByteBuffer {
        if (super.isEnded() && inside > 0) {
            val left = inside
            val out = replaceOutputBuffer(left * channels * 2)
            val want = gain().coerceAtLeast(1f)
            // a stream shorter than the window never filled it: its first frame is at 0
            if (left < ahead) at = 0
            repeat(left) { push(null, out, want) }
            inside = 0
            out.flip()
        }
        return super.getOutput()
    }

    override fun isEnded(): Boolean = super.isEnded() && inside == 0

    private companion object {
        const val AHEAD_MS = 5
        const val BACK_S = 0.1
        const val MIN_RISE = 0.05f
        /** a film held down for a bang isn't quiet for long after it */
        const val FILM_RISE = 0.5f
        const val FULL_SCALE = 32767f
    }
}
