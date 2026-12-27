package net.ssync.player

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Sound at one sample rate made into the same sound at another, as it comes in:
 * 16 bit, one or two channels in, two out. A phone's output can't change its
 * rate while it plays, so a song goes on at the rate of the one it was mixed
 * into. The first frame out is the first frame in: nothing shifts.
 */
class Retune(private val from: Int, private val channels: Int, private val to: Int) {
    private val unit = gcd(from, to)
    private val phases = to / unit
    private val step = from / unit
    private val reach: Int
    private val weights: FloatArray

    /** the frames still needed, two channels, and how many there are */
    private var kept = FloatArray(0)
    private var count = 0

    /** the next frame out, in [phases] of a frame after the first one kept */
    private var at = 0L

    init {
        require(works(from, channels, to))
        // over 20 kHz goes, or over half the new rate when that's less
        val cut = min(1.0, to.toDouble() / from) * 0.93
        reach = ceil(HALF / min(1.0, to.toDouble() / from)).toInt()
        weights = FloatArray(phases * reach * 2)
        for (p in 0 until phases) {
            var sum = 0.0
            val row = DoubleArray(reach * 2) { k ->
                val x = (k - reach + 1) - p.toDouble() / phases
                (sinc(x * cut) * window(x / reach)).also { sum += it }
            }
            for (k in row.indices) weights[p * reach * 2 + k] = (row[k] / sum).toFloat()
        }
        // silence before the first frame
        kept = FloatArray((reach - 1) * 2)
        count = reach - 1
    }

    /** what comes out for [sound], which is read to its end. a little of it waits for the next */
    fun turn(sound: ByteBuffer): ByteBuffer {
        sound.order(ByteOrder.nativeOrder())
        val frames = sound.remaining() / (2 * channels)
        if (kept.size < (count + frames) * 2) kept = kept.copyOf((count + frames) * 2)
        for (i in count until count + frames) {
            val l = sound.short.toFloat()
            kept[i * 2] = l
            kept[i * 2 + 1] = if (channels == 1) l else sound.short.toFloat()
        }
        count += frames
        val taps = reach * 2
        // up to the last one that has all its neighbours
        val left = (count - taps + 1L) * phases - 1 - at
        val ready = if (left < 0) 0 else (left / step + 1).toInt()
        val out = ByteBuffer.allocateDirect(ready * 4).order(ByteOrder.nativeOrder())
        repeat(ready) {
            val first = (at / phases).toInt()
            val row = (at % phases).toInt() * taps
            var l = 0f
            var r = 0f
            for (k in 0 until taps) {
                val w = weights[row + k]
                l += w * kept[(first + k) * 2]
                r += w * kept[(first + k) * 2 + 1]
            }
            out.putShort(clip(l)).putShort(clip(r))
            at += step
        }
        val done = min((at / phases).toInt(), count)
        kept.copyInto(kept, 0, done * 2, count * 2)
        count -= done
        at -= done.toLong() * phases
        out.flip()
        return out
    }

    companion object {
        private const val HALF = 32

        /** a rate too odd would need a table too big */
        fun works(from: Int, channels: Int, to: Int): Boolean =
            from in 8_000..384_000 && to in 8_000..384_000 && channels in 1..2 && to / gcd(from, to) <= 1_000

        /** a whole piece of two channels at once */
        fun all(sound: ShortArray, from: Int, to: Int): ShortArray {
            if (from == to) return sound
            val more = Retune(from, 2, to)
            // the silence after it pushes the last frames out
            val inside = ByteBuffer.allocateDirect((sound.size + more.reach * 2) * 2).order(ByteOrder.nativeOrder())
            for (s in sound) inside.putShort(s)
            inside.position(0)
            val out = more.turn(inside).asShortBuffer()
            val frames = min(out.remaining() / 2, (sound.size / 2L * to / from).toInt())
            return ShortArray(frames * 2).also { out.get(it) }
        }

        private fun clip(v: Float): Short = Math.round(v).coerceIn(-32768, 32767).toShort()

        private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

        private fun sinc(x: Double): Double = if (abs(x) < 1e-9) 1.0 else sin(PI * x) / (PI * x)

        /** kaiser, 80 dB down outside */
        private fun window(x: Double): Double = if (abs(x) >= 1) 0.0 else bessel(8.0 * sqrt(1 - x * x)) / bessel(8.0)

        private fun bessel(x: Double): Double {
            var sum = 1.0
            var term = 1.0
            var k = 1
            while (term > sum * 1e-12) {
                term *= (x / (2 * k)) * (x / (2 * k))
                sum += term
                k++
            }
            return sum
        }
    }
}
