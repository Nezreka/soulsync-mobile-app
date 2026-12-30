package net.ssync.player

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** a moment of what the microphone hears: [bands] from low to high, and how loud it is. all 0..1 */
class HearSound(val bands: FloatArray, val loud: Float) {
    companion object {
        val NOTHING = HearSound(FloatArray(HearEar.BANDS), 0f)
    }
}

/**
 * what moves the ring around the button while Hear listens. it's the music in
 * the room and nothing else, no bar is made up.
 *
 * the bars have a scale of their own that follows the room: a phone across the
 * room still fills the ring, and a silent one leaves it flat.
 */
class HearEar(private val rate: Int = HearWav.SAMPLE_RATE) {
    private val last = FloatArray(SIZE)
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    /** the loudest a bar was lately, in db */
    private var top = SILENT_DB

    /** the next piece of sound, [seconds] after the one before */
    fun hear(pcm: ShortArray, count: Int, seconds: Float = count.toFloat() / rate): HearSound {
        val n = count.coerceIn(0, pcm.size)
        if (n == 0) return HearSound.NOTHING
        val keep = (SIZE - n).coerceAtLeast(0)
        if (keep > 0) System.arraycopy(last, SIZE - keep, last, 0, keep)
        val fresh = SIZE - keep
        for (i in 0 until fresh) last[keep + i] = pcm[n - fresh + i] / 32768f

        var power = 0.0
        for (i in 0 until n) (pcm[i] / 32768.0).let { power += it * it }
        val loud = ((db(sqrt(power / n)) - QUIET_DB) / (LOUD_DB - QUIET_DB)).coerceIn(0.0, 1.0).toFloat()

        for (i in 0 until SIZE) {
            re[i] = last[i] * WINDOW[i]
            im[i] = 0f
        }
        fft(re, im)
        val bars = DoubleArray(BANDS) { band ->
            // highs are quiet in every song, and quieter still through a phone's microphone
            db(strongest(edge(band), edge(band + 1))) + TILT_DB * ln(edge(band) / LOW_HZ) / ln(2.0)
        }
        top = max(bars.max(), top - FALLS_DB * seconds).coerceAtLeast(SILENT_DB)
        // its own scale would blow the hum of a silent room up to a full ring
        val here = ((top - HUM_DB) / HUM_FADES_DB).coerceIn(0.0, 1.0)
        return HearSound(FloatArray(BANDS) { (((bars[it] - (top - SPAN_DB)) / SPAN_DB).coerceIn(0.0, 1.0) * here).toFloat() }, loud)
    }

    private fun edge(band: Int): Double = LOW_HZ * (HIGH_HZ / LOW_HZ).pow(band.toDouble() / BANDS)

    /** the strongest between two pitches. low bands are narrower than what the sums can tell apart: in between */
    private fun strongest(from: Double, to: Double): Double {
        val hz = rate.toDouble() / SIZE
        val a = from / hz
        val b = to / hz
        var most = max(at(a), at(b))
        for (bin in (a.toInt() + 1)..b.toInt()) most = max(most, size(bin))
        return most
    }

    private fun at(bin: Double): Double = bin.toInt().let { size(it) + (size(it + 1) - size(it)) * (bin - it) }

    private fun size(bin: Int): Double {
        val i = bin.coerceIn(0, SIZE / 2 - 1)
        return sqrt((re[i] * re[i] + im[i] * im[i]).toDouble()) * 4 / SIZE
    }

    companion object {
        const val BANDS = 24
        private const val SIZE = 512
        private const val LOW_HZ = 90.0
        private const val HIGH_HZ = 6_500.0
        private const val TILT_DB = 2.5
        /** from the loudest bar down to none */
        private const val SPAN_DB = 34.0
        private const val FALLS_DB = 5.0
        private const val SILENT_DB = -90.0
        /** a room nobody plays anything in */
        private const val HUM_DB = -56.0
        private const val HUM_FADES_DB = 10.0
        private const val QUIET_DB = -58.0
        private const val LOUD_DB = -14.0
        private val WINDOW = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * PI * it / (SIZE - 1))).toFloat() }

        private fun db(v: Double): Double = 20 * log10(max(v, 1e-6))

        private fun fft(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j or bit
                if (i < j) {
                    re[i] = re[j].also { re[j] = re[i] }
                    im[i] = im[j].also { im[j] = im[i] }
                }
            }
            var len = 2
            while (len <= n) {
                val turn = -2 * PI / len
                for (start in 0 until n step len) for (k in 0 until len / 2) {
                    val c = cos(turn * k).toFloat()
                    val s = sin(turn * k).toFloat()
                    val a = start + k
                    val b = a + len / 2
                    val x = re[b] * c - im[b] * s
                    val y = re[b] * s + im[b] * c
                    re[b] = re[a] - x
                    im[b] = im[a] - y
                    re[a] += x
                    im[a] += y
                }
                len = len shl 1
            }
        }

        /** bars rise at once and fall slowly: from [was] towards [to], [seconds] later */
        fun ease(was: Float, to: Float, seconds: Float): Float =
            was + (to - was) * (1f - exp(-seconds * if (to > was) 26f else 7f))
    }
}
