package net.ssync.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Puts the piece between two songs into the sound itself: the first song's
 * samples, then the piece's, then the second song's, on one output that never
 * stops. Two players started by the clock are never closer than some ten
 * milliseconds, and that's heard as an echo or a hole.
 *
 * The piece begins as the first song and ends as the second, sample for sample,
 * so both joins are found by listening ([SameSound]): what a decoder adds at the
 * front, or a seek gets wrong, doesn't matter.
 *
 * The player knows nothing of it. It hands over the first song to its end and
 * the second from its start, faster than they're heard: what the piece has in
 * their place is dropped here. The times the sound goes on with make its clock
 * run on in the first song until the middle, and in the second from there.
 *
 * Everything but [MixDesk] is touched by the playback thread only.
 */
@OptIn(UnstableApi::class)
class SpliceSink(sink: AudioSink, private val desk: MixDesk) : ForwardingAudioSink(sink) {

    /** what still has to go out, in this order */
    private sealed interface Step
    private class Sound(val bytes: ByteBuffer, val timeUs: Long, var fresh: Boolean = false) : Step
    private class Setup(val format: Format) : Step

    private val steps = ArrayDeque<Step>()

    /** what the player set up last, and what the output is set up for: not the same during a mix */
    private var asked: Format? = null
    private var mapped = false
    private var output: Format? = null

    /** the player's time of this song's start */
    private var startUs = 0L

    /** the second song at the output's rate, when its own is another */
    private var retune: Retune? = null

    /** the player's buffer that isn't all taken yet, and what goes out for it */
    private var given: ByteBuffer? = null
    private var going: ByteBuffer = EMPTY

    // listening to the first song
    private var heardFor: SongMix? = null
    private var heard = FloatArray(0)
    private var heardCount = 0
    private var heardAt = 0.0
    private var onlySilence = true
    /** the frame of the piece that comes after what went out last */
    private var joinAt = -1

    // the piece
    private var mix: SongMix? = null
    private var at = 0
    /** the first join is made: until then the first song's next samples are waited for */
    private var joined = false
    private var turned = false

    // the second song, while the piece plays
    private var second = false
    private var secondUs = 0L
    /** it's known how its sound gets to the output's rate */
    private var tuned = false
    private var early = ShortArray(0)
    private var earlyCount = 0
    private var earlyAt = 0.0
    /** the frame of [early] that comes after the piece's last. -1: not found yet */
    private var goesOn = -1
    private var closing = false
    /** it has to be set up anew, with a gap: five channels, or a rate too odd */
    private var foreign = false

    /** what went wrong where the player doesn't expect it */
    private var broken: Exception? = null

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        asked = inputFormat
        mapped = outputChannels != null
        if (mix != null) return // the piece plays on in the first song's
        retune = null
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
        output = inputFormat
        desk.rate = inputFormat.sampleRate.coerceAtLeast(0)
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
        if (mix != null && !second) {
            second = true
            secondUs = outputStreamOffsetUs
        } else if (mix == null) {
            startUs = outputStreamOffsetUs
            forgetHeard()
        }
    }

    override fun handleDiscontinuity() {
        // the piece's own times go on
        if (mix == null) super.handleDiscontinuity()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        broken?.let { broken = null; throw it }
        return if (mix == null) song(buffer, presentationTimeUs, encodedAccessUnitCount)
        else between(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    // ── a song ──

    private fun song(buffer: ByteBuffer, timeUs: Long, count: Int): Boolean {
        if (given !== buffer) {
            given = buffer
            going = retune?.turn(buffer) ?: buffer
            listen(going, timeUs)
        }
        if (going.hasRemaining() && !super.handleBuffer(going, timeUs, count)) return false
        given = null
        going = EMPTY
        if (joinAt >= 0) begin()
        return true
    }

    /** where in the piece is the first song now? it's asked in the part that has only that one */
    private fun listen(sound: ByteBuffer, timeUs: Long) {
        val mix = desk.ready
        if (mix == null) return forgetHeard()
        if (heardFor !== mix) {
            forgetHeard()
            heardFor = mix
        }
        if (desk.missed === mix) return
        val frames = sound.remaining() / 4
        val from = (timeUs - startUs) / 1e6
        val to = from + frames / mix.rate.toDouble()
        if (to < mix.times.outS + REACH_S) return
        if (from > mix.times.outS + mix.times.leadS - REACH_S - LAST_S || !fits(mix)) {
            // nothing but silence: the clock will do, nobody hears where it goes over
            if (onlySilence && heardAt > 0 && SameSound.silent(heard.copyOf(heardCount)) && fits(mix)) {
                joinAt = ((to - mix.times.outS) * mix.rate).roundToInt()
            } else {
                desk.missed = mix
            }
            return
        }
        if (heard.isEmpty()) heard = FloatArray(EAR)
        if (heardCount == 0) heardAt = from
        val shorts = sound.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer()
        val take = min(frames, EAR - heardCount)
        for (i in 0 until take) heard[heardCount++] = (shorts.get(i * 2) + shorts.get(i * 2 + 1)) / 65536f
        if (heardCount < EAR) return

        val reach = (REACH_S * mix.rate).toInt()
        val near = ((heardAt - mix.times.outS) * mix.rate).roundToInt()
        val base = max(0, near - reach)
        val place = SameSound.find(mix.mono(base, near + EAR + reach), heard, near - base, reach)
        // what's left of this buffer goes out as well
        if (place >= 0) joinAt = base + place + EAR + (frames - take)
        else if (place == SameSound.NOWHERE) onlySilence = false
        heardCount = 0
    }

    private fun fits(mix: SongMix): Boolean {
        val f = output ?: return false
        return f.pcmEncoding == C.ENCODING_PCM_16BIT && f.channelCount == 2 && f.sampleRate == mix.rate && !mapped
    }

    private fun forgetHeard() {
        heardFor = null
        heardCount = 0
        heardAt = 0.0
        onlySilence = true
        joinAt = -1
    }

    // ── the piece ──

    private fun begin() {
        val m = heardFor ?: return forgetHeard()
        mix = m
        at = joinAt
        forgetHeard()
        joined = false
        turned = false
        second = false
        tuned = false
        closing = false
        foreign = false
        goesOn = -1
        earlyCount = 0
        // an mp3 says how much of its end is filling, and the output holds that
        // much back to drop it when the next song is set up. here it's music: one
        // frame is let go in its place, and nothing is held back after that
        val f = output
        if (f != null && f.encoderPadding > 0) {
            steps += Sound(cut(m, at, at + 1), timeOf(m, at), fresh = true)
            steps += Setup(f.buildUpon().setEncoderDelay(0).setEncoderPadding(0).build())
        }
        desk.playing = m
    }

    private fun between(buffer: ByteBuffer, timeUs: Long, count: Int): Boolean {
        val m = mix ?: return song(buffer, timeUs, count)
        // what's dropped here is quickly gone: the whole rest of a song is
        if (!second) {
            // the rest of the first song: the piece has it. the first of it is the join
            if (!joined) join(m, buffer)
            pump(m)
            return true
        }
        if (!joined) joined = true
        if (goesOn < 0 && !foreign) {
            take(m, buffer, timeUs)
            pump(m)
            return true
        }
        if (foreign && !closing && (timeUs - secondUs) / 1e6 < m.times.inS) {
            pump(m)
            return true
        }
        // the second song goes on when the piece is through
        if (!pump(m)) return false
        if (!closing) {
            closing = true
            close(m)
            if (!pump(m)) return false
        }
        leave(m)
        return song(buffer, timeUs, count)
    }

    /** the first song's samples run into the piece's: the same, but for a song at another rate */
    private fun join(m: SongMix, buffer: ByteBuffer) {
        val sound = retune?.turn(buffer) ?: buffer
        val theirs = sound.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer()
        val n = min(min(theirs.remaining() / 2, CROSS), m.turn - at)
        joined = true
        if (n <= 0) return
        val out = room(n)
        for (i in 0 until n) {
            val w = (i + 1f) / (n + 1)
            for (c in 0..1) out.putShort(over(theirs.get(i * 2 + c), m.sound[(at + i) * 2 + c], w))
        }
        out.flip()
        steps += Sound(out, timeOf(m, at), fresh = true)
        at += n
    }

    /** hands on what there is, until the output is full. true: the whole piece is out */
    private fun pump(m: SongMix): Boolean {
        while (true) {
            val step = steps.firstOrNull() ?: next(m) ?: return at >= m.frames
            when (step) {
                is Setup -> {
                    super.configure(step.format, 0, null)
                    output = step.format
                }
                is Sound -> {
                    if (step.fresh) {
                        super.handleDiscontinuity()
                        step.fresh = false
                    }
                    if (!super.handleBuffer(step.bytes, step.timeUs, 1)) return false
                }
            }
            steps.removeFirst()
        }
    }

    private fun next(m: SongMix): Step? {
        if (!joined || at >= m.frames) return null
        // the second song isn't there yet: its clock can't run
        if (at >= m.turn && !second) return null
        val fresh = at >= m.turn && !turned
        if (fresh) turned = true
        val to = min(at + CHUNK, if (at < m.turn) m.turn else m.frames)
        return Sound(cut(m, at, to), timeOf(m, at), fresh).also {
            at = to
            steps += it
        }
    }

    /** a part of the piece. its last frames run into the second song's, or out when there'll be a gap */
    private fun cut(m: SongMix, from: Int, to: Int): ByteBuffer {
        val out = room(to - from)
        val cross = m.frames - CROSS
        for (i in from until to) {
            val theirs = (goesOn + i - m.frames) * 2
            for (c in 0..1) {
                val own = m.sound[i * 2 + c]
                val into = when {
                    i < cross -> own
                    foreign -> 0
                    goesOn >= 0 && theirs >= 0 -> early[theirs + c]
                    else -> own
                }
                out.putShort(over(own, into, (i - cross + 1f) / (CROSS + 1)))
            }
        }
        out.flip()
        return out
    }

    private fun timeOf(m: SongMix, frame: Int): Long {
        val s = if (turned) m.times.inS - (m.frames - frame) / m.rate.toDouble() else m.times.outS + frame / m.rate.toDouble()
        return (if (turned) secondUs else startUs) + (s * 1e6).toLong()
    }

    // ── the second song ──

    /** its samples around the place the piece ends in it, and which is the one after */
    private fun take(m: SongMix, buffer: ByteBuffer, timeUs: Long) {
        val f = asked ?: return
        if (!tuned) {
            tuned = true
            val plain = f.pcmEncoding == C.ENCODING_PCM_16BIT && !mapped
            retune = when {
                plain && f.channelCount == 2 && f.sampleRate == m.rate -> null
                plain && Retune.works(f.sampleRate, f.channelCount, m.rate) -> Retune(f.sampleRate, f.channelCount, m.rate)
                else -> {
                    foreign = true
                    return
                }
            }
        }
        val sound = retune?.turn(buffer) ?: buffer
        val frames = sound.remaining() / 4
        val from = (timeUs - secondUs) / 1e6
        if (from + frames / m.rate.toDouble() < m.times.inS - REACH_S - EAR / m.rate.toDouble()) return
        if (earlyCount == 0) earlyAt = from
        if (early.size < (earlyCount + frames) * 2) early = early.copyOf((earlyCount + frames) * 2 + EAR * 4)
        sound.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer().get(early, earlyCount * 2, frames * 2)
        earlyCount += frames

        val reach = (REACH_S * m.rate).toInt()
        val near = ((m.times.inS - earlyAt) * m.rate).roundToInt()
        if (earlyCount < near + reach) return
        val lately = FloatArray(earlyCount) { (early[it * 2] + early[it * 2 + 1]) / 65536f }
        val place = SameSound.find(lately, m.mono(m.frames - EAR, m.frames), near - EAR, reach)
        goesOn = (if (place >= 0) place + EAR else near).coerceIn(0, earlyCount)
    }

    /** the piece is out: the output is the second song's now */
    private fun close(m: SongMix) {
        val f = asked
        // what its decoder put in front is behind us already
        if (f != null && retune == null) steps += Setup(f.buildUpon().setEncoderDelay(0).build())
        if (goesOn in 0 until earlyCount) {
            val rest = room(earlyCount - goesOn)
            for (i in goesOn * 2 until earlyCount * 2) rest.putShort(early[i])
            rest.flip()
            steps += Sound(rest, secondUs + (m.times.inS * 1e6).toLong(), fresh = true)
        }
    }

    private fun leave(m: SongMix) {
        startUs = secondUs
        if (desk.ready === m) desk.ready = null
        drop()
        desk.rate = output?.sampleRate ?: 0
    }

    private fun drop() {
        mix = null
        steps.clear()
        early = ShortArray(0)
        earlyCount = 0
        goesOn = -1
        desk.playing = null
    }

    // ── the rest of what the player asks ──

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        // asked all the time, also while the next song's decoder is being set up
        val m = mix
        if (m != null && broken == null) {
            try {
                pump(m)
            } catch (e: Exception) {
                broken = e
            }
        }
        return super.getCurrentPositionUs(sourceEnded)
    }

    override fun playToEndOfStream() {
        val m = mix
        if (m == null || (second && pump(m))) return super.playToEndOfStream()
        pump(m)
    }

    override fun isEnded(): Boolean = mix == null && super.isEnded()

    override fun flush() {
        val m = mix
        val f = asked
        // from here on it's one song again, as it is. a later start has nothing in front to drop
        if (f != null && (m != null || retune != null)) {
            super.configure(f.buildUpon().setEncoderDelay(0).build(), 0, null)
            output = f
            desk.rate = f.sampleRate.coerceAtLeast(0)
        }
        super.flush()
        if (m != null) {
            if (second) startUs = secondUs
            if (turned && desk.ready === m) desk.ready = null
            drop()
        }
        retune = null
        given = null
        going = EMPTY
        broken = null
        desk.missed = null
        forgetHeard()
    }

    override fun reset() {
        forget()
        super.reset()
    }

    override fun release() {
        forget()
        super.release()
    }

    private fun forget() {
        drop()
        retune = null
        given = null
        going = EMPTY
        broken = null
        asked = null
        output = null
        desk.rate = 0
        forgetHeard()
    }

    private companion object {
        val EMPTY: ByteBuffer = ByteBuffer.allocateDirect(0)

        /** what's compared: a fifth of a second */
        const val EAR = 8192
        /** how far a clock may be off (s) */
        const val REACH_S = 0.1
        /** there has to be this much left of the first song alone (s) */
        const val LAST_S = 0.35
        /** one sound runs into the other over this many frames */
        const val CROSS = 441
        /** the piece goes out in parts of this many frames */
        const val CHUNK = 2048

        fun room(frames: Int): ByteBuffer = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())

        fun over(a: Short, b: Short, w: Float): Short = Math.round(a + (b - a) * w).toShort()
    }
}
