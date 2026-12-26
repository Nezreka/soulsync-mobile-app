package net.ssync.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow

/** the dB each row of the queue plays at. laid by the service, read on the playback thread */
class LevelDesk {
    @Volatile private var byRow: Map<String, Float> = emptyMap()

    fun lay(levels: Map<String, Float>) {
        byRow = levels
    }

    /** 0: as it is */
    fun dbOf(row: String?): Float = byRow[row] ?: 0f
}

/**
 * Even loudness: each song's samples at its own level, from its first to its
 * last. The player's volume can't do that: it's heard at once, while up to half
 * a second of the song before is still on its way out.
 *
 * Everything is on the playback thread.
 */
@OptIn(UnstableApi::class)
class LevelSink(
    sink: AudioSink,
    private val desk: LevelDesk,
    /** told what each song plays at, as it begins */
    private val says: (String) -> Unit = {},
) : ForwardingAudioSink(sink) {
    /** the songs the player reads, by where they lie on its clock: the next one long before it's heard */
    private val rows = object : LinkedHashMap<Long, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, String>) = size > 16
    }
    private var row: String? = null
    private var encoding = C.ENCODING_INVALID
    private var channels = 0

    /** what the sound is multiplied with now. NaN: a song just began, it starts at its own */
    private var at = Float.NaN
    private var given: ByteBuffer? = null
    private var going: ByteBuffer = NONE
    private var room: ByteBuffer = NONE

    fun reads(offsetUs: Long, row: String) {
        rows[offsetUs] = row
    }

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        encoding = if (inputFormat.sampleMimeType == androidx.media3.common.MimeTypes.AUDIO_RAW) inputFormat.pcmEncoding else C.ENCODING_INVALID
        channels = inputFormat.channelCount
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        row = rows[outputStreamOffsetUs]
        at = Float.NaN
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // the same one comes again until all of it is taken
        if (given !== buffer) {
            given = buffer
            going = levelled(buffer)
        }
        if (!super.handleBuffer(going, presentationTimeUs, encodedAccessUnitCount)) return false
        if (going !== buffer) buffer.position(buffer.limit())
        given = null
        return true
    }

    private fun levelled(sound: ByteBuffer): ByteBuffer {
        val to = 10f.pow(desk.dbOf(row) / 20f)
        if (at.isNaN()) {
            at = to
            says("$row at ${desk.dbOf(row)} dB")
        }
        val wide = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> return sound
        }
        if (channels <= 0 || (at == 1f && to == 1f)) return sound
        val from = at
        val bytes = sound.remaining()
        if (room.capacity() < bytes) room = ByteBuffer.allocateDirect(bytes * 2)
        room.clear()
        room.order(ByteOrder.nativeOrder())
        val source = sound.duplicate().order(ByteOrder.nativeOrder())
        val frames = bytes / (wide * channels)
        // it was changed in the middle of the song: over there in a moment, without a click
        val steps = if (from == to) 0 else min(frames, SLIDE)
        for (i in 0 until frames) {
            val gain = if (i >= steps) to else from + (to - from) * (i + 1) / steps
            for (c in 0 until channels) {
                when (encoding) {
                    C.ENCODING_PCM_16BIT -> room.putShort(Math.round(source.getShort() * gain).coerceIn(-32768, 32767).toShort())
                    C.ENCODING_PCM_FLOAT -> room.putFloat(source.getFloat() * gain)
                    C.ENCODING_PCM_32BIT -> room.putInt(Math.round(source.getInt() * gain.toDouble()).coerceIn(-0x80000000L, 0x7fffffffL).toInt())
                    else -> {
                        val was = (source.get().toInt() and 0xff) or ((source.get().toInt() and 0xff) shl 8) or (source.get().toInt() shl 16)
                        val now = Math.round(was * gain).coerceIn(-0x800000, 0x7fffff)
                        room.put(now.toByte()).put((now shr 8).toByte()).put((now shr 16).toByte())
                    }
                }
            }
        }
        at = if (abs(to - from) < 1e-6f || steps > 0) to else from
        room.flip()
        return room
    }

    override fun flush() {
        given = null
        going = NONE
        at = Float.NaN
        super.flush()
    }

    override fun reset() {
        given = null
        going = NONE
        super.reset()
    }

    private companion object {
        val NONE: ByteBuffer = ByteBuffer.allocateDirect(0)

        /** frames a change takes, about 45 ms */
        const val SLIDE = 2048
    }
}

/** the stock one, that says which song of the queue it reads */
@OptIn(UnstableApi::class)
internal class SongAudioRenderer(
    context: Context,
    codecs: MediaCodecAdapter.Factory,
    selector: MediaCodecSelector,
    decoderFallback: Boolean,
    handler: Handler,
    listener: AudioRendererEventListener,
    sink: AudioSink,
    private val levels: LevelSink,
) : MediaCodecAudioRenderer(context, codecs, selector, decoderFallback, handler, listener, sink) {
    private val period = Timeline.Period()
    private val window = Timeline.Window()

    override fun onStreamChanged(formats: Array<out Format>, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) {
        // before the rest: the first song's sound is told its place right in there
        val list = timeline
        val at = list.getIndexOfPeriod(mediaPeriodId.periodUid)
        val row = if (at == C.INDEX_UNSET) "" else MusicQueue.rowOf(list.getWindow(list.getPeriod(at, period).windowIndex, window).mediaItem)
        levels.reads(offsetUs, row)
        super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
    }
}
