package net.ssync.player.speakers

import android.media.AudioManager
import android.media.AudioTrack
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer

/**
 * a deck's own output. with a speaker on, the phone plays the same thing
 * without a sound and keeps the time with it, and the speaker gets what it
 * played. picked anew whenever a deck's sound begins (a skip, a seek).
 */
@OptIn(UnstableApi::class)
internal object SpeakerTracks : DefaultAudioSink.AudioTrackProvider {
    override fun getAudioTrack(config: AudioSink.AudioTrackConfig, attributes: AudioAttributes, session: Int): AudioTrack =
        Speakers.mix?.let { quiet(it, config, attributes, session) } ?: DefaultAudioSink.AudioTrackProvider.DEFAULT.getAudioTrack(config, attributes, session)

    private fun quiet(mix: SoundMix, config: AudioSink.AudioTrackConfig, attributes: AudioAttributes, session: Int): AudioTrack? {
        if (config.tunneling || config.offload || config.encoding != C.ENCODING_PCM_16BIT) return null
        return runCatching {
            SpeakerTrack(
                mix, attributes.audioAttributesV21.audioAttributes, Util.getAudioFormat(config.sampleRate, config.channelConfig, config.encoding), config.bufferSize,
                if (session == C.AUDIO_SESSION_ID_UNSET) AudioManager.AUDIO_SESSION_ID_GENERATE else session,
            )
        }.getOrNull()?.let { t -> if (t.state == AudioTrack.STATE_INITIALIZED) t else null.also { t.release() } }
    }
}

private class SpeakerTrack(
    mix: SoundMix,
    attributes: android.media.AudioAttributes,
    format: android.media.AudioFormat,
    bytes: Int,
    session: Int,
) : AudioTrack(attributes, format, bytes, MODE_STREAM, session) {
    private var before = 0L
    private var turns = 0L
    // null while the class above is made: it may ask for a volume already
    private val lane: SoundMix.Lane? = mix.lane(format.sampleRate, format.channelCount, ::played)

    init {
        super.setVolume(0f)
    }

    /** the phone's own count goes round after a day of music */
    private fun played(): Long {
        val now = runCatching { playbackHeadPosition }.getOrDefault(0).toLong() and 0xFFFFFFFFL
        if (now < before && before - now > 0x7FFFFFFFL) turns += 1L shl 32
        before = now
        return turns + now
    }

    override fun write(audioData: ByteBuffer, sizeInBytes: Int, writeMode: Int): Int {
        val same = audioData.duplicate()
        val wrote = super.write(audioData, sizeInBytes, writeMode)
        if (wrote > 0) lane?.write(same, wrote)
        return wrote
    }

    /** a fade, or the app's own volume */
    override fun setVolume(gain: Float): Int {
        lane?.gain = gain
        return super.setVolume(0f)
    }

    override fun stop() {
        lane?.ends()
        super.stop()
    }

    override fun flush() {
        lane?.close()
        super.flush()
    }

    override fun release() {
        lane?.close()
        super.release()
    }
}
