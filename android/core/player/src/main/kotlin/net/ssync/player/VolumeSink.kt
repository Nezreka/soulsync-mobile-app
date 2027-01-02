package net.ssync.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import net.ssync.player.direct.DirectSwitch
import net.ssync.player.direct.DirectTracks
import net.ssync.player.direct.UsbDac
import net.ssync.player.eq.EqProcessor
import net.ssync.player.eq.EqSound
import net.ssync.player.fx.EffectProcessor
import net.ssync.player.fx.Effects
import net.ssync.player.speakers.SpeakerTracks
import java.nio.ByteBuffer

/**
 * A player's sound output with the volume somebody chose. The player's own
 * volume stays what it was, for fades and the sleep timer: here the two are
 * multiplied. Up to 100 the audio track does it, so it's heard at once; above
 * that [VolumeBoost] makes the sound itself louder.
 *
 * Every call but the format questions comes on the player's playback thread,
 * so a change made elsewhere is picked up with the next piece of sound.
 */
@OptIn(UnstableApi::class)
class VolumeSink(
    sink: AudioSink,
    private val volume: PlayerVolume,
    private val decodes: (mime: String) -> Boolean = DeviceCaps::decodesSurround,
) : ForwardingAudioSink(sink) {
    private var fade = 1f
    private var set = Float.NaN

    override fun setVolume(volume: Float) {
        fade = volume
        apply()
    }

    private fun apply() {
        val v = fade * (volume.percent.value / 100f).coerceAtMost(1f)
        if (v == set) return
        set = v
        super.setVolume(v)
    }

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
        volume.leaves(inputFormat.sampleMimeType.takeIf { it != MimeTypes.AUDIO_RAW })
        apply()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        apply()
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        apply()
        return super.getCurrentPositionUs(sourceEnded)
    }

    override fun release() {
        volume.leaves(null)
        super.release()
    }

    override fun supportsFormat(format: Format): Boolean = !holds(format) && super.supportsFormat(format)

    override fun getFormatSupport(format: Format): Int =
        if (holds(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)

    /** Dolby and DTS can't be sent on at another volume than 100 or evened out, when there's another way to play it */
    private fun holds(format: Format): Boolean {
        val mime = format.sampleMimeType ?: return false
        if (!MimeTypes.isAudio(mime) || mime == MimeTypes.AUDIO_RAW) return false
        if (volume.asItIs) return volume.evenedByItself && decodes(mime)
        return volume.serverHelps || decodes(mime)
    }
}

/**
 * the stock renderers, with [volume] on their sound. [taps]: what else listens in, before the volume.
 * [desk]: songs go over into each other by the pieces laid there. [levels]: each plays as loud as it says there.
 * [equalizer]: what its bands are set to at the moment. [effects]: and the dials.
 * [direct]: past all of that, to a usb dac. [film]: what's done to a film's sound
 */
@OptIn(UnstableApi::class)
class VolumeRenderers(
    context: Context,
    private val volume: PlayerVolume,
    private vararg val taps: AudioProcessor,
    private val desk: MixDesk? = null,
    private val levels: LevelDesk? = null,
    private val equalizer: (() -> EqSound?)? = null,
    private val effects: (() -> Effects)? = null,
    /** songs go straight to a dac when it says so. its visuals hear them there */
    private val direct: (() -> Boolean)? = null,
    private val listen: TeeAudioProcessor.AudioBufferSink? = null,
    /** its sound goes to a speaker on the network when one is on. a film's stays where the picture is */
    private val speakers: Boolean = false,
    private val film: (() -> FilmShape)? = null,
) : DefaultRenderersFactory(context) {
    private var levelled: LevelSink? = null

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        val sink = levelled ?: return super.buildAudioRenderers(
            context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out,
        )
        out += SongAudioRenderer(context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink, sink)
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = VolumeSink(
        DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioTrackProvider(if (speakers) SpeakerTracks else DefaultAudioSink.AudioTrackProvider.DEFAULT)
            .setAudioProcessors(arrayOf(*taps, *listOfNotNull(equalizer?.let(::EqProcessor), effects?.let(::EffectProcessor)).toTypedArray(), VolumeBoost(film?.let(::FilmShaper)) { volume.percent.value / 100f }))
            .build()
            .let<AudioSink, AudioSink> { if (desk == null) it else SpliceSink(it, desk) }
            .let { if (levels == null) it else LevelSink(it, levels) { song -> android.util.Log.i("SoulSyncLevels", song) }.also { made -> levelled = made } }
            .let { if (direct == null) it else pastItAll(context, it, direct) },
        volume,
    )

    private fun pastItAll(context: Context, usual: AudioSink, wanted: () -> Boolean): AudioSink {
        val dac = UsbDac(context)
        val straight = DefaultAudioSink.Builder(context).setEnableFloatOutput(true).setAudioProcessors(emptyArray()).setAudioTrackProvider(DirectTracks(dac)).build()
        return DirectSwitch(usual, straight, wanted, dac::letGo, listen)
    }
}
