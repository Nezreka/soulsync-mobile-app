package net.ssync.player.direct

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** a song on its way past android. [format] null: the dac doesn't take its [rate], so android changes it after all */
data class Straight(val rate: Int, val format: DacFormat?)

/** what goes straight to the dac right now, for the screens. null: the usual way */
object DirectSound {
    internal val going = MutableStateFlow<Straight?>(null)
    val now: StateFlow<Straight?> = going
}

/**
 * two ways out: [usual], with everything that's done to a song on the way,
 * and [direct], with nothing. which one is picked when a song's sound begins,
 * so a change while one plays needs the player to start over (stop, prepare).
 * [listen]: the visuals. they hear the usual way by themselves.
 */
@OptIn(UnstableApi::class)
class DirectSwitch(
    private val usual: AudioSink,
    private val direct: AudioSink,
    private val wanted: () -> Boolean,
    private val letGo: () -> Unit,
    private val listen: TeeAudioProcessor.AudioBufferSink?,
) : ForwardingAudioSink(usual) {
    private val both = listOf(usual, direct)
    private var to = usual
    private var heard: Format? = null
    private var ears = ByteBuffer.allocate(0)
    private var toldUs = C.TIME_UNSET

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        val next = if (wanted() && inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW) direct else usual
        if (next !== to) {
            to.flush()
            to.reset()
            if (to === direct) letGo()
            to = next
        }
        to.configure(inputFormat, specifiedBufferSize, outputChannels)
        heard = inputFormat.takeIf { to === direct }
        if (to === direct) listen?.flush(inputFormat.sampleRate, inputFormat.channelCount, C.ENCODING_PCM_16BIT) else DirectSound.going.value = null
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // a buffer that didn't fit comes again: the visuals take it once
        if (to === direct && presentationTimeUs != toldUs) {
            toldUs = presentationTimeUs
            tell(buffer)
        }
        return to.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    private fun tell(buffer: ByteBuffer) {
        val floats = when (heard?.pcmEncoding) {
            C.ENCODING_PCM_FLOAT -> true
            C.ENCODING_PCM_16BIT -> false
            else -> return
        }
        val out = listen ?: return
        val samples = buffer.remaining() / if (floats) 4 else 2
        if (ears.capacity() < samples * 2) ears = ByteBuffer.allocate(samples * 2)
        WholeNumbers.of(buffer, samples, floats, 16, ears)
        out.handleBuffer(ears.order(ByteOrder.LITTLE_ENDIAN))
    }

    // the decoder makes floats when they're taken as they are: all of a song's bits are in there
    override fun getFormatSupport(format: Format): Int =
        if (wanted() && format.sampleMimeType == MimeTypes.AUDIO_RAW) direct.getFormatSupport(format) else usual.getFormatSupport(format)

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long = to.getCurrentPositionUs(sourceEnded)
    override fun play() = to.play()
    override fun pause() = to.pause()
    override fun handleDiscontinuity() = to.handleDiscontinuity()
    override fun playToEndOfStream() = to.playToEndOfStream()
    override fun isEnded(): Boolean = to.isEnded
    override fun hasPendingData(): Boolean = to.hasPendingData()
    override fun flush() {
        toldUs = C.TIME_UNSET
        to.flush()
    }

    override fun reset() {
        both.forEach { it.reset() }
        gone()
    }

    override fun release() {
        both.forEach { it.release() }
        gone()
    }

    private fun gone() {
        if (to === direct) DirectSound.going.value = null
        letGo()
    }

    // what's set stays set, whichever is on
    override fun setListener(listener: AudioSink.Listener) = both.forEach { it.setListener(listener) }
    override fun setPlayerId(playerId: PlayerId?) = both.forEach { it.setPlayerId(playerId) }
    override fun setClock(clock: Clock) = both.forEach { it.setClock(clock) }
    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) = both.forEach { it.setPlaybackParameters(playbackParameters) }
    override fun getPlaybackParameters(): PlaybackParameters = to.playbackParameters
    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) = both.forEach { it.setSkipSilenceEnabled(skipSilenceEnabled) }
    override fun getSkipSilenceEnabled(): Boolean = to.skipSilenceEnabled
    override fun setAudioAttributes(audioAttributes: AudioAttributes) = both.forEach { it.setAudioAttributes(audioAttributes) }
    override fun getAudioAttributes(): AudioAttributes? = to.audioAttributes
    override fun setAudioSessionId(audioSessionId: Int) = both.forEach { it.setAudioSessionId(audioSessionId) }
    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) = both.forEach { it.setAuxEffectInfo(auxEffectInfo) }
    override fun setPreferredDevice(audioDeviceInfo: AudioDeviceInfo?) = both.forEach { it.setPreferredDevice(audioDeviceInfo) }
    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) = both.forEach { it.setOutputStreamOffsetUs(outputStreamOffsetUs) }
    override fun setVolume(volume: Float) = both.forEach { it.setVolume(volume) }
}

/** the direct way's own output: a track in the dac's format, or a plain one where that can't be had */
@OptIn(UnstableApi::class)
class DirectTracks(private val dac: UsbDac) : DefaultAudioSink.AudioTrackProvider {
    override fun getAudioTrack(config: AudioSink.AudioTrackConfig, attributes: AudioAttributes, session: Int): AudioTrack {
        val made = if (Build.VERSION.SDK_INT >= 34) straight(config, attributes, session) else null
        DirectSound.going.value = Straight(config.sampleRate, made?.goes)
        if (made == null) dac.letGo()
        return made ?: DefaultAudioSink.AudioTrackProvider.DEFAULT.getAudioTrack(config, attributes, session)
    }

    @RequiresApi(34)
    private fun straight(config: AudioSink.AudioTrackConfig, attributes: AudioAttributes, session: Int): StraightTrack? {
        val floats = config.encoding == C.ENCODING_PCM_FLOAT
        if (config.tunneling || config.offload || (!floats && config.encoding != C.ENCODING_PCM_16BIT)) return null
        val goes = DirectRules.pick(config.sampleRate, Integer.bitCount(config.channelConfig), dac.offers()) ?: return null
        val format = dac.take(goes) ?: return null
        val frames = config.bufferSize / (goes.channels * if (floats) 4 else 2)
        return runCatching {
            StraightTrack(
                attributes.audioAttributesV21.audioAttributes, format, frames * goes.channels * goes.bits / 8,
                if (session == C.AUDIO_SESSION_ID_UNSET) AudioManager.AUDIO_SESSION_ID_GENERATE else session, goes, floats,
            )
        }.getOrNull()?.let { t ->
            if (t.state == AudioTrack.STATE_INITIALIZED) t else null.also { t.release() }
        }
    }
}

/** takes what the player writes and hands it on in the dac's own numbers */
private class StraightTrack(
    attributes: android.media.AudioAttributes,
    format: android.media.AudioFormat,
    bytes: Int,
    session: Int,
    val goes: DacFormat,
    private val floats: Boolean,
) : AudioTrack(attributes, format, bytes, MODE_STREAM, session) {
    private var ready = ByteBuffer.allocateDirect(0)

    override fun write(audioData: ByteBuffer, sizeInBytes: Int, writeMode: Int): Int {
        val from = if (floats) 4 else 2
        val width = goes.bits / 8
        val samples = sizeInBytes / from
        if (ready.capacity() < samples * width) ready = ByteBuffer.allocateDirect(samples * width)
        WholeNumbers.of(audioData, samples, floats, goes.bits, ready)
        val wrote = super.write(ready, ready.remaining(), writeMode)
        if (wrote <= 0) return wrote
        val taken = wrote / width * from
        audioData.position(audioData.position() + taken)
        return taken
    }
}
