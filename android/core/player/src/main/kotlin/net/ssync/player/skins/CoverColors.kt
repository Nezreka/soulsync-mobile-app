package net.ssync.player.skins

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * two colours out of a cover: its strongest, and one clearly beside it. the same
 * sums as the web player's (webui/src/lib/visualizer/color.ts), so a song has the
 * same colours on a phone and in a browser.
 */
data class CoverColors(val main: Int, val accent: Int) {
    private class Bin(var r: Int = 0, var g: Int = 0, var b: Int = 0, var n: Int = 0, var w: Double = 0.0) {
        fun avg() = Triple(r.toDouble() / n, g.toDouble() / n, b.toDouble() / n)
    }

    companion object {
        /** the side of the small copy that's read */
        const val SIDE = 64

        /** soulsync's own, for a song without a cover or with one that's all grey */
        val OURS = CoverColors(0xFF6C5CE7.toInt(), 0xFF22D3EE.toInt())

        fun of(argb: IntArray): CoverColors? {
            val bins = LinkedHashMap<Int, Bin>()
            for (i in argb.indices step 4) {
                val p = argb[i]
                if ((p ushr 24) < 128) continue
                val r = p shr 16 and 0xFF
                val g = p shr 8 and 0xFF
                val b = p and 0xFF
                val light = (r + g + b) / 3.0
                if (light < 24 || light > 240) continue
                val hi = max(r, max(g, b))
                val sat = if (hi == 0) 0.0 else (hi - min(r, min(g, b))).toDouble() / hi
                bins.getOrPut((r shr 4 shl 8) or (g shr 4 shl 4) or (b shr 4)) { Bin() }.apply {
                    this.r += r; this.g += g; this.b += b
                    n++
                    // squared, so a small bright part beats a big dull one. greys count a little
                    w += 0.15 + sat * sat
                }
            }
            val best = bins.values.maxByOrNull { it.w } ?: return null
            val (r, g, b) = best.avg()
            return CoverColors(
                punch(r.roundToInt(), g.roundToInt(), b.roundToInt()),
                beside(bins.values, best).let { punch(it[0], it[1], it[2]) },
            )
        }

        private fun hue(r: Double, g: Double, b: Double): Double {
            val hi = max(r, max(g, b))
            val d = hi - min(r, min(g, b))
            if (d < 12) return -1.0
            val h = 60 * when (hi) {
                r -> ((g - b) / d) % 6
                g -> (b - r) / d + 2
                else -> (r - g) / d + 4
            }
            return if (h < 0) h + 360 else h
        }

        private fun beside(bins: Collection<Bin>, best: Bin): IntArray {
            val (br, bg, bb) = best.avg()
            val h0 = hue(br, bg, bb)
            val pick = bins.filter { bin ->
                if (bin === best || bin.w < best.w * 0.12 || h0 < 0) return@filter false
                val (r, g, b) = bin.avg()
                val h = hue(r, g, b)
                h >= 0 && abs(h - h0).let { min(it, 360 - it) } >= 40
            }.maxByOrNull { it.w }
            if (pick != null) return pick.avg().let { intArrayOf(it.first.roundToInt(), it.second.roundToInt(), it.third.roundToInt()) }
            // a cover of one colour: its neighbour 35 degrees on, a little lighter
            val t = 35.0 / 360 * 2 * PI
            val k = (1 - cos(t)) / 3
            val q = sqrt(1.0 / 3) * sin(t)
            fun c(v: Double) = (v * 1.12 + 10).roundToInt().coerceIn(0, 255)
            return intArrayOf(
                c(br * (cos(t) + k) + bg * (k - q) + bb * (k + q)),
                c(br * (k + q) + bg * (cos(t) + k) + bb * (k - q)),
                c(br * (k - q) + bg * (k + q) + bb * (cos(t) + k)),
            )
        }

        /** more vivid, and never too dark to see */
        private fun punch(r: Int, g: Int, b: Int): Int {
            val hi = max(r, max(g, b))
            val lo = min(r, min(g, b))
            if (hi == lo) return SkinColor.argb(255, r, g, b)
            val mid = (hi + lo) / 2.0
            val c = doubleArrayOf(r.toDouble(), g.toDouble(), b.toDouble())
            for (i in c.indices) c[i] = (mid + (c[i] - mid) * 1.3).roundToInt().toDouble()
            val light = c.sum() / 3
            if (light < 70) for (i in c.indices) c[i] *= 70 / max(light, 1.0)
            return SkinColor.argb(255, c[0].roundToInt(), c[1].roundToInt(), c[2].roundToInt())
        }
    }
}
