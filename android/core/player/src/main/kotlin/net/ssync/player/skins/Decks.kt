package net.ssync.player.skins

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * a record and its arm. everything is in record radii: the record is a circle
 * of 1 around 0,0, y grows downwards. the needle really is over the place that
 * plays, so where you put it down is where it goes on.
 */
object VinylDeck {
    /** the first groove, and the last one before the label */
    const val OUTER = 0.94
    const val INNER = 0.42
    const val PIVOT_X = 1.12
    const val PIVOT_Y = -0.92
    /** pivot to needle: a little past the middle of the record, as on a real arm */
    const val ARM = 1.52
    /** the arm in its rest, beside the record */
    val REST: Double by lazy { angleAt(1.10) }

    fun radius(progress: Double): Double = OUTER + (INNER - OUTER) * progress.coerceIn(0.0, 1.0)
    fun progress(radius: Double): Double = ((radius - OUTER) / (INNER - OUTER)).coerceIn(0.0, 1.0)

    /** the arm's direction, in radians, that puts the needle [radius] from the middle */
    fun angleAt(radius: Double): Double {
        val far = hypot(PIVOT_X, PIVOT_Y)
        val toMiddle = atan2(-PIVOT_Y, -PIVOT_X)
        val bend = acos(((ARM * ARM + far * far - radius * radius) / (2 * ARM * far)).coerceIn(-1.0, 1.0))
        // of the two ways to reach it, the one that comes from the right
        return toMiddle - bend
    }

    fun angle(progress: Double): Double = angleAt(radius(progress))

    fun needle(angle: Double): Pair<Double, Double> = PIVOT_X + ARM * cos(angle) to PIVOT_Y + ARM * sin(angle)

    /** a finger at [x],[y] holding the arm: where the needle would be. null: off the record, so it's in its rest */
    fun at(x: Double, y: Double): Double? {
        val (nx, ny) = needle(atan2(y - PIVOT_Y, x - PIVOT_X))
        val r = hypot(nx, ny)
        // under the label's edge there are no grooves, it stays on the last one
        return if (r > OUTER + 0.07) null else progress(r)
    }

    /** a turn of a real record, 33 and a third a minute */
    const val TURNS_PER_SECOND = 33.333 / 60
}

/** the two reels of a tape. what leaves one lands on the other, so the pictures agree with the time */
object TapeReels {
    /** how far the wound tape reaches, where the bare hub is [hub] and a full reel [full] */
    fun radius(share: Double, hub: Double, full: Double): Double =
        sqrt(hub * hub + (full * full - hub * hub) * share.coerceIn(0.0, 1.0))

    /** left has what's still to come, right what's been */
    fun left(progress: Double, hub: Double, full: Double) = radius(1 - progress, hub, full)
    fun right(progress: Double, hub: Double, full: Double) = radius(progress, hub, full)

    /** radians a second for a reel of [radius]: the tape runs evenly, so the small one turns faster */
    fun speed(radius: Double, tape: Double): Double = if (radius <= 0) 0.0 else tape / radius
}

/**
 * a needle that moves like a real vu meter's: a third of a second to get there,
 * a hair too far, back. 0 to 1 is the whole scale.
 */
class VuNeedle {
    var at = 0.0
        private set
    private var speed = 0.0

    fun step(target: Double, seconds: Double) {
        // small steps, so a slow frame doesn't throw it off the scale
        var left = seconds.coerceIn(0.0, 0.25)
        while (left > 0) {
            val dt = minOf(left, 0.004)
            speed += (PULL * PULL * (target - at) - 2 * EASE * PULL * speed) * dt
            at = (at + speed * dt).coerceIn(0.0, 1.04)
            left -= dt
        }
    }

    companion object {
        private const val PULL = 17.0
        private const val EASE = 0.81
        /** the level that reads 0 on the scale. songs are mastered far louder than radio was */
        const val ZERO_DB = -13.0
        /** 0 sits at 71 % of the scale and +3 at its end, as printed on the real thing */
        const val ZERO_AT = 0.708
        val MARKS = listOf(-20, -10, -7, -5, -3, 0, 3)

        /** where a level (0 to 1, rms) puts the needle */
        fun place(rms: Double): Double {
            if (rms <= 0) return 0.0
            return (ZERO_AT * rms / Math.pow(10.0, ZERO_DB / 20)).coerceIn(0.0, 1.0)
        }

        fun mark(db: Int): Double = ZERO_AT * Math.pow(10.0, db / 20.0)
    }
}

/** a ring around the cover that is the song: 0 at the top, clockwise */
object Ring {
    fun angle(progress: Double): Double = -PI / 2 + 2 * PI * progress.coerceIn(0.0, 1.0)

    fun progress(x: Double, y: Double): Double {
        val a = (atan2(y, x) + PI / 2) / (2 * PI)
        return if (a < 0) a + 1 else a
    }

    /** dragging past the top doesn't jump from the end to the start */
    fun drag(from: Double, to: Double): Double = when {
        to - from > 0.5 -> 0.0
        from - to > 0.5 -> 1.0
        else -> to
    }
}
