package net.ssync.player

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/** a sound file as its samples: a piece between two songs is needed whole, before it plays. or only a song's end, or its start */
internal object MixDecoder {
    class Sound(val rate: Int, val channels: Int, val samples: ShortArray)

    /** the most it may be: a minute of two channels at 48 kHz. pieces are 15 to 30 seconds */
    private const val MOST = 60 * 48_000 * 2
    private const val WAIT_US = 10_000L
    /** how much too early a seek may land (s) */
    private const val FAR_S = 15.0

    /** null: this device can't read it */
    fun decode(file: ByteArray): Sound? = read(Bytes(file), 0.0, Double.MAX_VALUE)

    /** the last [seconds] of a song that's [lastS] long */
    fun end(song: MediaDataSource, lastS: Double, seconds: Double): Sound? {
        val from = lastS - seconds
        // some files can only be read from their start: not for a few seconds of the end
        val sound = read(song, from, Double.MAX_VALUE, earliest = from - FAR_S) ?: return null
        val most = (seconds * sound.rate).toInt() * sound.channels
        val all = sound.samples
        return if (all.size <= most) sound else Sound(sound.rate, sound.channels, all.copyOfRange(all.size - most, all.size))
    }

    /** the first [seconds] of a song */
    fun start(song: MediaDataSource, seconds: Double): Sound? = read(song, 0.0, seconds)

    private fun read(from: MediaDataSource, startS: Double, seconds: Double, earliest: Double = 0.0): Sound? = runCatching {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(from)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return@runCatching null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            if (startS > 0) {
                extractor.seekTo((startS * 1e6).toLong(), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                if (extractor.sampleTime < earliest * 1e6) return@runCatching null
            }
            // android 8 reads a flac as plain samples already
            if (format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_RAW) plain(extractor, format, seconds) else decoded(extractor, format, seconds)
        } finally {
            extractor.release()
        }
    }.getOrNull()

    private class Taken {
        var samples = ShortArray(48_000 * 2 * 20)
        var count = 0
        /** there was more than fits */
        var over = false

        /** true: that's as many [seconds] as were wanted */
        fun enough(seconds: Double, format: MediaFormat): Boolean =
            count >= seconds * format.getInteger(MediaFormat.KEY_SAMPLE_RATE) * format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

        fun add(from: ByteBuffer) {
            val more = from.order(ByteOrder.nativeOrder()).asShortBuffer()
            val n = min(more.remaining(), MOST - count)
            if (n < more.remaining()) over = true
            if (count + n > samples.size) samples = samples.copyOf(min(MOST, (count + n) * 2))
            more.get(samples, count, n)
            count += n
        }

        fun all(): ShortArray = samples.copyOf(count)
    }

    private fun plain(extractor: MediaExtractor, format: MediaFormat, seconds: Double): Sound? {
        if (!is16Bit(format)) return null
        val taken = Taken()
        val room = ByteBuffer.allocateDirect(256 * 1024)
        while (!taken.enough(seconds, format)) {
            room.clear()
            val n = extractor.readSampleData(room, 0)
            if (n < 0) break
            room.position(0).limit(n)
            taken.add(room)
            extractor.advance()
        }
        return if (taken.over) null else Sound(format.getInteger(MediaFormat.KEY_SAMPLE_RATE), format.getInteger(MediaFormat.KEY_CHANNEL_COUNT), taken.all())
    }

    private fun decoded(extractor: MediaExtractor, format: MediaFormat, seconds: Double): Sound? {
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
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || taken.enough(seconds, codec.outputFormat)) break
            }
            val out = codec.outputFormat
            if (!is16Bit(out) || taken.over) return null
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
