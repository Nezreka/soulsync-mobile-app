package net.ssync.player.desktop

import kotlin.random.Random
import net.ssync.player.classic.ClassicBars

/** rows of little lamps, green to yellow to red, with the last peak left hanging */
class Lamps(w: Int, h: Int) : OldScreen(w, h) {
    private val cols = (w / 9).coerceIn(8, 28)
    private val rows = (h / 6).coerceIn(8, 40)
    private val bars = ClassicBars(cols)

    override fun step(sound: OldSound, dt: Float): Boolean {
        bars.step(sound.bands, dt)
        px.fill(BLACK)
        val cw = w / cols
        val ch = h / rows
        val left = (w - cw * cols) / 2
        val top = (h - ch * rows) / 2
        for (c in 0 until cols) {
            val lit = (bars.at[c] * rows + 0.5f).toInt()
            val peak = (bars.peak[c] * rows + 0.5f).toInt() - 1
            for (r in 0 until rows) {
                val high = r.toFloat() / rows
                val colour = if (high > 0.86f) RED else if (high > 0.66f) YELLOW else GREEN
                val on = r < lit || (r == peak && r > 0)
                box(left + c * cw + 1, top + (rows - 1 - r) * ch + 1, cw - 1, ch - 1, if (on) colour else dim(colour, 0.17f))
            }
        }
        return true
    }

    private companion object {
        const val GREEN = 0xFF10E42C.toInt()
        const val YELLOW = 0xFFF2E21C.toInt()
        const val RED = 0xFFF23A24.toInt()
    }
}

/** the wave itself on a green tube, with the squares behind it. the last ones glow on a little */
class Scope(w: Int, h: Int) : OldScreen(w, h) {
    private val glow = FloatArray(w * h)

    override fun step(sound: OldSound, dt: Float): Boolean {
        val fade = (1f - dt * 9f).coerceIn(0f, 1f)
        for (i in glow.indices) glow[i] *= fade
        val n = sound.wave.size
        var before = h / 2
        for (x in 0 until w) {
            val v = if (n == 0) 0f else sound.wave[(x * (n - 1) / (w - 1).coerceAtLeast(1))]
            val y = (h / 2f - v.coerceIn(-1f, 1f) * h * 0.44f).toInt().coerceIn(0, h - 1)
            for (yy in minOf(y, before)..maxOf(y, before)) {
                glow[yy * w + x] = 1f
                if (yy + 1 < h) glow[(yy + 1) * w + x] = maxOf(glow[(yy + 1) * w + x], 0.45f)
            }
            before = y
        }
        val sx = (w / 8).coerceAtLeast(8)
        val sy = (h / 8).coerceAtLeast(8)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val line = (x - w / 2) % sx == 0 || (y - h / 2) % sy == 0
            val back = if (line) 0.22f else 0.05f
            val g = maxOf(glow[i], back)
            px[i] = BLACK or ((glow[i] * glow[i] * 110).toInt() shl 16) or ((g * 255).toInt() shl 8) or (g * 70).toInt()
        }
        return true
    }
}

/** stars coming at you, faster the more bass there is, and a jump on a beat */
class Stars(w: Int, h: Int, seed: Int = 7) : OldScreen(w, h) {
    private val r = Random(seed)
    private val n = (w * h / 130).coerceIn(60, 420)
    private val x = FloatArray(n) { r.nextFloat() * 2 - 1 }
    private val y = FloatArray(n) { r.nextFloat() * 2 - 1 }
    private val z = FloatArray(n) { r.nextFloat() * 0.98f + 0.02f }
    private var speed = 0.1f

    override fun step(sound: OldSound, dt: Float): Boolean {
        val to = 0.1f + sound.bass * 0.9f + sound.loud * 0.35f
        speed += (to - speed) * (dt * if (to > speed) 9f else 2.2f).coerceIn(0f, 1f)
        if (sound.beat) speed += 0.35f
        px.fill(BLACK)
        val half = maxOf(w, h) / 2f
        for (i in 0 until n) {
            val was = z[i]
            z[i] -= dt * speed
            if (z[i] < 0.02f) {
                x[i] = r.nextFloat() * 2 - 1
                y[i] = r.nextFloat() * 2 - 1
                z[i] = 1f
                continue
            }
            val sx = w / 2f + x[i] / z[i] * half
            val sy = h / 2f + y[i] / z[i] * half
            if (sx < 0 || sy < 0 || sx >= w || sy >= h) {
                z[i] = 0f
                continue
            }
            val near = 1f - z[i]
            val c = dim(if (i % 9 == 0) 0xFF9CC4FF.toInt() else if (i % 13 == 0) 0xFFFFD9A0.toInt() else 0xFFFFFFFF.toInt(), 0.25f + near * 0.75f)
            // a fast one leaves a line behind it
            val fx = w / 2f + x[i] / was * half
            val fy = h / 2f + y[i] / was * half
            val long = maxOf(kotlin.math.abs(sx - fx), kotlin.math.abs(sy - fy)).toInt().coerceAtMost(40)
            for (k in 1..long) dot((sx + (fx - sx) * k / long).toInt(), (sy + (fy - sy) * k / long).toInt(), dim(c, 0.55f * (1f - k / (long + 1f))))
            val big = if (near > 0.86f) 3 else if (near > 0.6f) 2 else 1
            box(sx.toInt(), sy.toInt(), big, big, c)
        }
        return true
    }
}
