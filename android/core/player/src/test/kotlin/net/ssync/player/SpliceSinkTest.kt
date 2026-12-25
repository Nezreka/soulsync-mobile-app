package net.ssync.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.OutputForTests
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** two songs and the piece between them, through the splice and a phone's output: what's heard, to the sample */
class SpliceSinkTest {
    private val rate = 44_100

    /** something like music: beats, a bass, a tune. [seconds] of it, two channels */
    private fun music(seed: Long, seconds: Double, hz: Int = rate): ShortArray {
        val r = Random(seed)
        val n = (seconds * hz).toInt()
        val v = DoubleArray(n)
        val beat = 0.31 + r.nextDouble() * 0.2
        var t = r.nextDouble() * 0.2
        while (t < seconds) {
            val f = 60 + r.nextDouble() * 60
            val g = 300 + r.nextDouble() * 900
            val h = 2_000 + r.nextDouble() * 5_000
            val a = (t * hz).toInt()
            for (i in a until minOf(n, a + hz / 2)) {
                val x = (i - a).toDouble() / hz
                v[i] += 0.3 * exp(-9 * x) * sin(2 * PI * f * x) + 0.12 * exp(-5 * x) * sin(2 * PI * g * x) + 0.06 * exp(-30 * x) * sin(2 * PI * h * x)
            }
            t += beat * (0.5 + r.nextInt(2) * 0.5)
        }
        return ShortArray(n * 2) { i -> ((v[i / 2] * (if (i % 2 == 0) 1.0 else 0.8)) * 32_000).toInt().coerceIn(-32768, 32767).toShort() }
    }

    private fun ShortArray.part(from: Int, to: Int) = copyOfRange(from * 2, to * 2)
    private val ShortArray.frames get() = size / 2

    /** as the server makes one: 2 s of the first, a fade, and the second as it is */
    private fun piece(a: ShortArray, b: ShortArray, outS: Double, inS: Double, over: Double = 3.0, tail: Double = 4.0): SongMix {
        val lead = 2.0
        val n = ((lead + over + tail) * rate).toInt()
        val from = (outS * rate).toInt()
        val shift = (inS * rate).toInt() - n
        val sound = ShortArray(n * 2) { k ->
            val i = k / 2
            val w = ((i / rate.toDouble() - lead) / over).coerceIn(0.0, 1.0)
            val one = if (w < 1) a[(from + i) * 2 + k % 2] * (1 - w) else 0.0
            val two = if (w > 0) b[(shift + i) * 2 + k % 2] * w else 0.0
            (one + two).toInt().toShort()
        }
        return SongMix(MixTimes(outS, lead, over, lead + over, inS, lead + over + tail, onBeat = true), rate, sound)
    }

    private class Song(
        /** as its decoder gives it: what it put in front and behind is in there */
        val sound: ShortArray,
        val rate: Int = 44_100,
        val delay: Int = 0,
        val padding: Int = 0,
        val channels: Int = 2,
        /** how far its clock is off (s) */
        val off: Double = 0.0,
        /** its decoder takes this many turns to start */
        val slow: Int = 0,
    ) {
        val frames = sound.size / channels
        val durationUs = frames * 1_000_000L / rate
        val format: Format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_16BIT)
            .setSampleRate(rate).setChannelCount(channels).setEncoderDelay(delay).setEncoderPadding(padding).build()
    }

    /** hands songs over the way the player's renderer does */
    private inner class Player(val songs: List<Song>, holds: Int = 22_050) {
        val desk = MixDesk()
        val out = OutputForTests(holds)
        val sink: AudioSink = SpliceSink(out.sink, desk)
        val offsets = LongArray(songs.size)
        val positions = ArrayList<Long>()
        var song = -1
        private var frame = 0
        private var waits = 0
        private var buffer: ByteBuffer? = null
        private var timeUs = 0L

        init {
            var at = 1_000_000_000L
            songs.forEachIndexed { i, s ->
                offsets[i] = at
                at += s.durationUs
            }
            open(0, 0)
        }

        private fun open(i: Int, from: Int) {
            song = i
            frame = from
            waits = songs[i].slow
            sink.setOutputStreamOffsetUs(offsets[i])
            sink.handleDiscontinuity()
        }

        private var toConfigure = true

        /** ten milliseconds of the player's loop. false: all is over */
        fun turn(): Boolean {
            positions += sink.getCurrentPositionUs(false)
            while (feed()) Unit
            val more = minOf(rate / 100L, (out.heard.lastOrNull()?.sound?.size ?: 0) / 2 - out.played)
            out.played += max(0L, more)
            return !(song == songs.size - 1 && frame >= songs[song].frames && sink.isEnded)
        }

        private fun feed(): Boolean {
            val s = songs[song]
            if (waits > 0) {
                waits--
                return false
            }
            if (buffer == null) {
                if (frame >= s.frames) {
                    if (song == songs.size - 1) {
                        sink.playToEndOfStream()
                        return false
                    }
                    open(song + 1, 0)
                    toConfigure = true
                    return true
                }
                if (toConfigure) {
                    sink.configure(s.format, 0, null)
                    toConfigure = false
                }
                val n = minOf(1152, s.frames - frame)
                buffer = ByteBuffer.allocateDirect(n * 2 * s.channels).order(ByteOrder.nativeOrder()).also { b ->
                    for (k in frame * s.channels until (frame + n) * s.channels) b.putShort(s.sound[k])
                    b.flip()
                }
                timeUs = offsets[song] + frame * 1_000_000L / s.rate + (s.off * 1e6).toLong()
                frame += n
            }
            if (!sink.handleBuffer(buffer!!, timeUs, 1)) return false
            buffer = null
            return true
        }

        fun run(until: () -> Boolean = { false }) {
            var turns = 0
            while (turn() && !until()) check(++turns < 20_000) { "it never ends" }
        }

        /** the player goes somewhere else: everything on its way is thrown out */
        fun seek(i: Int, seconds: Double) {
            sink.flush()
            buffer = null
            if (i != song) {
                open(i, 0)
                toConfigure = true
            }
            frame = (seconds * songs[i].rate).toInt()
        }

        val heard get() = out.heard.last().sound.toShortArray()
        /** where the player is: the song, and the seconds in it */
        fun place(us: Long): Pair<Int, Double> {
            val i = offsets.indexOfLast { it <= us }
            if (i < 0) return -1 to 0.0 // nothing is heard yet
            return i to (us - offsets[i]) / 1e6
        }
    }

    private fun assertSame(want: ShortArray, got: ShortArray) {
        val n = minOf(want.size, got.size)
        for (i in 0 until n) if (want[i] != got[i]) {
            throw AssertionError("another sound from frame ${i / 2} (${i / 2.0 / rate} s): ${want[i]} was wanted, ${got[i]} came. ${want.frames} and ${got.frames} frames")
        }
        assertEquals("frames", want.frames, got.frames)
    }

    private val a = music(1, 20.0)
    private val b = music(2, 18.0)

    private fun whole(m: SongMix, a: ShortArray = this.a, b: ShortArray = this.b) =
        a.part(0, (m.times.outS * rate).toInt()) + m.sound + b.part((m.times.inS * rate).toInt(), b.frames)

    @Test fun `one song goes over into the next, and every sample is there once`() {
        val m = piece(a, b, 11.0, 10.0)
        val p = Player(listOf(Song(a), Song(b)))
        p.desk.ready = m
        p.run()
        assertEquals(1, p.out.heard.size)
        assertEquals(0, p.out.discontinuities)
        assertSame(whole(m), p.heard)
        assertNull(p.desk.ready)
        assertNull(p.desk.playing)
        assertNull(p.desk.missed)
    }

    @Test fun `the clock runs on in the first song, is in the second from the middle, and ends where that one is`() {
        val m = piece(a, b, 11.0, 10.0)
        val p = Player(listOf(Song(a), Song(b)))
        p.desk.ready = m
        p.run()
        val known = p.positions.filter { it > 0 }
        known.zipWithNext { x, y -> assertTrue("the clock went back", y >= x) }
        // ten milliseconds of sound between two looks: by the frame that's heard
        known.drop(1).forEachIndexed { i, us ->
            val heardS = (i + 1) * 0.01
            val (song, at) = p.place(us)
            if (heardS < 14.45) {
                assertEquals(0, song)
                assertEquals(heardS, at, 0.012)
            } else if (heardS in 14.55..23.0) {
                assertEquals(1, song)
                // 9 s of the piece from 11 s in, and it ends at 10 s
                assertEquals(heardS - 20.0 + 10.0, at, 0.012)
            }
        }
    }

    @Test fun `what an mp3 has in front and behind isn't heard at the joins, nor missed`() {
        val r = Random(5)
        fun mp3(s: ShortArray, delay: Int, padding: Int) =
            Song(ShortArray(delay * 2) { r.nextInt(900).toShort() } + s + ShortArray(padding * 2) { r.nextInt(900).toShort() }, delay = delay, padding = padding)
        val m = piece(a, b, 11.0, 10.0)
        for ((one, two) in listOf(1105 to 1152, 2112 to 0, 0 to 700)) {
            val p = Player(listOf(mp3(a, one, two), mp3(b, 576, 1300)))
            p.desk.ready = m
            p.run()
            assertEquals(1, p.out.heard.size)
            val got = p.heard
            // the last song's filling is only known to be that when another one comes
            assertSame(whole(m), got.part(0, got.frames - 1300))
        }
    }

    @Test fun `clocks that are off don't matter`() {
        val m = piece(a, b, 11.0, 10.0)
        for (off in listOf(0.06, -0.06)) {
            val p = Player(listOf(Song(a, off = off), Song(b, off = -off)))
            p.desk.ready = m
            p.run()
            assertSame(whole(m), p.heard)
        }
    }

    @Test fun `a song that isn't what the piece was made of is left alone`() {
        val m = piece(music(7, 20.0), b, 11.0, 10.0)
        val p = Player(listOf(Song(a), Song(b)))
        p.desk.ready = m
        p.run()
        assertTrue(p.desk.missed === m)
        assertSame(a + b, p.heard)
    }

    @Test fun `a piece that comes too late is known to be missed`() {
        val m = piece(a, b, 11.0, 10.0)
        val p = Player(listOf(Song(a), Song(b)))
        p.run { p.positions.last() > p.offsets[0] + 12_900_000L }
        p.desk.ready = m
        p.run()
        assertTrue(p.desk.missed === m)
        assertSame(a + b, p.heard)
        // and one that comes while there's still some of the first song alone is not
        val q = Player(listOf(Song(a), Song(b)))
        q.run { q.positions.last() > q.offsets[0] + 11_300_000L }
        q.desk.ready = m
        q.run()
        assertSame(whole(m), q.heard)
    }

    @Test fun `the second song's decoder may take its time`() {
        val m = piece(a, b, 11.0, 10.0)
        val p = Player(listOf(Song(a), Song(b, slow = 250)))
        p.desk.ready = m
        p.run()
        assertEquals(0, p.out.discontinuities)
        assertSame(whole(m), p.heard)
        // so late that the piece has to wait at its middle: nothing is lost
        val q = Player(listOf(Song(a), Song(b, slow = 700)))
        q.desk.ready = m
        q.run()
        assertSame(whole(m), q.heard)
    }

    @Test fun `silence at the joins goes by the clock`() {
        val x = a.copyOf()
        x.fill(0, (10.9 * rate).toInt() * 2, (13.2 * rate).toInt() * 2)
        val y = b.copyOf()
        y.fill(0, (9.5 * rate).toInt() * 2, (10.4 * rate).toInt() * 2)
        val m = piece(x, y, 11.0, 10.0)
        val p = Player(listOf(Song(x), Song(y)))
        p.desk.ready = m
        p.run()
        assertEquals(1, p.out.heard.size)
        val want = whole(m, x, y)
        assertEquals(want.frames.toDouble(), p.heard.frames.toDouble(), 3.0)
        assertNull(p.desk.missed)
    }

    @Test fun `going back in the first song while it goes over plays the song, and then goes over again`() {
        val m = piece(a, b, 11.0, 10.0)
        val p = Player(listOf(Song(a), Song(b)))
        p.desk.ready = m
        p.run { p.desk.playing != null && p.positions.last() > p.offsets[0] + 13_000_000L }
        assertEquals(0, p.place(p.positions.last()).first)
        p.seek(0, 5.0)
        assertNull(p.desk.playing)
        assertTrue(p.desk.ready === m)
        p.run()
        assertEquals(2, p.out.heard.size)
        assertSame(a.part(5 * rate, 11 * rate) + m.sound + b.part(10 * rate, b.frames), p.heard)
    }

    @Test fun `moving in the second song while it goes over plays that song as it is`() {
        val m = piece(a, b, 11.0, 10.0)
        val p = Player(listOf(Song(a, delay = 0, padding = 900), Song(b)))
        p.desk.ready = m
        p.run { p.place(p.positions.last()).let { it.first == 1 && it.second > 6 } }
        assertNotNull(p.desk.playing)
        p.seek(1, 3.0)
        assertNull(p.desk.ready)
        p.run()
        assertSame(b.part(3 * rate, b.frames), p.heard)
        assertEquals(1, p.place(p.positions.last()).first)
    }

    /** how far two sounds are apart, against how loud they are (dB) */
    private fun apart(want: ShortArray, got: ShortArray): Double {
        var d = 0.0
        var s = 1.0
        for (i in 0 until minOf(want.size, got.size)) {
            d += (want[i] - got[i]).toDouble().let { it * it }
            s += want[i].toDouble().let { it * it }
        }
        return 20 * kotlin.math.log10(sqrt(d / s) + 1e-9)
    }

    @Test fun `a song at another rate goes on at the first one's, without a gap`() {
        // the same music written at two rates
        val b48 = music(2, 18.0, 48_000)
        val b44 = Retune.all(b48, 48_000, rate)
        val m = piece(a, b44, 11.0, 10.0)
        val c = music(3, 14.0)
        val p = Player(listOf(Song(a), Song(b48, rate = 48_000), Song(c)))
        p.desk.ready = m
        p.run { p.song == 1 && p.desk.playing == null }
        assertEquals("the piece that comes next is made for what comes out", rate, p.desk.rate)
        // and that one goes over into a third at the first one's rate
        val n = piece(b44, c, 12.5, 9.5)
        p.desk.ready = n
        p.run()
        assertEquals(1, p.out.heard.size)
        val want = a.part(0, 11 * rate) + m.sound + b44.part(10 * rate, (12.5 * rate).toInt()) + n.sound + c.part((9.5 * rate).toInt(), c.frames)
        assertEquals(want.frames.toDouble(), p.heard.frames.toDouble(), 2.0)
        assertTrue("${apart(want, p.heard)} dB", apart(want, p.heard) < -60)
    }

    @Test fun `one channel or a rate too odd`() {
        val one = ShortArray(b.frames) { b[it * 2] }
        val two = ShortArray(b.size) { b[it / 2 * 2] }
        val m = piece(a, two, 11.0, 10.0)
        val p = Player(listOf(Song(a), Song(one, channels = 1)))
        p.desk.ready = m
        p.run()
        assertEquals(1, p.out.heard.size)
        assertTrue("${apart(whole(m, b = two), p.heard)} dB", apart(whole(m, b = two), p.heard) < -50)
        // 44101: there it's opened anew, after the piece and at the right place
        val q = Player(listOf(Song(a), Song(b, rate = 44_101)))
        q.desk.ready = piece(a, b, 11.0, 10.0)
        q.run()
        assertEquals(listOf(44_100, 44_101), q.out.heard.map { it.rate })
        assertEquals(20 * rate, q.out.heard[0].sound.size / 2)
        assertEquals(8.0 * rate, q.out.heard[1].sound.size / 2.0, 1152.0)
    }

    @Test fun `without a piece nothing is touched`() {
        val p = Player(listOf(Song(a), Song(b)))
        p.run()
        assertSame(a + b, p.heard)
        assertEquals(1, p.out.heard.size)
    }

    @Test fun `an output with little room`() {
        val m = piece(a, b, 11.0, 10.0)
        val p = Player(listOf(Song(a), Song(b)), holds = 900)
        p.desk.ready = m
        p.run()
        assertSame(whole(m), p.heard)
    }
}

class SameSoundTest {
    private fun bass(from: Int, n: Int) = FloatArray(n) { i ->
        val t = (from + i) / 44_100.0
        // slow and smooth, and never the same twice
        (0.4 * sin(2 * PI * (70 * t + 3 * t * t)) + 0.2 * sin(2 * PI * (111 * t - 2 * t * t))).toFloat()
    }

    @Test fun `to the frame, also where the frames beside it are nearly the same`() {
        for (off in listOf(0, 1, 2, 37, -1, -3, -940, 4_000)) {
            assertEquals(10_000 + off, SameSound.find(bass(0, 40_000), bass(10_000 + off, 8_192), 10_000, 4_410))
        }
        val r = Random(4)
        val rich = bass(0, 40_000).also { for (i in it.indices) it[i] += (r.nextFloat() - 0.5f) * 0.3f }
        assertEquals(14_000, SameSound.find(rich, rich.copyOfRange(14_000, 22_192), 10_000, 4_410))
        assertEquals("too far", SameSound.NOWHERE, SameSound.find(rich, rich.copyOfRange(15_000, 23_192), 10_000, 4_410))
    }

    @Test fun `a loop that repeats itself is taken where the clock says`() {
        val loop = bass(0, 2_000).also { l -> for (i in 0 until 200) l[1_800 + i] = l[1_800 + i] * (200 - i) / 200 + l[i] * i / 200 }
        val sound = FloatArray(40_000) { loop[it % 2_000] }
        assertEquals(12_300, SameSound.find(sound, sound.copyOfRange(300, 8_492), 12_420, 4_410))
    }

    @Test fun `silence and other music`() {
        assertEquals(SameSound.SILENT, SameSound.find(bass(0, 40_000), FloatArray(8_192), 10_000, 4_410))
        assertEquals(SameSound.NOWHERE, SameSound.find(FloatArray(40_000), bass(0, 8_192), 10_000, 4_410))
        assertEquals("nothing to look in", SameSound.NOWHERE, SameSound.find(bass(0, 5_000), bass(0, 8_192), 0, 4_410))
    }
}

class RetuneTest {
    private fun ShortArray.part(from: Int, to: Int) = copyOfRange(from * 2, to * 2)
    private val ShortArray.frames get() = size / 2

    private fun tone(hz: Double, rate: Int, frames: Int) =
        ShortArray(frames * 2) { i -> (sin(2 * PI * hz * (i / 2) / rate) * 20_000).toInt().toShort() }

    private fun off(want: ShortArray, got: ShortArray, skip: Int): Double {
        var most = 0
        for (i in skip * 2 until minOf(want.size, got.size) - skip * 2) most = max(most, abs(want[i] - got[i]))
        return most / 20_000.0
    }

    @Test fun `a tone stays that tone, where it was`() {
        for ((from, to) in listOf(48_000 to 44_100, 44_100 to 48_000, 96_000 to 44_100, 48_000 to 96_000, 22_050 to 44_100, 88_200 to 48_000)) {
            for (hz in listOf(100.0, 1_000.0, 9_000.0)) {
                val got = Retune.all(tone(hz, from, from), from, to)
                assertEquals(to, got.size / 2)
                val d = off(tone(hz, to, to), got, 100)
                assertTrue("$hz Hz from $from to $to: $d", d < 0.002)
            }
        }
    }

    @Test fun `what the new rate can't hold is gone`() {
        val got = Retune.all(tone(23_500.0, 96_000, 96_000), 96_000, 44_100)
        // but for the click where a tone begins and ends
        val inside = got.part(200, got.frames - 200)
        assertTrue("${inside.maxOf { abs(it.toInt()) }}", inside.maxOf { abs(it.toInt()) } < 20)
    }

    @Test fun `in parts it's the same as at once`() {
        val sound = tone(700.0, 48_000, 20_000)
        val whole = Retune.all(sound, 48_000, 44_100)
        val r = Retune(48_000, 2, 44_100)
        val out = ArrayList<Short>()
        var i = 0
        for (n in generateSequence(1) { (it * 7 + 3) % 900 + 1 }) {
            val to = minOf(20_000, i + n)
            val b = ByteBuffer.allocateDirect((to - i) * 4).order(ByteOrder.nativeOrder())
            for (k in i * 2 until to * 2) b.putShort(sound[k])
            b.flip()
            r.turn(b).let { o -> while (o.hasRemaining()) out += o.short }
            i = to
            if (i == 20_000) break
        }
        assertTrue(out.size > whole.size - 100)
        for (k in out.indices) if (k < whole.size) assertEquals(whole[k], out[k])
    }
}
