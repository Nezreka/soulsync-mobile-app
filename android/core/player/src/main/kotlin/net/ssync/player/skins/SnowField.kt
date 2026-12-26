package net.ssync.player.skins

import kotlin.math.hypot
import kotlin.random.Random

/** the snow in a globe: a circle of 1 around 0,0, y down. it sinks to where down is, and a shake throws it up again */
class SnowField(val count: Int = 110, seed: Int = 3) {
    private val rng = Random(seed)
    val x = FloatArray(count)
    val y = FloatArray(count)
    val size = FloatArray(count) { 0.5f + rng.nextFloat() }
    private val vx = FloatArray(count)
    private val vy = FloatArray(count)

    init {
        for (i in 0 until count) {
            do {
                x[i] = rng.nextFloat() * 2 - 1
                y[i] = rng.nextFloat() * 2 - 1
            } while (hypot(x[i], y[i]) > 0.97f)
        }
    }

    /** [gx], [gy] is down (length 1 at rest). [beat] lifts it a little with the music */
    fun step(dt: Float, gx: Float, gy: Float, beat: Float = 0f) {
        val t = dt.coerceIn(0f, 0.05f)
        for (i in 0 until count) {
            // light flakes hang longer than heavy ones, and none falls straight
            val pull = 0.10f + 0.10f * size[i]
            vx[i] += (gx * pull + (rng.nextFloat() - 0.5f) * 0.9f) * t
            vy[i] += (gy * pull + (rng.nextFloat() - 0.5f) * 0.9f - beat * 0.35f * rng.nextFloat()) * t
            val drag = 1f - (1.6f * t).coerceAtMost(1f)
            vx[i] *= drag
            vy[i] *= drag
            x[i] += vx[i] * t
            y[i] += vy[i] * t
            val r = hypot(x[i], y[i])
            if (r > 0.97f) {
                // along the glass, not through it
                x[i] *= 0.97f / r
                y[i] *= 0.97f / r
                val out = (vx[i] * x[i] + vy[i] * y[i]) / (0.97f * 0.97f)
                if (out > 0) {
                    vx[i] -= out * x[i]
                    vy[i] -= out * y[i]
                }
            }
        }
    }

    /** a shake, or a finger through it */
    fun stir(kx: Float, ky: Float) {
        for (i in 0 until count) {
            vx[i] += kx * (0.4f + rng.nextFloat()) + (rng.nextFloat() - 0.5f) * 0.5f * hypot(kx, ky)
            vy[i] += ky * (0.4f + rng.nextFloat()) + (rng.nextFloat() - 0.5f) * 0.5f * hypot(kx, ky)
        }
    }
}
