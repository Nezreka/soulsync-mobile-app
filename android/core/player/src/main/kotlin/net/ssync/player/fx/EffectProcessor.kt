package net.ssync.player.fx

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** the dials on a player's sound. with all of them at zero every sample stays as it is */
@OptIn(UnstableApi::class)
class EffectProcessor(private val wanted: () -> Effects) : BaseAudioProcessor() {
    private var rate = 48_000
    private var rack: EffectRack? = null
    /** how much of what's heard went through the rack: it comes in and goes out without a step */
    private var through = 0.0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        // a film's six speakers have a room of their own
        return if (inputAudioFormat.channelCount == 2) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun onFlush() {
        rate = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        rack = null
        // a new place in the song starts with them on, not on the way there
        through = if (wanted().any) 1.0 else 0.0
    }

    override fun onReset() {
        rack = null
        through = 0.0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frames = inputBuffer.remaining() / 4
        if (frames == 0) return
        val out = replaceOutputBuffer(frames * 4)
        inputBuffer.order(ByteOrder.nativeOrder())
        val set = wanted()
        val now = rack ?: if (set.any) EffectRack(rate).also { rack = it } else null
        if (now == null) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        now.turn(set)
        val step = 1.0 / (rate * 0.03)
        val on = !now.idle
        repeat(frames) {
            val l = inputBuffer.short / 32768.0
            val r = inputBuffer.short / 32768.0
            now.next(l, r)
            through = (through + if (on) step else -step).coerceIn(0.0, 1.0)
            out.putShort(sample(l + (now.left - l) * through))
            out.putShort(sample(r + (now.right - r) * through))
        }
        if (through == 0.0) rack = null
        out.flip()
    }

    private fun sample(x: Double): Short = Math.round(x * 32768).coerceIn(-32768, 32767).toInt().toShort()
}
