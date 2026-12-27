package net.ssync.player.eq

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/** what a band does. the names are the server's (core/player/eq_curves.py) */
@Serializable
enum class EqKind(val label: String, val code: String, val hasGain: Boolean) {
    @SerialName("peak") PEAK("Peak", "PK", true),
    @SerialName("lowshelf") LOW_SHELF("Low shelf", "LSC", true),
    @SerialName("highshelf") HIGH_SHELF("High shelf", "HSC", true),
    @SerialName("lowpass") LOW_PASS("Low pass", "LPQ", false),
    @SerialName("highpass") HIGH_PASS("High pass", "HPQ", false),
    @SerialName("notch") NOTCH("Notch", "NO", false),
}

/** one band of a parametric equalizer */
@Serializable
data class EqBand(
    val on: Boolean = true,
    val kind: EqKind = EqKind.PEAK,
    val freq: Double,
    val gain: Double = 0.0,
    val q: Double = SHELF_Q,
) {
    /** within what can be played and what the server takes */
    fun clean(): EqBand = copy(
        freq = rounded(freq.coerceIn(LOWEST_HZ, HIGHEST_HZ), 1),
        gain = if (kind.hasGain) rounded(gain.coerceIn(-MOST_DB, MOST_DB), 2) else 0.0,
        q = rounded(q.coerceIn(WIDEST, NARROWEST), 3),
    )

    companion object {
        /** the width of a shelf nobody gave one: the steepest without a bump */
        val SHELF_Q = sqrt(0.5)
        const val LOWEST_HZ = 10.0
        const val HIGHEST_HZ = 22_000.0
        const val MOST_DB = 30.0
        const val WIDEST = 0.1
        const val NARROWEST = 20.0
        const val MOST = 32
    }
}

internal fun rounded(n: Double, digits: Int): Double = 10.0.pow(digits).let { round(n * it) / it }

/** the audio eq cookbook's biquads (rbj), which every one of the headphone sites' files means */
object EqMath {
    const val PREAMP_MIN = -40.0
    const val PREAMP_MAX = 12.0

    /** b0 b1 b2 a1 a2, over a0 */
    fun coefficients(band: EqBand, rate: Int): DoubleArray {
        val w = 2 * PI * min(band.freq, rate * 0.495) / rate
        val cos = cos(w)
        val alpha = sin(w) / (2 * band.q)
        val a = 10.0.pow(band.gain / 40)
        val s = 2 * sqrt(a) * alpha
        val raw = when (band.kind) {
            EqKind.LOW_SHELF -> doubleArrayOf(
                a * (a + 1 - (a - 1) * cos + s), 2 * a * (a - 1 - (a + 1) * cos), a * (a + 1 - (a - 1) * cos - s),
                a + 1 + (a - 1) * cos + s, -2 * (a - 1 + (a + 1) * cos), a + 1 + (a - 1) * cos - s,
            )
            EqKind.HIGH_SHELF -> doubleArrayOf(
                a * (a + 1 + (a - 1) * cos + s), -2 * a * (a - 1 + (a + 1) * cos), a * (a + 1 + (a - 1) * cos - s),
                a + 1 - (a - 1) * cos + s, 2 * (a - 1 - (a + 1) * cos), a + 1 - (a - 1) * cos - s,
            )
            EqKind.LOW_PASS -> doubleArrayOf((1 - cos) / 2, 1 - cos, (1 - cos) / 2, 1 + alpha, -2 * cos, 1 - alpha)
            EqKind.HIGH_PASS -> doubleArrayOf((1 + cos) / 2, -(1 + cos), (1 + cos) / 2, 1 + alpha, -2 * cos, 1 - alpha)
            EqKind.NOTCH -> doubleArrayOf(1.0, -2 * cos, 1.0, 1 + alpha, -2 * cos, 1 - alpha)
            EqKind.PEAK -> doubleArrayOf(1 + alpha * a, -2 * cos, 1 - alpha * a, 1 + alpha / a, -2 * cos, 1 - alpha / a)
        }
        val a0 = raw[3]
        return doubleArrayOf(raw[0] / a0, raw[1] / a0, raw[2] / a0, raw[4] / a0, raw[5] / a0)
    }

    /** how much louder (dB) the bands make a tone of [hz], all together */
    fun responseDb(bands: List<EqBand>, hz: Double, rate: Int = RATE): Double = curveDb(bands, doubleArrayOf(hz), rate)[0]

    /** the same for many tones at once: what a graph draws */
    fun curveDb(bands: List<EqBand>, tones: DoubleArray, rate: Int = RATE): DoubleArray {
        val db = DoubleArray(tones.size)
        for (band in bands) {
            if (!band.on) continue
            val c = coefficients(band, rate)
            for (i in tones.indices) {
                val w = 2 * PI * tones[i] / rate
                db[i] += 10 * log10(max(1e-12, power(c[0], c[1], c[2], w)) / max(1e-12, power(1.0, c[3], c[4], w)))
            }
        }
        return db
    }

    private fun power(x: Double, y: Double, z: Double, w: Double): Double {
        val re = x + y * cos(w) + z * cos(2 * w)
        val im = y * sin(w) + z * sin(2 * w)
        return re * re + im * im
    }

    /** [count] tones from 20 Hz to 20 kHz, as far apart as they sound */
    fun tones(count: Int): DoubleArray = DoubleArray(count) { 20 * 1000.0.pow(it / (count - 1.0)) }

    private val MANY = tones(240)

    /** the most any tone is turned up: what has to be given back so nothing clips. a narrow
     *  band can sit between two of the tones, so its own is asked for too */
    fun peakDb(bands: List<EqBand>): Double {
        val own = bands.filter { it.on }.map { it.freq.coerceIn(20.0, 20_000.0) }.toDoubleArray()
        return max(0.0, curveDb(bands, MANY + own).max())
    }

    const val RATE = 48_000
}
