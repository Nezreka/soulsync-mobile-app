package net.ssync.player.eq

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

/** what's to be heard: bands in a row after a preamp. a change is a new one of these */
class EqSound(val preampDb: Double, val bands: List<EqBand>)

/**
 * the equalizer, on the sound itself: the same on every device, with as many
 * bands as a curve has. (android's own has about five, elsewhere on each phone,
 * and none at all on some.) a change goes over from the old sound to the new
 * one in [CHANGE_MS]. with nothing to do every sample stays as it is.
 */
@OptIn(UnstableApi::class)
class EqProcessor(private val wanted: () -> EqSound?) : BaseAudioProcessor() {
    private var channels = 2
    private var rate = 48_000
    private var set: EqSound? = null
    private var now: Bank? = null
    /** the sound from before the last change, while it goes */
    private var before: Bank? = null
    private var left = 0
    private var over = 1

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush() {
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        rate = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        over = rate * CHANGE_MS / 1000
        set = wanted()
        now = set?.let { Bank(it, rate, channels) }
        before = null
        left = 0
    }

    override fun onReset() {
        set = null
        now = null
        before = null
        left = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frames = inputBuffer.remaining() / (channels * 2)
        if (frames == 0) return
        val out = replaceOutputBuffer(frames * channels * 2)
        inputBuffer.order(ByteOrder.nativeOrder())
        // one change at a time: while a band is dragged the next one takes the last
        if (left == 0) wanted().let {
            if (it !== set) {
                set = it
                before = now
                now = it?.let { sound -> Bank(sound, rate, channels) }
                left = over
            }
        }
        val fading = minOf(left, frames)
        if (fading > 0) fade(inputBuffer, out, fading)
        val bank = now
        if (bank == null) {
            out.put(inputBuffer)
        } else {
            play(bank, inputBuffer, out, frames - fading)
        }
        bank?.settle()
        out.flip()
    }

    private fun play(bank: Bank, from: ByteBuffer, out: ByteBuffer, frames: Int) {
        repeat(frames) {
            for (c in 0 until channels) out.putShort(sample(bank.next(c, from.short.toDouble())))
        }
    }

    private fun fade(from: ByteBuffer, out: ByteBuffer, frames: Int) {
        repeat(frames) {
            val old = left.toDouble() / over
            for (c in 0 until channels) {
                val x = from.short.toDouble()
                out.putShort(sample((before?.next(c, x) ?: x) * old + (now?.next(c, x) ?: x) * (1 - old)))
            }
            left--
        }
        if (left == 0) before = null
    }

    private fun sample(x: Double): Short = Math.round(x).coerceIn(-32768, 32767).toInt().toShort()

    /** the bands of one sound with what each still remembers of each channel */
    private class Bank(sound: EqSound, rate: Int, channels: Int) {
        private val gain = 10.0.pow(sound.preampDb / 20)
        private val bands = sound.bands.filter { it.on && (it.gain != 0.0 || !it.kind.hasGain) }.map { EqMath.coefficients(it, rate) }
        private val c = DoubleArray(bands.size * 5) { bands[it / 5][it % 5] }
        private val count = bands.size
        private val memory = DoubleArray(count * 2 * channels)

        fun next(channel: Int, x: Double): Double {
            var y = x * gain
            var m = channel * count * 2
            var i = 0
            while (i < c.size) {
                val into = y
                y = c[i] * into + memory[m]
                memory[m] = c[i + 1] * into - c[i + 3] * y + memory[m + 1]
                memory[m + 1] = c[i + 2] * into - c[i + 4] * y
                m += 2
                i += 5
            }
            return y
        }

        /** in silence what's remembered gets smaller for ever, and numbers that small are slow */
        fun settle() {
            for (i in memory.indices) if (memory[i] < TINY && memory[i] > -TINY) memory[i] = 0.0
        }
    }

    private companion object {
        const val CHANGE_MS = 30
        const val TINY = 1e-15
    }
}
