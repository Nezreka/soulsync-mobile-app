package net.ssync.player.eq

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * the text files the headphone sites hand out (AutoEq, PEQdB, squig.link) and
 * Equalizer APO and REW write. the web players read them by the same rules
 * (webui/src/routes/player/-engine/peq.ts).
 */
data class EqFile(
    val preampDb: Double,
    val bands: List<EqBand>,
    /** lines that asked for something this can't play */
    val skipped: Int = 0,
) {
    companion object {
        private val KINDS = mapOf(
            "PK" to EqKind.PEAK, "PEQ" to EqKind.PEAK, "MODAL" to EqKind.PEAK,
            "LS" to EqKind.LOW_SHELF, "LSC" to EqKind.LOW_SHELF, "LSQ" to EqKind.LOW_SHELF, "LSF" to EqKind.LOW_SHELF,
            "HS" to EqKind.HIGH_SHELF, "HSC" to EqKind.HIGH_SHELF, "HSQ" to EqKind.HIGH_SHELF, "HSF" to EqKind.HIGH_SHELF,
            "LP" to EqKind.LOW_PASS, "LPQ" to EqKind.LOW_PASS, "HP" to EqKind.HIGH_PASS, "HPQ" to EqKind.HIGH_PASS,
            "NO" to EqKind.NOTCH, "NOTCH" to EqKind.NOTCH,
        )
        private val I = setOf(RegexOption.IGNORE_CASE)
        private val LINE = Regex("""^filter\s*\d*\s*:?\s*(on|off)\s+([a-z]+)\b(.*)$""", I)
        private val PREAMP = Regex("""^preamp\s*:?\s*([-+\u2212]?[\d.,]+)""", I)
        private val POINTS = Regex("""^graphiceq\s*:""", I)
        private val FC = Regex("""\bfc\s+([\d.,]+)\s*(k?)""", I)
        private val GAIN = Regex("""\bgain\s+([-+\u2212]?[\d.,]+)""", I)
        private val Q = Regex("""\bq\s+([\d.,]+)""", I)
        private val WIDTH = Regex("""\bbw\s+(?:oct\s+)?([\d.,]+)""", I)
        private val SLOPE = Regex("""^\s*([\d.,]+)\s*db\b""", I)
        private val THOUSANDS = Regex("""^\d{1,3}(,\d{3})+(\.\d+)?$""")

        /** what the file says, null when it isn't one */
        fun read(text: String): EqFile? {
            val lines = text.removePrefix("\uFEFF").lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            lines.firstOrNull { POINTS.containsMatchIn(it) }?.let { return fromPoints(it) }
            var preamp = 0.0
            var skipped = 0
            val bands = ArrayList<EqBand>()
            for (line in lines) {
                PREAMP.find(line)?.let { preamp += number(it.groupValues[1]) ?: 0.0 }
                val m = LINE.find(line) ?: continue
                val type = m.groupValues[2].uppercase()
                if (type == "NONE") continue // REW lists its empty slots
                val band = band(type, m.groupValues[3])
                if (band == null || bands.size == EqBand.MOST) skipped++
                else bands += band.copy(on = m.groupValues[1].equals("on", ignoreCase = true))
            }
            if (bands.isEmpty()) return null
            return EqFile(rounded(preamp.coerceIn(EqMath.PREAMP_MIN, EqMath.PREAMP_MAX), 2), bands, skipped)
        }

        /** the same file the other way, for another player */
        fun write(preampDb: Double, bands: List<EqBand>): String = buildString {
            fun f(n: Double, digits: Int) = String.format(java.util.Locale.ROOT, "%.${digits}f", n)
            append("Preamp: ${f(preampDb, 1)} dB\n")
            bands.forEachIndexed { i, b ->
                append("Filter ${i + 1}: ${if (b.on) "ON" else "OFF"} ${b.kind.code} Fc ${f(b.freq, 1).removeSuffix(".0")} Hz")
                if (b.kind.hasGain) append(" Gain ${f(b.gain, 2)} dB")
                append(" Q ${f(b.q, 3)}\n")
            }
        }

        /** "1,5" is one and a half, "1,000 Hz" is a thousand */
        private fun number(text: String, thousands: Boolean = false): Double? {
            val t = text.replace('\u2212', '-')
            return (if (thousands && THOUSANDS.matches(t)) t.replace(",", "") else t.replace(',', '.')).toDoubleOrNull()
        }

        private fun band(type: String, rest: String): EqBand? {
            val kind = KINDS[type] ?: return null
            val fc = FC.find(rest) ?: return null
            var freq = (number(fc.groupValues[1], thousands = true) ?: return null) * if (fc.groupValues[2].isEmpty()) 1 else 1000
            if (freq <= 0) return null
            val gain = GAIN.find(rest)?.let { number(it.groupValues[1]) } ?: 0.0
            var q = Q.find(rest)?.let { number(it.groupValues[1]) } ?: WIDTH.find(rest)?.let { number(it.groupValues[1]) }?.let(::qOfOctaves)
            // "LSC 10.8 dB Fc ...": a slope instead of a width
            val slope = SLOPE.find(rest)?.let { number(it.groupValues[1]) }
            if (slope != null && (kind == EqKind.LOW_SHELF || kind == EqKind.HIGH_SHELF)) {
                val steep = (slope / 12).coerceIn(0.05, 1.0)
                q = qOfSlope(steep, gain)
                // "LS 6dB" says where the shelf begins, the others where its middle is
                val half = 2.0.pow(abs(gain) / (24 * steep))
                if (type == "LS") freq *= half
                if (type == "HS") freq /= half
            }
            return EqBand(kind = kind, freq = freq, gain = gain, q = q?.takeIf { it > 0 } ?: if (kind == EqKind.PEAK) 1.41 else EqBand.SHELF_Q).clean()
        }

        /** a width in octaves as a Q */
        private fun qOfOctaves(bw: Double) = sqrt(2.0.pow(bw)) / (2.0.pow(bw) - 1)

        /** how steep a shelf is (1: 12 dB an octave) as a Q */
        private fun qOfSlope(slope: Double, gain: Double): Double {
            val a = 10.0.pow(gain / 40)
            return 1 / sqrt(max(0.01, (a + 1 / a) * (1 / slope - 1) + 2))
        }

        /** a curve of many points ("GraphicEQ: 20 -6.5; 21 -6.4; ...") as ten bands */
        private fun fromPoints(line: String): EqFile? {
            val points = line.replace(POINTS, "").split(";").mapNotNull { p ->
                val two = p.trim().split(Regex("\\s+")).map { it.toDoubleOrNull() }
                val (hz, db) = if (two.size == 2) two else return@mapNotNull null
                if (hz != null && db != null && hz > 0) hz to db else null
            }.sortedBy { it.first }
            if (points.size < 2) return null
            fun at(hz: Double): Double {
                val next = points.indexOfFirst { it.first >= hz }
                if (next <= 0) return points[if (next < 0) points.lastIndex else 0].second
                val (x0, y0) = points[next - 1]
                val (x1, y1) = points[next]
                return y0 + (y1 - y0) * ln(hz / x0) / ln(x1 / x0)
            }
            val centres = DoubleArray(10) { 31.25 * 2.0.pow(it) }
            val base = centres.maxOf(::at)
            val want = centres.map { at(it) - base }
            // neighbours reach into each other: turn each down by what the rest already does
            var bands = centres.indices.map { EqBand(freq = centres[it], gain = want[it], q = 1.41).clean() }
            repeat(12) {
                val now = EqMath.curveDb(bands, centres)
                bands = bands.mapIndexed { i, b -> b.copy(gain = rounded((b.gain + (want[i] - now[i]) * 0.6).coerceIn(-24.0, 24.0), 2)) }
            }
            return EqFile(rounded(base.coerceIn(EqMath.PREAMP_MIN, EqMath.PREAMP_MAX), 2), bands)
        }
    }
}
