package net.ssync.player

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/** a small sound file as its samples: a piece between two songs is needed whole, before it plays */
internal object MixDecoder {
    class Sound(val rate: Int, val channels: Int, val samples: ShortArray)

    /** the most it may be: a minute of two channels at 48 kHz. pieces are 15 to 30 seconds */
    private const val MOST = 60 * 48_000 * 2
    private const val WAIT_US = 10_000L

    /** null: this device can't read it */
    fun decode(file: ByteArray): Sound? = runCatching {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(Bytes(file))
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return@runCatching null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            // android 8 reads a flac as plain samples already
            if (format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_RAW) plain(extractor, format) else decoded(extractor, format)
        } finally {
            extractor.release()
        }
    }.getOrNull()

    private class Taken {
        var samples = ShortArray(48_000 * 2 * 20)
        var count = 0

        fun add(from: ByteBuffer) {
            val more = from.order(ByteOrder.nativeOrder()).asShortBuffer()
            val n = min(more.remaining(), MOST - count)
            if (count + n > samples.size) samples = samples.copyOf(min(MOST, (count + n) * 2))
            more.get(samples, count, n)
            count += n
        }

        fun all(): ShortArray = samples.copyOf(count)
    }

    private fun plain(extractor: MediaExtractor, format: MediaFormat): Sound? {
        if (!is16Bit(format)) return null
        val taken = Taken()
        val room = ByteBuffer.allocateDirect(256 * 1024)
        while (true) {
            room.clear()
            val n = extractor.readSampleData(room, 0)
            if (n < 0) break
            room.position(0).limit(n)
            taken.add(room)
            extractor.advance()
        }
        return Sound(format.getInteger(MediaFormat.KEY_SAMPLE_RATE), format.getInteger(MediaFormat.KEY_CHANNEL_COUNT), taken.all())
    }

    private fun decoded(extractor: MediaExtractor, format: MediaFormat): Sound? {
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val taken = Taken()
            val info = MediaCodec.BufferInfo()
            var fed = false
            while (true) {
                if (!fed) {
                    val i = codec.dequeueInputBuffer(WAIT_US)
                    if (i >= 0) {
                        val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        fed = n < 0
                        codec.queueInputBuffer(i, 0, n.coerceAtLeast(0), extractor.sampleTime.coerceAtLeast(0), if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        if (!fed) extractor.advance()
                    }
                }
                val o = codec.dequeueOutputBuffer(info, WAIT_US)
                if (o < 0) continue
                if (info.size > 0) {
                    val sound = codec.getOutputBuffer(o)!!
                    sound.position(info.offset).limit(info.offset + info.size)
                    taken.add(sound)
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            val out = codec.outputFormat
            if (!is16Bit(out)) return null
            return Sound(out.getInteger(MediaFormat.KEY_SAMPLE_RATE), out.getInteger(MediaFormat.KEY_CHANNEL_COUNT), taken.all())
        } finally {
            codec.release()
        }
    }

    private fun is16Bit(format: MediaFormat): Boolean =
        !format.containsKey(MediaFormat.KEY_PCM_ENCODING) || format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_16BIT

    private class Bytes(private val all: ByteArray) : MediaDataSource() {
        override fun getSize(): Long = all.size.toLong()

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= all.size) return -1
            val n = min(size, all.size - position.toInt())
            all.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
            return n
        }

        override fun close() = Unit
    }
}
