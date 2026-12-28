package net.ssync.player.fx

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class EffectsTest {
    private val rate = 48_000
    private class Heard(val l: DoubleArray, val r: DoubleArray)

    /** a song through the rack, its first [skip] seconds not looked at */
    private fun run(set: Effects, seconds: Double, skip: Double = 0.4, song: (Double) -> Pair<Double, Double>): Heard {
        val rack = EffectRack(rate).also { it.turn(set) }
        val n = (seconds * rate).toInt()
        val from = (skip * rate).toInt()
        val l = DoubleArray(n - from)
        val r = DoubleArray(n - from)
        for (i in 0 until n) {
            val (a, b) = song(i / rate.toDouble())
            rack.next(a, b)
            if (i >= from) { l[i - from] = rack.left; r[i - from] = rack.right }
        }
        return Heard(l, r)
    }

    private fun tone(hz: Double, k: Double = 0.1): (Double) -> Pair<Double, Double> = { t -> (k * sin(2 * PI * hz * t)).let { it to it } }

    /** how much of one tone is in there */
    private fun DoubleArray.at(hz: Double): Double {
        var a = 0.0
        var b = 0.0
        for (i in indices) {
            val w = 0.5 - 0.5 * cos(2 * PI * i / size)
            a += this[i] * w * cos(2 * PI * hz * i / rate)
            b += this[i] * w * sin(2 * PI * hz * i / rate)
        }
        return hypot(a, b) * 4 / size
    }

    private fun db(k: Double) = 20 * log10(k.coerceAtLeast(1e-12))
    private fun DoubleArray.rms() = sqrt(sumOf { it * it } / size)
    private fun near(want: Double, got: Double, by: Double, what: String = "") = assertTrue("$what: $got, not $want", abs(want - got) <= by)

    @Test fun `deep bass lifts the bottom, leaves the rest, and gives small speakers its overtones`() {
        val full = Effects(bass = 100)
        val gain = { hz: Double -> db(run(full, 1.4, song = tone(hz)).l.at(hz) / 0.1) }
        assertTrue("40 Hz ${gain(40.0)}", gain(40.0) in 4.5..7.5)
        near(0.0, gain(1_000.0), 0.4, "1 kHz")
        near(0.0, gain(6_000.0), 0.1, "6 kHz")
        val low = run(full, 1.4, song = tone(50.0, 0.4)).l
        assertTrue("overtones ${db(low.at(150.0) / 0.4)}", db(low.at(150.0) / 0.4) > -26)
        val half = db(run(Effects(bass = 50), 1.4, song = tone(40.0)).l.at(40.0) / 0.1)
        assertTrue("half the dial is about half of it: $half", half in 2.0..4.3)
    }

    @Test fun `punch is for what starts, a held note stays as it was`() {
        for (hz in listOf(50.0, 220.0, 3_000.0)) {
            val held = run(Effects(punch = 100), 1.4, song = tone(hz, 0.3)).l
            near(0.0, db(held.at(hz) / 0.3), 0.7, "$hz Hz held")
            assertTrue("clean at $hz: ${db(held.at(hz * 3) / held.at(hz))}", db(held.at(hz * 3) / held.at(hz)) < -55)
        }
        // a hit four times a second
        val hits = { t: Double -> (0.35 * sin(2 * PI * 180 * t) * kotlin.math.exp(-(t % 0.25) * 22)).let { it to it } }
        val plain = run(Effects(), 2.0, song = hits).l
        val hard = run(Effects(punch = 100), 2.0, song = hits).l
        val lift = db(hard.maxOf { abs(it) } / plain.maxOf { abs(it) })
        assertTrue("the hit $lift", lift in 1.5..5.0)
        val tail = { x: DoubleArray -> x.indices.filter { (it % 12_000) in 8_600..11_000 }.map { x[it] }.toDoubleArray().rms() }
        near(0.0, db(tail(hard) / tail(plain)), 0.8, "what comes after it")
    }

    @Test fun `air makes a top where there was none`() {
        val heard = run(Effects(air = 100), 1.2, song = tone(7_000.0, 0.05)).l
        assertTrue("an octave up ${db(heard.at(14_000.0) / 0.05)}", db(heard.at(14_000.0) / 0.05) in -20.0..-4.0)
        assertTrue(db(run(Effects(air = 100), 1.2, song = tone(14_000.0, 0.05)).l.at(14_000.0) / 0.05) in 1.0..5.0)
        near(0.0, db(run(Effects(air = 100), 1.2, song = tone(300.0)).l.at(300.0) / 0.1), 0.3, "300 Hz")
        // nothing gets folded down into the song from what's too high for the file
        assertTrue(db(run(Effects(air = 100), 1.2, song = tone(20_000.0, 0.05)).l.at(8_000.0) / 0.05) < -40)
    }

    @Test fun `width spreads the sides, keeps the bass in the middle, and is gone in mono`() {
        val song = { t: Double -> (0.2 * sin(2 * PI * 900 * t) + 0.08 * sin(2 * PI * 1500 * t)) to (0.2 * sin(2 * PI * 900 * t) - 0.08 * sin(2 * PI * 1500 * t)) }
        fun Heard.side() = DoubleArray(l.size) { (l[it] - r[it]) / 2 }
        fun Heard.mid() = DoubleArray(l.size) { (l[it] + r[it]) / 2 }
        val wide = run(Effects(width = 100), 1.4, song = song)
        assertTrue("the sides ${db(wide.side().at(1500.0) / 0.08)}", db(wide.side().at(1500.0) / 0.08) in 4.0..6.5)
        near(-0.9, db(wide.mid().at(900.0) / 0.2), 0.3, "the middle")
        assertTrue("in mono nothing new is left", wide.mid().at(1500.0) < 1e-6)
        val one = run(Effects(width = 100), 1.4, song = tone(900.0, 0.2))
        assertTrue("a mono song gets sides ${db(one.side().rms() / one.mid().rms())}", db(one.side().rms() / one.mid().rms()) in -16.0..-7.0)
        val low = run(Effects(width = 100), 1.4, song = tone(60.0, 0.2))
        assertTrue("its bass doesn't ${db(low.side().rms() / low.mid().rms())}", db(low.side().rms() / low.mid().rms()) < -24)
    }

    @Test fun `a room answers, and falls quiet in a second`() {
        val rack = EffectRack(rate).also { it.turn(Effects(room = 100)) }
        repeat(rate / 2) { rack.next(0.0, 0.0) }
        val out = DoubleArray(rate * 3) { i -> (if (i < 48) 0.8 else 0.0).let { rack.next(it, it) }; rack.left }
        fun part(from: Double, to: Double) = db(out.copyOfRange((from * rate).toInt(), (to * rate).toInt()).rms())
        val early = part(0.05, 0.15)
        assertTrue("it's there $early", early > -52)
        val fell = early - part(0.45, 0.55)
        assertTrue("0.4 s later it's $fell db down", fell in 17.0..45.0)
        assertTrue("and then gone ${part(2.5, 3.0)}", part(2.5, 3.0) < -110)
        // about as loud under a song as a room is
        val noise = Random(4).let { r -> { _: Double -> (r.nextDouble(-0.2, 0.2)).let { it to it } } }
        val dry = Random(4).let { r -> { _: Double -> (r.nextDouble(-0.2, 0.2)).let { it to it } } }
        val wet = run(Effects(room = 100), 2.0, song = noise).l
        val plain = run(Effects(), 2.0, song = dry).l
        val room = DoubleArray(wet.size) { wet[it] - plain[it] }
        assertTrue("the room alone ${db(room.rms() / plain.rms())}", db(room.rms() / plain.rms()) in -13.0..-5.0)
    }

    @Test fun `however far they're turned nothing clips, and nothing goes wild`() {
        val all = Effects(100, 100, 100, 100, 100)
        val r = Random(9)
        for (song in listOf<(Double) -> Pair<Double, Double>>(
            { t -> (if (sin(2 * PI * 55 * t) > 0) 1.0 else -1.0).let { it to -it } },
            { _ -> r.nextDouble(-1.0, 1.0) to r.nextDouble(-1.0, 1.0) },
            { t -> sin(2 * PI * (30 + 9_000 * (t % 1.0)) * t).let { it to it } },
        )) {
            val out = run(all, 2.0, skip = 0.0, song = song)
            val most = max(out.l.maxOf { abs(it) }, out.r.maxOf { abs(it) })
            assertTrue("$most", most <= Limiter.TOP + 1e-9)
        }
        val after = EffectRack(rate).also { it.turn(all) }
        repeat(rate) { after.next(r.nextDouble(-1.0, 1.0), r.nextDouble(-1.0, 1.0)) }
        repeat(rate * 5) { after.next(0.0, 0.0) }
        assertEquals("silence is silent again", 0.0, after.left, 1e-7)
    }

    // ── on a player's sound ─────────────────────────────────────────────────

    private class Deck(var set: Effects, rate: Int = 48_000) {
        val p = EffectProcessor { set }.apply { configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_16BIT)); flush() }
        fun play(song: ShortArray): ShortArray {
            val b = ByteBuffer.allocateDirect(song.size * 2).order(ByteOrder.nativeOrder())
            b.asShortBuffer().put(song)
            p.queueInput(b)
            return ShortArray(song.size).also { p.output.order(ByteOrder.nativeOrder()).asShortBuffer().get(it) }
        }
    }

    private fun song(from: Int, frames: Int) = ShortArray(frames * 2) { i -> (9_000 * sin(2 * PI * 220 * (from + i / 2) / rate)).toInt().toShort() }

    @Test fun `with every dial at zero not one sample changes, before and after`() {
        val deck = Deck(Effects())
        assertArrayEquals(song(0, 4_800), deck.play(song(0, 4_800)))
        deck.set = Effects(width = 60, room = 40)
        assertTrue(!song(0, 9_600).contentEquals(deck.play(song(4_800, 9_600))))
        deck.set = Effects()
        repeat(20) { deck.play(song(it * 4_800, 4_800)) }
        assertArrayEquals(song(0, 4_800), deck.play(song(0, 4_800)))
        // on again: the room is empty, not still ringing from before
        val again = Deck(Effects())
        deck.set = Effects(room = 100)
        again.set = deck.set
        assertArrayEquals(again.play(song(0, 9_600)), deck.play(song(0, 9_600)))
    }

    @Test fun `turning a dial is heard without a click`() {
        val deck = Deck(Effects())
        val all = ArrayList<Short>()
        val turns = listOf(Effects(), Effects(bass = 100), Effects(bass = 100, room = 100), Effects(width = 100, air = 100), Effects(), Effects())
        var at = 0
        for (t in turns) {
            deck.set = t
            repeat(8) { all += deck.play(song(at, 960)).toList(); at += 960 }
        }
        val l = all.filterIndexed { i, _ -> i % 2 == 0 }.map { it.toInt() }
        // a 220 hz tone at most 1.9 times as loud moves this much from one sample to the next
        val step = l.zipWithNext { a, b -> abs(a - b) }.max()
        assertTrue("$step", step < 9_000 * 2 * PI * 220 / rate * 1.9)
    }

    @Test fun `only a stereo song goes through it`() {
        val p = EffectProcessor { Effects(room = 100) }
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, p.configure(AudioProcessor.AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT)))
        assertTrue(!p.isActive)
    }

    @Test fun `it's quick enough for a phone`() {
        val deck = Deck(Effects(100, 100, 100, 100, 100))
        val s = song(0, 4_800)
        repeat(40) { deck.play(s) }
        val from = System.nanoTime()
        repeat(100) { deck.play(s) }
        val ms = (System.nanoTime() - from) / 1e6
        println("ten seconds of sound took $ms ms")
        assertTrue("$ms ms for ten seconds", ms < 1_200)
    }

    @Test fun `a dial stays between 0 and 100`() {
        assertEquals(Effects(room = 100), Effects().with(Effect.ROOM, 170))
        assertEquals(Effects(), Effects(air = 5).with(Effect.AIR, -3))
        assertEquals(Effect.entries.map { 20 }, Effect.entries.map { Effects(20, 20, 20, 20, 20)[it] })
        assertTrue(!Effects().any && Effects(punch = 1).any)
    }

    @Test
    fun balanceTakesFromOneSideAndLeavesTheOther() {
        val song = tone(440.0, 0.3)
        val flat = run(Effects(balance = 1), 1.0, song = song).r.at(440.0)
        val half = run(Effects(balance = -50), 1.0, song = song)
        assertEquals(flat, half.l.at(440.0), 0.002)
        assertEquals(flat / 2, half.r.at(440.0), 0.002)
        val right = run(Effects(balance = 100), 1.0, song = song)
        assertEquals(0.0, right.l.at(440.0), 0.0005)
        assertEquals(flat, right.r.at(440.0), 0.002)
        assertTrue(Effects(balance = -1).any)
    }
}
