package net.ssync.player.fx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

/**
 * the dials' work on a stereo song, a sample at a time: [next] takes one, and
 * leaves it in [left] and [right]. full scale is 1. nothing comes out louder
 * than [Limiter.TOP], however far they're turned.
 */
class EffectRack(private val rate: Int) {
    var left = 0.0
        private set
    var right = 0.0
        private set

    private val want = DoubleArray(5)
    private val have = DoubleArray(5)
    private val glide = 1 - exp(-1.0 / (rate * 0.045))

    private val bass = Bass(rate)
    private val punch = Punch(rate)
    private val air = arrayOf(Air(rate), Air(rate))
    private val width = Width(rate)
    private val room = Room(rate)
    private val limiter = Limiter(rate)

    /** the side you turn away from gets quieter, the other one stays as it is */
    private var side = 0.0
    private var sideNow = 0.0

    fun turn(to: Effects) {
        for (e in Effect.entries) want[e.ordinal] = to[e] / 100.0
        side = to.balance.coerceIn(-100, 100) / 100.0
    }

    /** every dial is at zero, and has been long enough to be there */
    val idle: Boolean get() = want.indices.all { want[it] == 0.0 && have[it] < 0.0005 } && side == 0.0 && abs(sideNow) < 0.0005

    fun next(l: Double, r: Double) {
        // a dial goes where it's turned to without a step
        for (i in have.indices) have[i] += (want[i] - have[i]) * glide
        val low = bass.next((l + r) / 2, have[0])
        val hit = punch.next(l, r, have[1])
        val a = (l + low) * hit
        val b = (r + low) * hit
        width.next(a + air[0].next(a, have[2]), b + air[1].next(b, have[2]), have[3])
        room.next(width.left, width.right, have[4])
        limiter.next(room.left, room.right)
        sideNow += (side - sideNow) * glide
        left = limiter.left * (1 - sideNow.coerceAtLeast(0.0))
        right = limiter.right * (1 + sideNow.coerceAtMost(0.0))
    }
}

/** the first order: everything under (or over) [hz], gently */
internal class Slope(hz: Double, rate: Int) {
    private val k = 1 - exp(-2 * PI * hz / rate)
    private var y = 0.0
    fun low(x: Double): Double {
        y += (x - y) * k
        return y
    }
    fun high(x: Double): Double = x - low(x)
}

/** the second order, steeper */
internal class Steep(hz: Double, rate: Int, private val high: Boolean) {
    private val g = tan(PI * (hz / rate).coerceAtMost(0.49))
    private val a1 = 1 / (1 + g * (g + SQ))
    private var one = 0.0
    private var two = 0.0
    fun next(x: Double): Double {
        val v3 = x - two
        val v1 = a1 * (one + g * v3)
        val v2 = two + g * v1
        one = 2 * v1 - one
        two = 2 * v2 - two
        // numbers that shrink for ever are slow
        if (abs(one) < TINY) one = 0.0
        if (abs(two) < TINY) two = 0.0
        return if (high) x - SQ * v1 - v2 else v2
    }

    private companion object { val SQ = sqrt(2.0) }
}

private const val TINY = 1e-18

/** more of the lowest, and its overtones: an ear puts the bass they belong to back in */
private class Bass(rate: Int) {
    private val shelf = Slope(85.0, rate)
    private val deep = Steep(115.0, rate, high = false)
    private val from = Steep(105.0, rate, high = true)
    private val to = Steep(330.0, rate, high = false)

    fun next(mid: Double, k: Double): Double {
        val low = shelf.low(mid)
        val d = deep.next(mid)
        val over = to.next(from.next(tanh(d * 3.2) * 0.42 + abs(d) * 0.7))
        return k * (low * 1.05 + over * 0.9)
    }
}

/** louder for the moment something starts: how far the sound is ahead of what it just was */
private class Punch(rate: Int) {
    private val up = 1 - exp(-1.0 / (rate * 0.0006))
    private val down = 1 - exp(-1.0 / (rate * 0.070))
    private val after = 1 - exp(-1.0 / (rate * 0.032))
    private val smooth = 1 - exp(-1.0 / (rate * 0.0015))
    private var fast = 0.0
    private var slow = 0.0
    private var gain = 0.0

    fun next(l: Double, r: Double, k: Double): Double {
        val x = max(abs(l), abs(r))
        fast += (x - fast) * if (x > fast) up else down
        slow += (fast - slow) * if (fast > slow) after else down
        // a held note's own waves are no start
        val ahead = ((fast - slow) / (slow + 0.004) - 0.18).coerceIn(0.0, 1.0)
        gain += (ahead - gain) * smooth
        return 1 + k * 0.75 * gain
    }
}

/** the top a little up, and new overtones above it, made from what's under them */
private class Air(rate: Int) {
    private val shelf = Slope(7_500.0, rate)
    private val from = Steep(4_600.0, rate, high = true)
    private val to = Steep(9_500.0, rate, high = false)
    private val out = Steep(8_800.0, rate, high = true)
    private val slower = 1 - exp(-1.0 / (rate * 0.004))
    private var level = 0.0

    fun next(x: Double, k: Double): Double {
        val top = shelf.high(x)
        val band = to.next(from.next(x))
        level += (abs(band) - level) * slower
        // squared is the octave above it, and over its level it's as loud as what it comes from
        val over = out.next(band * band / (level + 0.0008))
        return k * (top * 0.55 + over * 0.5)
    }
}

/** the difference between the two sides, up. a song that has none gets some of its own; played in mono it's all gone again */
private class Width(rate: Int) {
    var left = 0.0
        private set
    var right = 0.0
        private set
    private val sides = Slope(210.0, rate)
    private val middle = Slope(420.0, rate)
    private val spread = listOf(0.0047, 0.0079, 0.0113).map { Around((it * rate).toInt(), 0.62) }

    fun next(l: Double, r: Double, k: Double) {
        val mid = (l + r) / 2
        val side = (l - r) / 2
        var own = middle.high(mid)
        for (s in spread) own = s.next(own)
        val wide = side + k * (sides.high(side) * 0.85 + own * 0.30)
        val center = mid * (1 - 0.10 * k)
        left = center + wide
        right = center - wide
    }
}

/** lets every tone through as loud as it was, each a little later than the next */
private class Around(n: Int, private val g: Double) {
    private val line = DoubleArray(n.coerceAtLeast(1))
    private var at = 0
    fun next(x: Double): Double {
        val was = line[at]
        val into = x + was * g
        line[at] = if (abs(into) < TINY) 0.0 else into
        if (++at == line.size) at = 0
        return was - into * g
    }
}

/** eight echoes that feed each other, duller each time around, as a room's walls do */
private class Room(rate: Int) {
    var left = 0.0
        private set
    var right = 0.0
        private set
    private val lines = doubleArrayOf(0.0231, 0.0277, 0.0313, 0.0361, 0.0403, 0.0449, 0.0493, 0.0547).map { DoubleArray((it * rate).toInt() or 1) }
    private val at = IntArray(8)
    private val back = DoubleArray(8) { 10.0.pow(-3.0 * lines[it].size / rate / LASTS) }
    private val dull = DoubleArray(8)
    private val dulls = 1 - exp(-2 * PI * 5_200.0 / rate)
    private val wait = DoubleArray((0.013 * rate).toInt())
    private var w = 0
    private val clear = Slope(190.0, rate)
    private val softer = listOf(Around((0.0051 * rate).toInt(), 0.6), Around((0.0019 * rate).toInt(), 0.6))
    private val read = DoubleArray(8)

    fun next(l: Double, r: Double, k: Double) {
        val into = wait[w]
        wait[w] = clear.high((l + r) / 2)
        if (++w == wait.size) w = 0
        var x = into
        for (s in softer) x = s.next(x)
        var sum = 0.0
        for (i in 0 until 8) {
            dull[i] += (lines[i][at[i]] - dull[i]) * dulls
            read[i] = dull[i] * back[i]
            sum += read[i]
        }
        sum *= 0.25
        for (i in 0 until 8) {
            val v = read[i] - sum + x * 0.35
            lines[i][at[i]] = if (abs(v) < TINY) 0.0 else v
            if (++at[i] == lines[i].size) at[i] = 0
        }
        val much = k * k * 0.62
        left = l + much * (read[0] - read[2] + read[4] - read[6])
        right = r + much * (read[1] - read[3] + read[5] - read[7])
    }

    /** seconds until it's 60 db down */
    private companion object { const val LASTS = 0.95 }
}

/** sees a peak coming and is down by the time it's there */
internal class Limiter(rate: Int) {
    var left = 0.0
        private set
    var right = 0.0
        private set
    private val n = (rate * 0.0015).toInt().coerceAtLeast(8)
    private val l = DoubleArray(n)
    private val r = DoubleArray(n)
    private val soft = DoubleArray(n) { 1.0 }
    private var sum = n.toDouble()
    private var at = 0
    private val up = 1 - exp(-1.0 / (rate * 0.09))
    private var gain = 1.0
    /** the lowest gain any of the waiting samples needs, without looking at all of them each time */
    private val lows = DoubleArray(n + 2)
    private val since = LongArray(n + 2)
    private var first = 0
    private var many = 0
    private var t = 0L

    fun next(x: Double, y: Double) {
        val peak = max(abs(x), abs(y))
        val need = if (peak > TOP) TOP / peak else 1.0
        while (many > 0 && lows[(first + many - 1) % lows.size] >= need) many--
        ((first + many) % lows.size).let { lows[it] = need; since[it] = t }
        many++
        while (since[first] < t - n) { first = (first + 1) % lows.size; many-- }
        t++
        val lowest = lows[first]
        gain = if (lowest < gain) lowest else gain + (lowest - gain) * up
        sum += gain - soft[at]
        soft[at] = gain
        val g = (sum / n).coerceAtMost(1.0)
        left = l[at] * g
        right = r[at] * g
        l[at] = x
        r[at] = y
        if (++at == n) {
            at = 0
            // adding and taking away for hours drifts
            sum = soft.sum()
        }
    }

    companion object { const val TOP = 0.985 }
}
