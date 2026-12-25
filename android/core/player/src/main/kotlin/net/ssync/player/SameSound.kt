package net.ssync.player

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Where a piece of sound is heard again in another: how a player goes from one
 * to the other without a seam. A clock doesn't do: every decoder has a delay of
 * its own, up to 50 ms, and the ear hears two of the same a few ms apart.
 */
object SameSound {
    /** it isn't in there */
    const val NOWHERE = -1

    /** nothing to go by, and nothing to hear either */
    const val SILENT = -2

    /** under this (of full scale, the mean over the piece) there's nothing to go by */
    private const val QUIET = 0.0008

    /** how alike they have to be: 1 is the same. another sample rate or a rounding away is still the same sound */
    private const val ALIKE = 0.97

    /** as good as the best: a loop repeats itself to the sample, then the nearest is meant */
    private const val AS_GOOD = 0.0005

    /** every fourth sample is enough to find the neighbourhood */
    private const val STEP = 4
    private const val PLACES = 8

    /**
     * the frame of [sound] where [piece] begins, looked for up to [reach] frames
     * around [near]. both are one channel
     */
    fun find(sound: FloatArray, piece: FloatArray, near: Int, reach: Int): Int {
        if (silent(piece)) return SILENT
        val from = max(0, near - reach)
        val to = min(sound.size - piece.size, near + reach)
        if (to < from) return NOWHERE

        // roughly: both thinned out
        val rough = thin(sound, from, to - from + piece.size)
        val small = thin(piece, 0, piece.size)
        val alike = FloatArray(rough.size - small.size + 1)
        compare(rough, small, 0, alike)
        val places = alike.indices.sortedByDescending { alike[it] }.take(PLACES)

        // and to the frame, around the best of those. a frame beside the right one is
        // nearly as good in smooth music: only where it's better than on both sides counts
        val exact = HashMap<Int, Float>()
        val one = FloatArray(1)
        fun at(place: Int): Float = exact.getOrPut(place) {
            if (place < from || place > to) return@getOrPut -1f
            compare(sound, piece, place, one)
            one[0]
        }
        val tops = places.flatMap { p -> (from + p * STEP - STEP)..(from + p * STEP + STEP) }.distinct()
            .filter { it in from..to && at(it) >= at(it - 1) && at(it) >= at(it + 1) }
        val best = tops.maxOfOrNull(::at) ?: return NOWHERE
        if (best < ALIKE) return NOWHERE
        return tops.filter { at(it) >= best - AS_GOOD }.minByOrNull { abs(it - near) } ?: NOWHERE
    }

    fun silent(sound: FloatArray): Boolean {
        var sum = 0.0
        for (v in sound) sum += (v * v).toDouble()
        return sum < QUIET * QUIET * max(1, sound.size)
    }

    private fun thin(sound: FloatArray, from: Int, length: Int) = FloatArray(length / STEP) { i ->
        var sum = 0f
        for (k in 0 until STEP) sum += sound[from + i * STEP + k]
        sum / STEP
    }

    /** how alike [piece] is to [sound] at [from] and the places after it: 1 the same, 0 nothing alike */
    private fun compare(sound: FloatArray, piece: FloatArray, from: Int, into: FloatArray) {
        var own = 0.0
        for (v in piece) own += (v * v).toDouble()
        var there = 0.0
        for (i in piece.indices) there += (sound[from + i] * sound[from + i]).toDouble()
        for (at in into.indices) {
            if (at > 0) {
                val gone = sound[from + at - 1]
                val new = sound[from + at + piece.size - 1]
                there += (new * new - gone * gone).toDouble()
            }
            var both = 0f
            for (i in piece.indices) both += sound[from + at + i] * piece[i]
            val most = sqrt(own * max(there, 0.0))
            into[at] = if (most <= 1e-12) 0f else (both / most).toFloat()
        }
    }
}
