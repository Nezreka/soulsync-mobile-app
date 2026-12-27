package net.ssync.player

import android.media.MediaDataSource
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The ordinary crossfade, mixed on this device: the end of one song over the
 * start of the next, sample by sample, as a piece for [SpliceSink]. It was a
 * second player that took the first song over by the clock. That one needs a
 * moment to begin, and for that long there was a hole right where the fade
 * starts. It needs no server, so it's the same on a plane.
 */
internal object PhoneFade {
    /** the first song alone in front: its place in it is found by listening there */
    const val LEAD_S = 2.5
    /** and the second alone behind */
    const val OWN_S = 2.0
    /** a decoder may begin a little beside where it was asked to */
    private const val SPARE_S = 1.0

    /** how much of each song is read, for a fade of [seconds] */
    fun tailS(seconds: Int): Double = LEAD_S + seconds + SPARE_S
    fun headS(seconds: Int): Double = seconds + OWN_S

    /**
     * [end]: the first song's sound up to its last sample, [start]: the second's
     * from its first. [lastS]: how long the first is. null: one of them is too
     * short for a fade of [seconds]
     */
    fun mix(end: MixDecoder.Sound, start: MixDecoder.Sound, lastS: Double, seconds: Int, rate: Int, fromDb: Float = 0f, toDb: Float = 0f): SongMix? {
        // both fades of a song have to fit in it, and leave something
        if (seconds <= 0 || lastS < seconds * 2 + LEAD_S + OWN_S) return null
        val a = pair(end, rate) ?: return null
        val b = pair(start, rate) ?: return null
        val lead = (LEAD_S * rate).roundToInt()
        val over = seconds * rate
        val own = (OWN_S * rate).roundToInt()
        val first = a.size / 2 - lead - over
        if (first < 0 || b.size / 2 < over + own) return null
        val up = 10f.pow(fromDb / 20)
        val down = 10f.pow(toDb / 20)
        val out = ShortArray((lead + over + own) * 2)
        for (i in 0 until lead + over + own) {
            val t = ((i - lead + 0.5) / over).coerceIn(0.0, 1.0) * PI / 2
            val ga = if (i < lead + over) up * cos(t).toFloat() else 0f
            val gb = if (i >= lead) down * sin(t).toFloat() else 0f
            for (c in 0..1) {
                var v = 0f
                if (ga != 0f) v += a[(first + i) * 2 + c] * ga
                if (gb != 0f) v += b[(i - lead) * 2 + c] * gb
                out[i * 2 + c] = Math.round(v).coerceIn(-32768, 32767).toShort()
            }
        }
        return SongMix(
            MixTimes(
                outS = lastS - LEAD_S - seconds, leadS = LEAD_S, overS = seconds.toDouble(), ownS = OWN_S,
                inS = seconds + OWN_S, seconds = LEAD_S + seconds + OWN_S, onBeat = false,
            ),
            rate, out,
        )
    }

    /** two channels at [rate]. null: five channels, or a rate too odd */
    private fun pair(sound: MixDecoder.Sound, rate: Int): ShortArray? {
        val two = when (sound.channels) {
            2 -> sound.samples
            1 -> ShortArray(sound.samples.size * 2) { sound.samples[it / 2] }
            else -> return null
        }
        if (sound.rate != rate && !Retune.works(sound.rate, 2, rate)) return null
        return Retune.all(two, sound.rate, rate)
    }

    /** reads both songs the way the player does, from what it has kept of them. blocks. null: one can't be read here */
    @OptIn(UnstableApi::class)
    fun make(songs: DataSource.Factory, from: MediaItem, to: MediaItem, lastS: Double, seconds: Int, rate: Int, fromDb: Float, toDb: Float): SongMix? {
        if (rate <= 0 || lastS < seconds * 2 + LEAD_S + OWN_S) return null
        val end = SongBytes(songs, from).use { MixDecoder.end(it, lastS, tailS(seconds)) } ?: return null
        val start = SongBytes(songs, to).use { MixDecoder.start(it, headS(seconds)) } ?: return null
        return mix(end, start, lastS, seconds, rate, fromDb, toDb)
    }
}

/** a song of the queue for android's own reader, over the player's sources: kept, downloaded or streamed */
@OptIn(UnstableApi::class)
internal class SongBytes(private val songs: DataSource.Factory, item: MediaItem) : MediaDataSource() {
    private val spec = item.localConfiguration.let { DataSpec.Builder().setUri(it!!.uri).setKey(it.customCacheKey).build() }
    private var source: DataSource? = null
    private var at = -1L
    private var size = C.LENGTH_UNSET.toLong()
    private val skipped by lazy { ByteArray(16 * 1024) }

    /** -1: nobody knows yet */
    @Synchronized
    override fun getSize(): Long {
        if (size < 0 && source == null) open(0)
        return size
    }

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, count: Int): Int {
        if (count == 0) return 0
        if (size in 0..position) return -1
        // a little further on is quicker read than asked for anew
        while (source != null && position - at in 1..NEAR) {
            val n = source!!.read(skipped, 0, min(skipped.size.toLong(), position - at).toInt())
            if (n < 0) return -1
            at += n
        }
        if (source == null || at != position) open(position)
        val n = source!!.read(buffer, offset, count)
        if (n < 0) return -1
        at += n
        return n
    }

    private fun open(position: Long) {
        shut()
        val from = songs.createDataSource()
        source = from
        val left = from.open(spec.buildUpon().setPosition(position).build())
        if (left != C.LENGTH_UNSET.toLong()) size = max(size, position + left)
        at = position
    }

    private fun shut() {
        try {
            source?.close()
        } catch (_: IOException) {
            // it was only read
        }
        source = null
    }

    @Synchronized
    override fun close() = shut()

    private companion object {
        const val NEAR = 256 * 1024L
    }
}
