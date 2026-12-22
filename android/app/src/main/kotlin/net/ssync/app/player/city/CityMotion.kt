package net.ssync.app.player.city

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** city.json motion values, with compatibility defaults for packs through #2815. */
data class CityMotion(
    val walkMin: Double = 8.0, val walkSpread: Double = 10.0,
    val pathPace: Double = 10.0, val paradeSlow: Double = 9.0, val paradeFast: Double = 15.0,
    val gullRadius: Double = 490.0, val gullRate: Double = .14,
    val roomStep: Double = 5.75, val roomMin: Double = 4.0, val roomMax: Double = 10.0,
) {
    fun winterSnow(distance: Double, width: Double) =
        .43 + .57 * CityLogic.ease((4130 + width / 2 - kotlin.math.abs(distance)) / 1950)

    data class Travel(val offset: Double, val facing: Int, val pace: Double)

    // Web walkers use the double-precision journey.ts hash, unlike fleet selection.
    private fun hash(i: Int) = CityLogic.mod(sin(i * 73.41 + 97) * 19373, 1.0)
    fun streetPace(speed: Double, k: Int, seed: Int) = speed + walkMin + hash(k + seed) * walkSpread
    fun sidewalk(t: Double, phase: Double, extent: Double, pace: Double): Travel {
        val distance = CityLogic.mod(t * pace + phase, 2 * extent)
        return Travel(minOf(distance, 2 * extent - distance), if (distance < extent) 1 else -1, pace)
    }
    fun street(t: Double, speed: Double, k: Int, seed: Int) =
        sidewalk(t, k * 75.0, if (Math.floorMod(k, 18) == 3) 112.0 else 210.0, streetPace(speed, k, seed))

    fun parade(t: Double, speed: Double, i: Int): Travel {
        val pace = speed + if (i % 2 == 1) paradeSlow else paradeFast
        val d = CityLogic.mod(t * pace + i * 907, 6100.0)
        return if (i % 3 == 0) Travel(5150 - d, -1, pace) else Travel(d - 950, 1, pace)
    }

    fun gullFacing(angle: Double, speed: Double) = if (gullRadius * gullRate * cos(angle) > speed) 1 else -1
    fun pose(t: Double, pace: Double, style: Int): Int {
        val size = .91 + .25 * hash(style + 1 + 73)
        return CityLogic.fl(CityLogic.mod(t * pace / (size * 6.6) + style + 1, 2 * PI) * 4 / PI)
    }

    // Eight pre-baked states. Only one room changes between adjacent frames.
    // Spread the switches across the same 8 * 5.75 second loop as the bake.
    // One long stay, four short stays and three intermediate stays.
    private val middle = ((8 * roomStep - 4 * roomMin - roomMax) / 3).coerceIn(roomMin, roomMax)
    private val holds = doubleArrayOf(roomMin, middle, roomMin, roomMax, middle, roomMin, middle, roomMin)
    // Use fixed deadlines: subtracting fractional holds from elapsed time can
    // push the 42-second switch one tick late and shorten the final hold.
    private val deadlines = holds.runningFold(0.0, Double::plus).drop(1).map {
        kotlin.math.round(it * 1_000_000) / 1_000_000
    }.toDoubleArray()
    private val loop = deadlines.last()
    /** Position within the current hold. A guest moves only after the light comes on. */
    fun guestProgress(t: Double, frame: Int): Double {
        val start = if (frame == 0) 0.0 else deadlines[frame - 1]
        return ((CityLogic.mod(t, loop) - start - .45) / 3.0).coerceIn(0.0, 1.0)
    }

    fun roomFrame(t: Double): Int {
        val elapsed = CityLogic.mod(t, loop)
        for (i in deadlines.indices) if (elapsed < deadlines[i]) return i
        return 0
    }
}
