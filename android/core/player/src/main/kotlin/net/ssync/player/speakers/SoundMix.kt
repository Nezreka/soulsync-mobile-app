package net.ssync.player.speakers

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * what the decks play, as one sound of 16 bit stereo at [rate]. a deck writes
 * well ahead of what the phone has played. only what the phone has played is
 * passed on, so a skip, a pause or a fade is the same one in the speaker.
 */
internal class SoundMix(val rate: Int) {
    private val lanes = LinkedHashSet<Lane>()

    /** one deck's way in. [played]: the frames the phone has played of it so far, at its own [from] rate */
    inner class Lane(private val from: Int, private val channels: Int, private val played: () -> Long) {
        private val turn = if (from == rate) null else RateTurner(from, rate)
        private var sound = FloatArray(rate * 2)
        private var head = 0
        private var size = 0
        /** frames given on, at [rate] */
        private var given = 0L
        private var over = false
        private var flowing = false
        private var last = Float.NaN

        @Volatile var gain = 1f

        /** [bytes] of [buffer] from where it stands, which isn't moved */
        fun write(buffer: ByteBuffer, bytes: Int) {
            val from = buffer.duplicate().order(ByteOrder.nativeOrder())
            val frames = bytes / (2 * channels)
            val pair = FloatArray(frames * 2)
            for (i in 0 until frames) {
                val left = from.getShort().toFloat()
                val right = if (channels > 1) from.getShort().toFloat() else left
                var middle = 0f
                for (c in 2 until channels) from.getShort().let { if (c == 2) middle = it * 0.7071f }
                pair[i * 2] = left + middle
                pair[i * 2 + 1] = right + middle
            }
            synchronized(lanes) { put(turn?.turn(pair) ?: pair) }
        }

        private fun put(more: FloatArray) {
            if (size + more.size > sound.size) {
                val bigger = FloatArray(max(sound.size * 2, size + more.size))
                for (i in 0 until size) bigger[i] = sound[(head + i) % sound.size]
                sound = bigger
                head = 0
            }
            val end = (head + size) % sound.size
            val first = min(more.size, sound.size - end)
            more.copyInto(sound, end, 0, first)
            more.copyInto(sound, 0, first, more.size)
            size += more.size
        }

        /** nothing more comes: the rest is played out */
        fun ends() = synchronized(lanes) { over = true }

        /** a song that was over still has its last moment to give. one that's cut off hasn't */
        fun close() {
            synchronized(lanes) { if (over) size = min(size, margin * 4) else lanes.remove(this) }
        }

        /** frames that may go out now */
        internal fun due(): Int {
            val here = size / 2
            if (over) return here
            return (played() * rate / from - given).coerceIn(0, here.toLong()).toInt()
        }

        /** true: there was something */
        internal fun add(out: FloatArray, frames: Int): Boolean {
            val due = due()
            // a little ahead before it begins, and again after a hole: the phone counts in steps
            if (!flowing && !over && due < margin) return false
            val take = min(frames, due)
            flowing = take == frames
            val to = gain
            val was = if (last.isNaN()) to else last
            for (i in 0 until take) {
                val g = was + (to - was) * i / take
                out[i * 2] += sound[head] * g
                out[i * 2 + 1] += sound[(head + 1) % sound.size] * g
                head = (head + 2) % sound.size
            }
            if (take > 0) last = to
            size -= take * 2
            given += take
            if (over && size == 0) lanes.remove(this)
            return take > 0
        }
    }

    private val margin = rate * MARGIN_MS / 1000

    fun lane(from: Int, channels: Int, played: () -> Long): Lane = Lane(from, channels, played).also { synchronized(lanes) { lanes += it } }

    /** what the deck that's furthest along has waiting beyond its margin. null: nothing plays */
    fun ahead(): Int? = synchronized(lanes) { lanes.maxOfOrNull { it.due() }?.takeIf { it > 0 }?.minus(margin) }

    /** for how long nothing has played */
    @Volatile var silentMs = 0L
        private set
    private var silent = 0L

    /** the next [frames] of the sound. what nobody plays is silence */
    fun take(frames: Int): ShortArray {
        val sum = FloatArray(frames * 2)
        val some = synchronized(lanes) { lanes.toList().count { it.add(sum, frames) } }
        silent = if (some > 0) 0 else silent + frames
        silentMs = silent * 1000 / rate
        return ShortArray(sum.size) { sum[it].coerceIn(-32768f, 32767f).let { v -> Math.round(v).toShort() } }
    }

    companion object {
        const val MARGIN_MS = 120
    }
}

/**
 * how many frames are due. as many as the time that went by, a hair more or
 * less when the phone's sound chip counts quicker or slower than its clock
 */
internal class SoundPace(private val rate: Int) {
    private var before = Long.MIN_VALUE
    private var rest = 0.0

    fun due(nowNs: Long, ahead: Int?): Int {
        val went = if (before == Long.MIN_VALUE) 0L else (nowNs - before).coerceIn(0L, 1_000_000_000L)
        before = nowNs
        // half a percent at most, and only the sending is quicker: the sound itself is what it is
        val lean = if (ahead == null) 0.0 else (ahead.toDouble() / rate * 0.1).coerceIn(-0.005, 0.005)
        rest += went / 1e9 * rate * (1 + lean)
        val n = rest.toInt()
        rest -= n
        return n
    }
}

/** another number of samples a second, with everything that can be heard left in (a windowed sinc) */
internal class RateTurner(from: Int, to: Int) {
    private val step = from.toDouble() / to
    /** going down, what the new rate can't hold is taken out first */
    private val cut = min(1.0, 1 / step) * 0.95
    private val half = (WIDE / cut).toInt() + 1
    private val shape = Array(PHASES + 1) { p ->
        val at = p.toDouble() / PHASES
        val row = DoubleArray(half * 2) { k ->
            val x = k - half + 1 - at
            val t = x / half
            if (abs(t) >= 1) 0.0 else sinc(x * cut) * cut * (0.42 + 0.5 * cos(PI * t) + 0.08 * cos(2 * PI * t))
        }
        val sum = row.sum()
        FloatArray(row.size) { (row[it] / sum).toFloat() }
    }
    private var kept = FloatArray(half * 2)
    private var at = half.toDouble()

    private fun sinc(x: Double): Double = if (abs(x) < 1e-9) 1.0 else sin(PI * x) / (PI * x)

    fun turn(more: FloatArray): FloatArray {
        val all = kept + more
        val frames = all.size / 2
        val out = FloatArray((((frames - at) / step).toInt() + 2).coerceAtLeast(0) * 2)
        var n = 0
        while (at.toInt() + half < frames) {
            val whole = at.toInt()
            val row = shape[((at - whole) * PHASES).let { Math.round(it).toInt() }]
            var left = 0f
            var right = 0f
            var i = (whole - half + 1) * 2
            for (k in row.indices) {
                left += all[i] * row[k]
                right += all[i + 1] * row[k]
                i += 2
            }
            out[n++] = left
            out[n++] = right
            at += step
        }
        val gone = (at.toInt() - half + 1).coerceAtLeast(0)
        kept = all.copyOfRange(min(gone * 2, all.size), all.size)
        at -= gone
        return out.copyOf(n)
    }

    private companion object {
        const val WIDE = 24
        const val PHASES = 1024
    }
}
