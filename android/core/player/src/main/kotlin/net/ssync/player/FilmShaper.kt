package net.ssync.player

import net.ssync.player.eq.EqBand
import net.ssync.player.eq.EqKind
import net.ssync.player.eq.EqMath
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/**
 * [FilmShape] on the sound itself, a frame at a time, all speakers together or
 * the picture of the sound would wander. what comes out can be over full scale:
 * [VolumeBoost] holds that down, it hears it before it's played. a change goes
 * over from the old sound to the new one in [CHANGE_MS].
 */
class FilmShaper(private val wanted: () -> FilmShape) {
    private var rate = 48_000
    private var channels = 2
    private var set = FilmShape()
    private var now: Row? = null
    private var before: Row? = null
    private var left = 0
    private var over = 1
    private var old = DoubleArray(2)
    private var new = DoubleArray(2)

    /** another place in a film, or another film */
    fun start(rate: Int, channels: Int) {
        this.rate = rate
        this.channels = channels
        over = rate * CHANGE_MS / 1000
        old = DoubleArray(channels)
        new = DoubleArray(channels)
        set = wanted()
        now = row(set, null)
        before = null
        left = 0
    }

    /** is there anything to do for the next piece of sound? if not, leave every sample alone */
    fun ready(): Boolean {
        if (left == 0) {
            before = null
            val to = wanted()
            if (to != set) {
                set = to
                before = now
                now = row(to, before)
                left = over
            }
            now?.settle()
        }
        return now != null || left > 0
    }

    private fun row(shape: FilmShape, last: Row?) = if (shape.any) Row(shape, rate, channels, last?.loud ?: 0.0) else null

    /** [frame] in place, 32768 is full scale. the answer: how loud its loudest speaker gets, put on two speakers as well */
    fun next(frame: FloatArray): Float {
        for (c in 0 until channels) new[c] = frame[c] / FULL
        if (left > 0) {
            new.copyInto(old)
            before?.next(old)
        }
        now?.next(new)
        if (left > 0) {
            val was = left.toDouble() / over
            for (c in 0 until channels) new[c] = old[c] * was + new[c] * (1 - was)
            left--
        }
        var peak = 0.0
        for (c in 0 until channels) {
            peak = max(peak, abs(new[c]))
            frame[c] = (new[c] * FULL).toFloat()
        }
        if (channels > 2) peak = max(peak, onTwo())
        return (peak * FULL).toFloat()
    }

    /** a phone or a tv with two speakers adds the others to them afterwards, and that can't go over either */
    private fun onTwo(): Double {
        val centre = if (hasCentre(channels)) new[CENTRE] * HALF else 0.0
        var l = new[0] + centre
        var r = new[1] + centre
        // 4: two in the back. 5: those after a centre. 6 and more: after the deep one, in pairs
        var c = when (channels) { 3 -> 3; 4 -> 2; 5 -> 3; else -> 4 }
        while (c + 1 < channels) {
            l += new[c] * HALF
            r += new[c + 1] * HALF
            c += 2
        }
        return max(abs(l), abs(r))
    }

    /** everything one shape needs, and what it remembers of the sound so far */
    private class Row(shape: FilmShape, rate: Int, private val channels: Int, var loud: Double) {
        private val level = 10.0.pow(shape.level / 20.0)
        private val centre = if (shape.voices && hasCentre(channels)) FilmRules.VOICE else 1.0
        private val rest = if (shape.voices && hasCentre(channels)) FilmRules.REST else 1.0
        private val bands = if (shape.voices && channels <= 2) VOICE_BANDS.map { EqMath.coefficients(it, rate) } else emptyList()
        private val memory = DoubleArray(bands.size * 2 * channels)

        private val held = shape.even != Even.OFF
        private val attack = coefficient(shape.even.attackMs, rate)
        private val release = coefficient(shape.even.releaseMs, rate)
        private val up = shape.even.up * NEPER
        private val from = shape.even.from * NEPER
        private val knee = FilmRules.KNEE_DB * NEPER
        private val slope = 1 - 1 / shape.even.ratio
        private val quiet = exp(2 * (from - knee))
        private val plain = exp(up)

        fun next(x: DoubleArray) {
            if (bands.isNotEmpty()) voicesOnTwo(x)
            var loudest = 0.0
            for (c in 0 until channels) {
                x[c] *= level * if (c == CENTRE) centre else rest
                loudest = max(loudest, x[c] * x[c])
            }
            if (!held) return
            loud += (loudest - loud) * if (loudest > loud) attack else release
            val g = if (loud <= quiet) plain else exp(up - less(ln(loud) / 2 - from))
            for (c in 0 until channels) x[c] *= g
        }

        /** how much is taken off sound that's [above] where loud begins: nothing, then slowly more, then all but 1 / ratio of it */
        private fun less(above: Double): Double = when {
            above <= -knee -> 0.0
            above >= knee -> above * slope
            else -> (above + knee).let { it * it } * slope / (4 * knee)
        }

        private fun voicesOnTwo(x: DoubleArray) {
            if (channels == 2) {
                val l = x[0]
                val r = x[1]
                x[0] = l * (1 - FilmRules.SHARE) + r * FilmRules.SHARE
                x[1] = r * (1 - FilmRules.SHARE) + l * FilmRules.SHARE
            }
            var m = 0
            for (c in 0 until channels) for (b in bands) {
                val into = x[c]
                val y = b[0] * into + memory[m]
                memory[m] = b[1] * into - b[3] * y + memory[m + 1]
                memory[m + 1] = b[2] * into - b[4] * y
                x[c] = y
                m += 2
            }
        }

        /** in silence what's remembered gets smaller for ever, and numbers that small are slow */
        fun settle() {
            for (i in memory.indices) if (abs(memory[i]) < TINY) memory[i] = 0.0
            if (loud < TINY) loud = 0.0
        }
    }

    companion object {
        private const val CHANGE_MS = 50
        private const val FULL = 32768.0
        private const val TINY = 1e-15
        private const val HALF = 0.707
        /** a dB in the unit of ln and exp */
        private const val NEPER = 0.11512925464970229

        /** android's order: left, right, centre, deep, back left, back right, side left, side right */
        private const val CENTRE = 2

        /** four speakers are two in front and two in the back */
        fun hasCentre(channels: Int): Boolean = channels == 3 || channels >= 5

        private val VOICE_BANDS = listOf(
            EqBand(freq = FilmRules.SPEECH_HZ, gain = FilmRules.SPEECH_DB, q = FilmRules.SPEECH_Q),
            EqBand(kind = EqKind.LOW_SHELF, freq = FilmRules.DEEP_HZ, gain = FilmRules.DEEP_DB),
        )

        /** ffmpeg's: after four times [ms] there's nothing left to follow */
        private fun coefficient(ms: Double, rate: Int): Double = if (ms <= 0) 1.0 else (4000.0 / (ms * rate)).coerceAtMost(1.0)
    }
}
