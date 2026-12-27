package net.ssync.player.pocket

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * a wheel under a thumb: round and round for up and down, and five keys on it.
 * places are from its middle, x to the right and y down.
 */
class Wheel(private val inner: Float = 0.38f, steps: Int = 24) {
    enum class Key { MENU, NEXT, PLAY, PREVIOUS, PICK }

    private val step = 2 * PI / steps
    private var last = 0.0
    private var left = 0.0
    private var way = 0.0
    private val times = ArrayDeque<Long>()

    /** what's under the finger, until it turns out to be a turn. null: nothing */
    var key: Key? = null; private set

    /** it has turned since it was put down: no key any more */
    var turning = false; private set

    /** it's on its way round, even if it's no step yet: that thumb isn't holding a key */
    val rolls: Boolean get() = abs(way) > step * 0.65

    /** [size]: how far the edge is from the middle. false: beside the wheel */
    fun down(x: Float, y: Float, size: Float): Boolean {
        val far = hypot(x, y) / size
        turning = false
        left = 0.0
        way = 0.0
        times.clear()
        // thumbs are wide: a little over the edge still counts
        key = if (far > 1.12f) null else if (far < inner) Key.PICK else side(x, y)
        last = atan2(y, x).toDouble()
        return key != null
    }

    /** how many steps it went on, clockwise is more */
    fun move(x: Float, y: Float, atMs: Long): Int {
        if (key == Key.PICK || key == null && !turning) return 0
        val now = atan2(y, x).toDouble()
        var by = now - last
        if (by > PI) by -= 2 * PI
        if (by < -PI) by += 2 * PI
        // straight across the middle isn't a turn
        last = now
        if (abs(by) > PI * 0.6) return 0
        left += by
        way += by
        // the first step takes a whole one: a thumb that presses rolls a little
        val n = (left / step).toInt()
        if (n == 0) return 0
        left -= n * step
        turning = true
        key = null
        repeat(abs(n)) { times.addLast(atMs) }
        while (times.isNotEmpty() && atMs - times.first() > 400) times.removeFirst()
        return n
    }

    /** let go: the key that was pressed, if it was one */
    fun up(): Key? = key.also { key = null; turning = false }

    /** a held key did its thing already */
    fun spent() {
        key = null
    }

    /** rows a step is worth in a list of [rows]: fast fingers get through a long one */
    fun gear(rows: Int): Int {
        val perSecond = times.size * 2.5f
        val g = if (perSecond < 15) 1 else if (perSecond < 25) 2 else if (perSecond < 38) 4 else 8
        return g.coerceAtMost((rows / 25).coerceAtLeast(1))
    }

    private fun side(x: Float, y: Float): Key =
        if (abs(x) > abs(y)) { if (x > 0) Key.NEXT else Key.PREVIOUS } else if (y > 0) Key.PLAY else Key.MENU
}
