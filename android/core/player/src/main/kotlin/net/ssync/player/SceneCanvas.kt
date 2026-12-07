package net.ssync.player

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * pure-kotlin drawing surface for the sidebar weather and holiday scenes.
 * no android or compose types live here so core/player stays portable.
 */
interface SceneSprite {
    val width: Int
    val height: Int
}

/** opaque brush returned by gradient builders so the host can cache native shaders */
interface SceneBrush

enum class SceneBlendMode { SOURCE_OVER, LIGHTER, SOURCE_ATOP }
enum class SceneCap { BUTT, ROUND }
enum class SceneJoin { MITER, ROUND }

@JvmInline
value class SceneColor(val argb: Int) {
    companion object {
        fun rgba(r: Int, g: Int, b: Int, a: Double): SceneColor {
            val ai = (a.coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt().coerceIn(0, 255)
            return SceneColor(
                (ai shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF),
            )
        }

        fun rgb(r: Int, g: Int, b: Int): SceneColor = rgba(r, g, b, 1.0)
    }
}

data class SceneRgb(val r: Int, val g: Int, val b: Int) {
    fun alpha(a: Double): SceneColor = SceneColor.rgba(r, g, b, a)

    companion object {
        /** parses "r,g,b" strings like those in Holidays.LUNAR_FIREWORKS */
        fun parse(csv: String): SceneRgb {
            val parts = csv.split(',')
            val r = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 255
            val g = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 255
            val b = parts.getOrNull(2)?.trim()?.toIntOrNull() ?: 255
            return SceneRgb(r, g, b)
        }
    }
}

data class ColorStop(val offset: Double, val color: SceneColor)

interface SceneCanvas {
    var globalAlpha: Double
    var blendMode: SceneBlendMode
    var lineWidth: Double
    var lineCap: SceneCap
    var lineJoin: SceneJoin

    fun save()
    fun restore()
    fun translate(x: Double, y: Double)
    fun rotate(radians: Double)
    fun scale(sx: Double, sy: Double)

    /** affine transform in logical dp coordinates: x' = a*x + c*y + e, y' = b*x + d*y + f */
    fun setTransform(a: Double, b: Double, c: Double, d: Double, e: Double, f: Double)
    fun resetTransform()

    fun clearRect(x: Double, y: Double, w: Double, h: Double)
    fun fillRect(x: Double, y: Double, w: Double, h: Double, color: SceneColor)
    fun fillRect(x: Double, y: Double, w: Double, h: Double, brush: SceneBrush)
    fun drawSprite(sprite: SceneSprite, x: Double, y: Double, w: Double, h: Double)

    fun createLinearGradient(
        x0: Double,
        y0: Double,
        x1: Double,
        y1: Double,
        stops: List<ColorStop>,
    ): SceneBrush

    fun createRadialGradient(
        x0: Double,
        y0: Double,
        r0: Double,
        x1: Double,
        y1: Double,
        r1: Double,
        stops: List<ColorStop>,
    ): SceneBrush

    fun beginPath()
    fun closePath()
    fun moveTo(x: Double, y: Double)
    fun lineTo(x: Double, y: Double)
    fun quadraticCurveTo(cpx: Double, cpy: Double, x: Double, y: Double)
    fun arc(x: Double, y: Double, radius: Double, startAngle: Double, endAngle: Double)
    fun ellipse(
        x: Double,
        y: Double,
        rx: Double,
        ry: Double,
        rotation: Double,
        startAngle: Double,
        endAngle: Double,
    )
    fun fill(color: SceneColor)
    fun fill(brush: SceneBrush)
    fun stroke(color: SceneColor)
    fun stroke(brush: SceneBrush)

    /** bake an offscreen sprite once; blurRadius softens puff edges where supported */
    fun bake(width: Int, height: Int, blurRadius: Double = 0.0, paint: (SceneCanvas) -> Unit): SceneSprite?
}

internal fun clamp(v: Double, lo: Double, hi: Double): Double =
    if (v < lo) lo else if (v > hi) hi else v

internal fun lerp(a: Double, b: Double, k: Double): Double = a + (b - a) * k

internal fun smoothstep(a: Double, b: Double, v: Double): Double {
    val k = clamp((v - a) / (b - a), 0.0, 1.0)
    return k * k * (3.0 - 2.0 * k)
}

internal fun softDot(canvas: SceneCanvas, rgb: SceneRgb): SceneSprite? =
    canvas.bake(32, 32) { g ->
        val grad = g.createRadialGradient(
            16.0, 16.0, 0.0, 16.0, 16.0, 16.0,
            listOf(
                ColorStop(0.0, rgb.alpha(1.0)),
                ColorStop(0.35, rgb.alpha(0.6)),
                ColorStop(1.0, rgb.alpha(0.0)),
            ),
        )
        g.fillRect(0.0, 0.0, 32.0, 32.0, grad)
    }

/**
 * stamp soft puffs, then blur the lot so no single puff shows. a cloud you
 * can count the circles in looks cheap. `flat` squashes it toward a
 * stratus band (overcast, fog). where blur isn't supported the puffs are
 * already soft, it's just a little lumpier
 */
internal fun puffSprite(
    canvas: SceneCanvas,
    rgb: SceneRgb,
    rng: () -> Double,
    w: Int,
    h: Int,
    puffs: Int,
    flat: Double,
    blur: Double,
): SceneSprite? = canvas.bake(w, h, blurRadius = blur) { g ->
    for (i in 0 until puffs) {
        val a = rng() * PI * 2.0
        val rr = sqrt(rng())
        val x = w / 2.0 + cos(a) * rr * w * 0.34
        val y = h * 0.55 + sin(a) * rr * h * 0.16 * flat - (1.0 - rr) * h * 0.1 * flat
        val r = lerp(h * 0.18, h * 0.36, rng()) * (1.0 - rr * 0.3)
        g.save()
        g.translate(x, y)
        // the gradient lives in the translated space, centered on the puff
        val grad = g.createRadialGradient(
            0.0, 0.0, 0.0, 0.0, 0.0, r,
            listOf(
                ColorStop(0.0, rgb.alpha(0.5)),
                ColorStop(0.55, rgb.alpha(0.2)),
                ColorStop(1.0, rgb.alpha(0.0)),
            ),
        )
        g.scale(1.0, lerp(1.0, 0.55, 1.0 - flat))
        g.fillRect(-r, -r, r * 2.0, r * 2.0, grad)
        g.restore()
    }
}

/** a leaf, pointed both ends, with a midrib. drawn edge-on it flips */
internal fun leafSprite(canvas: SceneCanvas, fill: SceneColor, rib: SceneColor): SceneSprite? =
    canvas.bake(28, 16) { g ->
        g.beginPath()
        g.moveTo(2.0, 8.0)
        g.quadraticCurveTo(12.0, -1.0, 26.0, 8.0)
        g.quadraticCurveTo(12.0, 17.0, 2.0, 8.0)
        g.closePath()
        g.fill(fill)
        g.lineWidth = 0.8
        g.beginPath()
        g.moveTo(3.0, 8.0)
        g.lineTo(25.0, 8.0)
        g.stroke(rib)
    }
