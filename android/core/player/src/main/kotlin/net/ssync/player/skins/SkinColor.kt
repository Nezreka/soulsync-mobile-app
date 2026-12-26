package net.ssync.player.skins

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * a colour as a skin writes it: "#1B1B1F", or "$main" and "$accent" for the
 * cover's own two. after it, any of these in order: "*0.4" towards black,
 * "+0.4" towards white, "@0.6" see-through. "$main*0.35@0.8" is the cover's
 * colour, dark, a little see-through.
 */
object SkinColor {
    private val SHAPE = Regex("""^(#[0-9a-fA-F]{6}|\${'$'}main|\${'$'}accent)((?:[*+@](?:0(?:\.\d+)?|1(?:\.0+)?|\.\d+))*)$""")
    private val STEP = Regex("""([*+@])([\d.]+)""")

    fun ok(text: String): Boolean = SHAPE.matches(text)

    /** [text] as a colour. one that isn't written right is [otherwise] */
    fun read(text: String, cover: CoverColors, otherwise: Int = WHITE): Int {
        val m = SHAPE.matchEntire(text) ?: return otherwise
        var c = when (val base = m.groupValues[1]) {
            "\$main" -> cover.main
            "\$accent" -> cover.accent
            else -> (0xFF000000 or base.drop(1).toLong(16)).toInt()
        }
        for (step in STEP.findAll(m.groupValues[2])) {
            val k = step.groupValues[2].toDouble().coerceIn(0.0, 1.0)
            c = when (step.groupValues[1]) {
                "*" -> mix(c, BLACK, 1 - k)
                "+" -> mix(c, WHITE, k)
                else -> argb((k * 255).roundToInt(), red(c), green(c), blue(c))
            }
        }
        return c
    }

    fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    fun red(c: Int) = c shr 16 and 0xFF
    fun green(c: Int) = c shr 8 and 0xFF
    fun blue(c: Int) = c and 0xFF

    /** [k] of the way from [a] to [b], keeping how see-through [a] is */
    fun mix(a: Int, b: Int, k: Double): Int {
        fun part(x: Int, y: Int) = (x + (y - x) * k).roundToInt()
        return argb(a ushr 24, part(red(a), red(b)), part(green(a), green(b)), part(blue(a), blue(b)))
    }

    private fun light(c: Int): Double {
        fun lin(v: Int) = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * lin(red(c)) + 0.7152 * lin(green(c)) + 0.0722 * lin(blue(c))
    }

    /** 1 (the same) to 21 (black on white), the way wcag counts it */
    fun contrast(a: Int, b: Int): Double {
        val x = light(a)
        val y = light(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    /**
     * [ink] if it can be read on [ground], else as much of black or white mixed
     * in as it takes. cover colours are anything, so no skin can promise it.
     */
    fun readable(ink: Int, ground: Int, least: Double = 4.5): Int {
        if (contrast(ink, ground) >= least) return ink
        val to = if (contrast(WHITE, ground) >= contrast(BLACK, ground)) WHITE else BLACK
        for (k in 1..10) mix(ink, to, k / 10.0).let { if (contrast(it, ground) >= least) return it }
        return mix(ink, to, 1.0)
    }

    const val WHITE = -1
    const val BLACK = 0xFF000000.toInt()
}
