package net.ssync.app.player

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import net.ssync.player.HearWav

/**
 * hear's microphone (design §5, §7): 16 khz mono 16-bit pcm off AudioRecord,
 * cut into ~2.5 s segments, each handed to [onSegment] the moment it fills
 * so the screen can upload it while the rest records.
 *
 * the rules live here, not in callers: capture runs only between [start]
 * and [stop] (or the 12 second cap, whichever comes first), on its own
 * thread, in the foreground of the hear page. nothing in this class can
 * start itself, and there is no background or remote path into it.
 */
internal class HearRecorder(
    private val onLevel: (Float) -> Unit,
    private val onSegment: (ByteArray) -> Unit,
    private val onFinished: () -> Unit,
) {
    @Volatile private var running = false
    private var thread: Thread? = null

    val isRunning: Boolean get() = running

    @SuppressLint("MissingPermission") // the screen asks first; start() is only called with the grant in hand
    fun start() {
        if (running) return
        running = true
        thread = Thread({ run() }, "hear-capture").also { it.start() }
    }

    /** stop now; the partial segment still goes out, marked finished by the caller */
    fun stop() {
        running = false
    }

    private fun run() {
        val minBuffer = AudioRecord.getMinBufferSize(
            HearWav.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val readSamples = HearWav.SAMPLE_RATE / 4 // a level reading four times a second
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                HearWav.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, readSamples * 4),
            )
        } catch (e: Exception) {
            running = false
            onFinished()
            return
        }
        val segment = ByteArray(HearWav.SEGMENT_SAMPLES * 2)
        var segmentFilled = 0
        var totalSamples = 0
        val maxSamples = HearWav.SAMPLE_RATE * MAX_SECONDS
        val buffer = ShortArray(readSamples)
        try {
            record.startRecording()
            while (running && totalSamples < maxSamples) {
                val want = minOf(readSamples, maxSamples - totalSamples)
                val read = record.read(buffer, 0, want)
                if (read <= 0) break
                val bytes = shortsToBytes(buffer, read)
                onLevel(HearWav.peakLevel(bytes))
                var offset = 0
                while (offset < read) {
                    val room = HearWav.SEGMENT_SAMPLES - segmentFilled
                    val take = minOf(room, read - offset)
                    System.arraycopy(bytes, offset * 2, segment, segmentFilled * 2, take * 2)
                    segmentFilled += take
                    offset += take
                    if (segmentFilled == HearWav.SEGMENT_SAMPLES) {
                        onSegment(segment.copyOf())
                        segmentFilled = 0
                    }
                }
                totalSamples += read
            }
        } catch (e: Exception) {
            // a dead mic mid-capture: what was gathered still counts
        } finally {
            if (segmentFilled > 0) onSegment(segment.copyOf(segmentFilled * 2))
            runCatching { record.stop() }
            record.release()
            running = false
            onFinished()
        }
    }

    private fun shortsToBytes(shorts: ShortArray, count: Int): ByteArray {
        val out = ByteArray(count * 2)
        for (i in 0 until count) {
            val v = shorts[i].toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    companion object {
        /** the hard cap on one listen, design §5 */
        const val MAX_SECONDS = 12
    }
}
