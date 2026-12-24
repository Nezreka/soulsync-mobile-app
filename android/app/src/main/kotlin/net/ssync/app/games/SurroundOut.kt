package net.ssync.app.games

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import net.ssync.player.SurroundSound
import org.webrtc.AudioTrackSink
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A PC's surround sound, out of every speaker. WebRTC unpacks all its channels
 * but plays two and no more. So it hands them over here ten milliseconds at a
 * time, on the clock of the sound output (it plays along, turned down), and a
 * track with a channel for each speaker plays them.
 *
 * [onData] comes from WebRTC's own sound thread, and anything thrown there ends
 * the app: nothing is.
 */
internal class SurroundOut private constructor(private val track: AudioTrack, val channels: Int) : AudioTrackSink {
    private var closed = false
    private var playing = false
    private var wentQuiet = 0
    /** frames given to the track so far */
    private var given = 0
    private val line = SoundLine()
    private val frameBytes = channels * 2
    private val silence = ByteArray(STEP_FRAMES * frameBytes)
    private val short = ByteBuffer.allocateDirect(2 * silence.size).order(ByteOrder.nativeOrder())

    override fun onData(sound: ByteBuffer?, bits: Int, rate: Int, channelCount: Int, frames: Int, capturedAt: Long) {
        // the first few can still be two channels, before the first packet came
        if (sound == null || bits != 16 || channelCount != channels) return
        synchronized(this) {
            if (closed) return
            runCatching { play(sound.duplicate().order(ByteOrder.nativeOrder()), frames) }
        }
    }

    private fun play(sound: ByteBuffer, frames: Int) {
        if (!playing) {
            // a head start, so the first late one isn't heard
            repeat(HEAD_START) { quiet() }
            track.play()
            playing = true
        } else if (track.underrunCount > wentQuiet) {
            // it ran dry: the head start again, or it would from now on every time
            wentQuiet = track.underrunCount
            line.ranDry()
            quiet()
        }
        val less = line.shorter(given - track.playbackHeadPosition)
        val fits = less > 0 && frames > 2 * less && frames * frameBytes <= short.capacity()
        // never waited for: what doesn't fit was late already
        val wrote = if (fits) {
            short.clear()
            val left = SoundLine.shorten(sound, frames, channels, less, short)
            track.write(short, left * frameBytes, AudioTrack.WRITE_NON_BLOCKING)
        } else track.write(sound, frames * frameBytes, AudioTrack.WRITE_NON_BLOCKING)
        if (wrote > 0) given += wrote / frameBytes
    }

    private fun quiet() {
        val wrote = track.write(silence, 0, silence.size, AudioTrack.WRITE_NON_BLOCKING)
        if (wrote > 0) given += wrote / frameBytes
    }

    fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
        }
        runCatching { track.pause(); track.flush() }
        runCatching { track.release() }
    }

    companion object {
        private const val RATE = 48_000
        private const val STEP_FRAMES = RATE / 100
        private const val HEAD_START = 2

        /** the speakers in the order the PC sends them: front, center and bass, back, sides. it's Android's own */
        internal fun mask(channels: Int): Int? = when (channels) {
            6 -> AudioFormat.CHANNEL_OUT_5POINT1
            8 -> AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
            else -> null
        }

        /** null: this device won't play it, two channels it is */
        fun open(sound: SurroundSound): SurroundOut? {
            val mask = mask(sound.channels) ?: return null
            return runCatching {
                val least = AudioTrack.getMinBufferSize(RATE, mask, AudioFormat.ENCODING_PCM_16BIT)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(mask).build(),
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .setBufferSizeInBytes(maxOf(least, 6 * STEP_FRAMES * sound.channels * 2))
                    .build()
                if (track.state != AudioTrack.STATE_INITIALIZED) {
                    track.release()
                    return null
                }
                SurroundOut(track, sound.channels)
            }.getOrNull()
        }
    }
}

/**
 * The sound that stands in line for the speakers. WebRTC hands over more at once
 * each time it makes its own buffer larger, and that would stay in line for good:
 * the sound came later and later after the picture. What wasn't needed for a whole
 * second goes, two frames in every ten milliseconds, which nobody hears.
 */
internal class SoundLine(private var spare: Int = SPARE) {
    private var least = Int.MAX_VALUE
    private var looked = 0
    private var over = 0

    /** [waiting]: frames in line before the next ten milliseconds. how many frames shorter to play those */
    fun shorter(waiting: Int): Int {
        least = minOf(least, waiting)
        if (++looked >= LOOK) {
            over = (least - spare).coerceAtLeast(0)
            least = Int.MAX_VALUE
            looked = 0
        }
        val now = minOf(over, STEP)
        over -= now
        least -= now // where it was lowest it would be that much lower by now
        return now
    }

    /** it was too short: this device needs more in line */
    fun ranDry() {
        spare = minOf(spare + SPARE, 4 * SPARE)
        over = 0
        least = Int.MAX_VALUE
        looked = 0
    }

    companion object {
        const val SPARE = 480
        const val LOOK = 100
        const val STEP = 2

        /** [frames] of sound in [less] fewer, each drawn between two of its own: the ends stay, so it doesn't click */
        fun shorten(sound: ByteBuffer, frames: Int, channels: Int, less: Int, into: ByteBuffer): Int {
            val left = frames - less
            val step = (frames - 1).toFloat() / (left - 1)
            val from = sound.position()
            for (i in 0 until left) {
                val at = i * step
                val k = at.toInt().coerceAtMost(frames - 2)
                val part = at - k
                for (c in 0 until channels) {
                    val a = sound.getShort(from + (k * channels + c) * 2).toInt()
                    val b = sound.getShort(from + ((k + 1) * channels + c) * 2).toInt()
                    into.putShort((i * channels + c) * 2, Math.round(a + (b - a) * part).toShort())
                }
            }
            return left
        }
    }
}
