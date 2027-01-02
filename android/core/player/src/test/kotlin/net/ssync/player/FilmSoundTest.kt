package net.ssync.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** what a film's sound goes through. the numbers to reach are what the server's converter makes of the same sound */
class FilmShaperTest {
    private var shape = FilmShape()

    private fun boost(channels: Int, rate: Int = RATE) = VolumeBoost(FilmShaper { shape }) { 1f }.apply {
        configure(AudioProcessor.AudioFormat(rate, channels, C.ENCODING_PCM_16BIT))
        flush()
    }

    private fun amp(db: Double) = 10.0.pow(db / 20) * sqrt(2.0)

    /** [seconds] of sound, a speaker at a time: [at] is the sample of speaker c at t */
    private fun sound(channels: Int, seconds: Double, at: (c: Int, t: Double) -> Double) =
        ShortArray((seconds * RATE).toInt() * channels) { i -> Math.round(at(i % channels, (i / channels) / RATE.toDouble()) * 32767).coerceIn(-32768, 32767).toInt().toShort() }

    private fun VolumeBoost.run(sound: ShortArray, channels: Int, before: (Int) -> Unit = {}): ShortArray {
        val out = ArrayList<Short>(sound.size)
        fun take() = getOutput().let { b -> while (b.remaining() >= 2) out += b.short }
        for (i in sound.indices step 1024 * channels) {
            before(i / channels)
            val b = ByteBuffer.allocateDirect(1024 * channels * 2).order(ByteOrder.nativeOrder())
            for (k in i until minOf(i + 1024 * channels, sound.size)) b.putShort(sound[k])
            b.flip()
            queueInput(b)
            take()
        }
        queueEndOfStream()
        take()
        assertEquals("nothing is lost or added", sound.size, out.size)
        return out.toShortArray()
    }

    private fun ShortArray.db(channels: Int, c: Int, from: Double, to: Double): Double {
        var sum = 0.0
        var n = 0
        for (f in (from * RATE).toInt() until (to * RATE).toInt()) {
            val x = this[f * channels + c] / 32767.0
            sum += x * x
            n++
        }
        return 10 * log10(sum / n + 1e-12)
    }

    private fun tone(hz: Double, t: Double) = sin(2 * PI * hz * t)

    @Test fun `quiet comes up and loud comes down as much as on the server`() {
        val server = mapOf(
            Even.ON to listOf(-60 to -50.0, -46 to -36.0, -40 to -30.55, -34 to -26.42, -28 to -23.62, -20 to -20.95, -10 to -17.61, -4 to -15.61),
            Even.NIGHT to listOf(-60 to -48.0, -46 to -34.72, -40 to -31.03, -34 to -28.94, -28 to -27.74, -20 to -26.14, -10 to -24.14, -4 to -22.94),
        )
        for ((even, levels) in server) for ((into, want) in levels) {
            shape = FilmShape(even)
            val out = boost(2).run(sound(2, 1.5) { _, t -> amp(into.toDouble()) * tone(1000.0, t) }, 2)
            assertEquals("$even at $into", want, out.db(2, 0, 1.2, 1.5), 0.3)
        }
    }

    @Test fun `a film's level is in its sound, before loud scenes are held down`() {
        for (channels in listOf(2, 6)) {
            shape = FilmShape(level = -7f)
            val alone = boost(channels).run(sound(channels, 0.5) { _, t -> amp(-30.0) * tone(1000.0, t) }, channels)
            for (c in 0 until channels) assertEquals("$channels speakers, $c", -37.0, alone.db(channels, c, 0.2, 0.5), 0.1)
        }
        // 18 dB up, and it's as loud as one that was there from the start
        shape = FilmShape(Even.ON, level = 18f)
        val out = boost(2).run(sound(2, 1.5) { _, t -> amp(-46.0) * tone(1000.0, t) }, 2)
        assertEquals(-23.62, out.db(2, 0, 1.2, 1.5), 0.3)
    }

    @Test fun `from on to night in the middle of a bang there's no louder moment`() {
        val out = boost(2).run(sound(2, 2.0) { _, t -> amp(-8.0) * tone(1000.0, t) }, 2) { frame -> shape = FilmShape(if (frame < RATE) Even.ON else Even.NIGHT) }
        val before = out.db(2, 0, 0.8, 1.0)
        for (ms in 0 until 100 step 5) assertTrue("$ms ms after", out.db(2, 0, 1 + ms / 1000.0, 1.005 + ms / 1000.0) <= before + 0.5)
    }

    @Test fun `and as soon, and back up as slowly`() {
        shape = FilmShape(Even.ON)
        val out = boost(2).run(sound(2, 3.6) { _, t -> amp(if (t in 1.0..2.0) -8.0 else -40.0) * tone(1000.0, t) }, 2)
        for ((ms, want) in listOf(20 to -16.18, 50 to -16.84, 200 to -16.93)) assertEquals("$ms ms into the bang", want, out.db(2, 0, 1 + ms / 1000.0, 1.005 + ms / 1000.0), 0.5)
        for ((ms, want) in listOf(50 to -47.57, 200 to -43.23, 500 to -34.76, 1500 to -30.55)) assertEquals("$ms ms after it", want, out.db(2, 0, 2 + ms / 1000.0, 2.005 + ms / 1000.0), 0.5)
    }

    @Test fun `clear voices in stereo lift speech and take the deep end down`() {
        shape = FilmShape(voices = true)
        // in both speakers, then only in one: what the server makes of it
        for ((hz, both, own, other) in listOf(listOf(60.0, -5.91, -9.01, -16.37), listOf(500.0, 0.37, -2.73, -10.09), listOf(2200.0, 4.0, 0.9, -6.46), listOf(12000.0, 0.2, -2.9, -10.26))) {
            val two = boost(2).run(sound(2, 0.6) { _, t -> amp(-30.0) * tone(hz, t) }, 2)
            assertEquals("$hz", both, two.db(2, 1, 0.3, 0.6) + 30, 0.15)
            val one = boost(2).run(sound(2, 0.6) { c, t -> if (c == 0) amp(-30.0) * tone(hz, t) else 0.0 }, 2)
            assertEquals("$hz on its side", own, one.db(2, 0, 0.3, 0.6) + 30, 0.15)
            assertEquals("$hz on the other", other, one.db(2, 1, 0.3, 0.6) + 30, 0.15)
        }
    }

    @Test fun `clear voices in surround lift the speaker they have, in every layout that has one`() {
        shape = FilmShape(voices = true)
        for (channels in listOf(3, 5, 6, 8)) {
            val out = boost(channels).run(sound(channels, 0.5) { _, t -> amp(-30.0) * tone(1000.0, t) }, channels)
            for (c in 0 until channels) assertEquals("$channels speakers, $c", if (c == 2) -28.0 else -34.0, out.db(channels, c, 0.2, 0.5), 0.1)
        }
        // four are two in front and two in the back: there's no speaker for voices, and none is taken for it
        val four = sound(4, 0.3) { c, t -> amp(-30.0 - c) * tone(1000.0, t) }
        assertEquals(-32.0, boost(4).run(four, 4).db(4, 2, 0.1, 0.3), 0.1)
    }

    @Test fun `one loud speaker takes all of them down with it`() {
        shape = FilmShape(Even.ON)
        val out = boost(6).run(sound(6, 1.5) { c, t -> if (c == 3) amp(-8.0) * tone(50.0, t) * (if (t > 0.7) 1 else 0) else amp(-50.0) * tone(1000.0, t) }, 6)
        val before = out.db(6, 2, 0.4, 0.6)
        assertEquals(-40.0, before, 0.2)
        for (c in listOf(0, 2, 5)) assertEquals("$c", before - 19, out.db(6, c, 1.2, 1.5), 1.0)
    }

    @Test fun `nothing goes over full scale, on six speakers or added up on two`() {
        for (shapes in listOf(FilmShape(level = 10f), FilmShape(Even.ON, level = 10f), FilmShape(Even.NIGHT, voices = true))) {
            shape = shapes
            val out = boost(6).run(sound(6, 1.0) { _, t -> if (t < 0.3) 0.001 * tone(440.0, t) else 0.9 * tone(440.0, t) }, 6)
            var most = 0.0
            for (f in 0 until out.size / 6) {
                val x = { c: Int -> out[f * 6 + c] / 32767.0 }
                most = maxOf(most, abs(x(0) + 0.707 * x(2) + 0.707 * x(4)), abs(x(1) + 0.707 * x(2) + 0.707 * x(5)))
            }
            assertTrue("$shapes $most", most <= 1.001)
        }
    }

    @Test fun `off, every sample is the film's own`() {
        for (channels in listOf(1, 2, 6)) {
            val film = sound(channels, 0.4) { c, t -> tone(300.0 + 100 * c, t) }
            assertArrayEquals(film, boost(channels).run(film, channels))
        }
    }

    @Test fun `switched while it plays there's no click, and off again it's the film's own sound`() {
        val film = sound(2, 3.0) { _, t -> amp(-30.0) * tone(200.0, t) }
        var on = false
        val out = boost(2).run(film, 2) { frame -> shape = if (frame in RATE until 2 * RATE) FilmShape(Even.ON, voices = true).also { on = true } else FilmShape() }
        assertTrue(on)
        // from one sample to the next a tone of 200 hz can't do more than this
        val most = (1 until out.size / 2).maxOf { abs(out[it * 2] - out[it * 2 - 2]) }
        val louder = (RATE + RATE / 2 until 2 * RATE - 100).maxOf { abs(out[it * 2] - out[it * 2 - 2]) }
        assertTrue("$most, and $louder in the middle", most <= louder * 1.35)
        for (i in (2.5 * RATE).toInt() * 2 until out.size) assertEquals(film[i], out[i])
    }

    private companion object {
        const val RATE = 48_000
    }
}

class FilmSoundTest {
    private val prefs = SongLevelBookTest.Kept()
    private val volume = PlayerVolume({ null }, {})
    private var out = SoundOut()
    private fun sound() = FilmSound(prefs, volume) { out }
    private val quiet = FilmLoudness(-30f, -2f, 0)

    @Test fun `evened out a film goes where the rules expect it`() {
        val rules = LevelRules(target = -14f)
        assertEquals(6f, FilmRules.level(quiet, Even.ON, levels = false, rules, track = 0), 0f)
        assertEquals("the same at night", 6f, FilmRules.level(quiet, Even.NIGHT, true, rules, 0), 0f)
        assertEquals("a very quiet one only so far", 10f, FilmRules.level(FilmLoudness(-50f), Even.ON, false, rules, 0), 0f)
        assertEquals(-8f, FilmRules.level(FilmLoudness(-16f), Even.ON, false, rules, 0), 0f)
        assertEquals("nobody measured it", 0f, FilmRules.level(null, Even.ON, true, rules, 0), 0f)
        assertEquals("nobody measured the dub", 0f, FilmRules.level(quiet, Even.ON, true, rules, 1), 0f)
    }

    @Test fun `levelled only, it plays under the listener's music and its peaks stay whole`() {
        val rules = LevelRules(target = -18f)
        assertEquals(0f, FilmRules.level(quiet, Even.OFF, levels = false, rules, 0), 0f)
        assertEquals(2f, FilmRules.level(quiet, Even.OFF, true, rules, 0), 0f)
        assertEquals(7f, FilmRules.level(quiet, Even.OFF, true, rules.copy(preventClipping = false), 0), 0f)
        assertEquals("no peak known: never up", 0f, FilmRules.level(FilmLoudness(-30f), Even.OFF, true, rules, 0), 0f)
        assertEquals(-9f, FilmRules.level(FilmLoudness(-14f), Even.OFF, true, rules, 0), 0f)
    }

    @Test fun `it's on until somebody picks something, and that's kept on this screen`() {
        assertEquals(FilmShape(Even.ON), sound().shape)
        assertFalse(sound().picked.value)
        sound().pickVoices(true)
        assertFalse("voices are another choice", sound().picked.value)
        sound().pickVoices(false)
        sound().pickEven(Even.OFF)
        assertEquals("off stays off", FilmShape(), sound().shape)
        assertTrue(sound().picked.value)
        sound().pickEven(Even.NIGHT)
        sound().pickVoices(true)
        assertEquals(FilmShape(Even.NIGHT, voices = true), sound().shape)
        assertEquals("and a tv it's cast to hears it too", CastSound("night", voices = true, level = false), sound().forCast())
        prefs.map["film_even"] = "louder"
        assertEquals("junk is off", Even.OFF, sound().even.value)
    }

    @Test fun `a receiver keeps its dolby until something is done to the sound, and a level alone isn't enough`() {
        val s = sound().apply { pickEven(Even.OFF) }
        FilmSound.write(prefs, PlayerSettings(videoLoudness = true))
        s.starts(quiet, knows = true)
        assertTrue(s.shape.level != 0f)
        assertFalse(volume.shaped.value)
        s.pickVoices(true)
        assertTrue(volume.shaped.value)
        s.pickVoices(false)
        s.pickEven(Even.ON)
        assertTrue(volume.shaped.value)
    }

    @Test fun `on by itself it takes a tv's dolby, and leaves a receiver and atmos alone`() {
        val s = sound().apply { newFilm() }
        // a tv says it takes dolby too, with only its own speakers
        assertTrue(volume.evenedByItself)
        assertTrue("and that's never a reason for the server to convert", volume.asItIs)
        s.starts(quiet, knows = true, atmos = true)
        assertTrue("atmos on a tv that has none", volume.evenedByItself)
        out = SoundOut(atmos = true)
        s.newFilm()
        assertTrue("plain dolby on one that has it", volume.evenedByItself)
        s.starts(quiet, knows = true, atmos = true)
        assertFalse(volume.evenedByItself)
        assertEquals("sound that is unpacked anyway is evened out", Even.ON, s.shape.even)
        out = SoundOut(trueHd = true)
        s.newFilm()
        assertFalse("a receiver", volume.evenedByItself)
        s.pickEven(Even.ON)
        assertTrue("picked, it's for the receiver too", volume.shaped.value)
        assertFalse(volume.evenedByItself)
    }

    @Test fun `a tv it's cast to only gets what somebody picked`() {
        assertEquals(CastSound("", voices = false, level = false), sound().forCast())
        sound().pickEven(Even.ON)
        assertEquals("on", sound().forCast().even)
    }

    @Test fun `voices are brought up once, by the server when it converts`() {
        val s = sound().apply { pickEven(Even.OFF); pickVoices(true); starts(quiet, knows = true) }
        assertTrue("the file as it is", s.shape.voices)
        assertTrue(s.askConverter())
        assertFalse(s.shape.voices)
        assertTrue(s.converted)
        s.pickVoices(false)
        assertFalse("asked again after the switch", s.askConverter())
        s.pickVoices(true)
        s.playsTheFile()
        assertTrue(s.shape.voices)
        // one from before this can't
        s.starts(quiet, knows = false)
        assertFalse(s.askConverter())
        assertTrue(s.shape.voices)
    }

    @Test fun `another film is not moved by the last one's level, another track isn't either`() {
        val s = sound().apply { pickEven(Even.ON); starts(quiet, true) }
        assertEquals(6f, s.shape.level, 0f)
        s.playsTrack(1)
        assertEquals(0f, s.shape.level, 0f)
        s.playsTrack(0)
        assertEquals(6f, s.shape.level, 0f)
        s.newFilm()
        assertEquals(0f, s.shape.level, 0f)
    }

    @Test fun `it says what it does, and when a receiver has the last word`() {
        for (even in Even.entries) assertTrue(FilmRules.note(even, untouched = false).isNotBlank())
        assertTrue("receiver" in FilmRules.note(Even.ON, untouched = true))
        assertFalse("receiver" in FilmRules.note(Even.OFF, untouched = true))
    }
}
