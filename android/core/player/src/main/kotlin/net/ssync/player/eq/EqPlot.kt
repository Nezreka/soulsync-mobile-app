package net.ssync.player.eq

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow

/**
 * where a tone and a gain are on the equalizer's picture. [span]: how many db
 * from the middle to the top
 */
data class EqPlot(val width: Float, val height: Float, val side: Float, val span: Double) {
    fun x(hz: Double): Float = side + ((log10(hz) - FROM) / (TO - FROM)).toFloat() * (width - 2 * side)

    fun hz(x: Float): Double = 10.0.pow(FROM + (x - side) / (width - 2 * side) * (TO - FROM))

    fun y(db: Double): Float = height / 2 * (1 - (db / span).toFloat())

    /** how many db a finger's way up is */
    fun db(up: Float): Double = up / (height / 2) * span

    /** the slider a finger is on: whichever stands closest, at any height */
    fun slider(x: Float): Int = EqSliders.HZ.indices.minBy { abs(x(EqSliders.HZ[it]) - x) }

    /** the band a finger is on. the one [picked] wins while it's within [reach], so one under another can be got at */
    fun band(bands: List<EqBand>, x: Float, y: Float, picked: Int, reach: Float): Int {
        fun away(b: EqBand) = hypot(x(b.freq) - x, y(b.gain) - y)
        if (bands.getOrNull(picked)?.let { away(it) <= reach } == true) return picked
        return bands.indices.minByOrNull { away(bands[it]) }?.takeIf { away(bands[it]) <= reach * 2 } ?: -1
    }

    companion object {
        private val FROM = log10(20.0)
        private val TO = log10(20_000.0)
        private val ROOM = doubleArrayOf(15.0, 18.0, 24.0, 30.0, 36.0, 48.0)

        /** as much room as the bands need, in steps, so it doesn't move with every db */
        fun span(bands: List<EqBand>, curve: DoubleArray): Double {
            val most = maxOf(bands.maxOfOrNull { abs(it.gain) } ?: 0.0, curve.maxOfOrNull { abs(it) } ?: 0.0)
            return ROOM.firstOrNull { most + 1.5 <= it } ?: ROOM.last()
        }
    }
}

/** the numbers next to the picture */
object EqWords {
    /** "+3.5 dB", with no more digits than there are */
    fun db(gain: Double): String = when {
        abs(gain) < 0.05 -> "0 dB"
        else -> (if (gain > 0) "+" else "\u2212") + number(abs(gain), 1) + " dB"
    }

    fun hz(freq: Double): String = if (freq < 1000) number(freq, if (freq < 100) 1 else 0) + " Hz" else number(freq / 1000, 2) + " kHz"

    /** without a language's own comma: it's what the headphone sites print */
    fun number(n: Double, digits: Int): String =
        String.format(java.util.Locale.ROOT, "%.${digits}f", n).let { if ('.' in it) it.trimEnd('0').trimEnd('.') else it }

    /** a number somebody typed, "1.5k" and a comma too */
    fun read(text: String): Double? {
        val t = text.trim().lowercase().replace('\u2212', '-').replace(',', '.').removeSuffix("hz").removeSuffix("db").trim()
        val n = if (t.endsWith("k")) t.dropLast(1).trim().toDoubleOrNull()?.times(1000) else t.toDoubleOrNull()
        return n?.takeIf(Double::isFinite)
    }
}
