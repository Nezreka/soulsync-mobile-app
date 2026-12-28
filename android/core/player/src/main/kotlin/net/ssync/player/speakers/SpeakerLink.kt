package net.ssync.player.speakers

import java.io.IOException
import kotlin.concurrent.thread

/** what a try to get a speaker to listen came to */
internal sealed interface Opened {
    data class Yes(val wire: Wire) : Opened
    data class No(val why: String) : Opened
}

/**
 * one speaker that listens to one [mix]: keeps the sound going out in time,
 * gets it to listen, and gets it back when it stops by itself. no android in
 * here. every call that asks the speaker something waits for the answer.
 */
internal class SpeakerLink(
    val speaker: Speaker,
    val mix: SoundMix,
    private val server: SoundServer,
    private val remote: SpeakerRemote = SpeakerRemote(speaker),
    private val now: () -> Long = System::nanoTime,
) {
    @Volatile private var closed = false
    private var turn = 0
    private var address = ""
    private var lost = 0

    /** how far the speaker is behind the phone */
    @Volatile var lagMs: Long = USUAL_LAG_MS
        private set

    private val pump = thread(name = "speaker-pump", isDaemon = true) {
        val pace = SoundPace(mix.rate)
        try {
            while (!closed) {
                val frames = pace.due(now(), mix.ahead())
                if (frames > 0) server.send(mix.take(frames))
                Thread.sleep(10)
            }
        } catch (_: InterruptedException) {
            // closed while it slept
        }
    }

    /** [first]: the way that worked the last time */
    fun open(first: Wire?): Opened {
        val order = Wire.order(remote.sink())
        var why = "${speaker.name} doesn't answer"
        for (wire in listOfNotNull(first) + (order - setOfNotNull(first))) {
            if (closed) break
            try {
                if (begin(wire)) return Opened.Yes(wire)
                why = "${speaker.name} doesn't take the sound from this phone"
            } catch (no: SpeakerSaysNo) {
                why = "${speaker.name} said no (${no.code})"
            } catch (_: IOException) {
                // gone from the network: another way of sending it won't help
                return Opened.No("${speaker.name} doesn't answer")
            }
        }
        return Opened.No(why)
    }

    private fun begin(wire: Wire): Boolean {
        server.wire = wire
        address = server.address(++turn)
        remote.play(address, wire, mix.rate, "SoulSync")
        // it plays when it keeps reading. one that only had a look is gone in a moment
        val start = now()
        while (!closed && now() - start < 9_000_000_000) {
            Thread.sleep(150)
            if (!server.heard || server.sent < mix.rate * HOLDS_MS / 1000) continue
            // some hold a lot before the first sound. as long as it reads on, it will
            if (remote.state().let { it == null || it == "PLAYING" } || now() - start > 7_000_000_000) return true
        }
        return false
    }

    /** it was paused or stopped at the speaker itself, and waits */
    @Volatile var resting = false
        private set

    enum class Look { HERE, /** paused at the speaker */ RESTS, /** and played again there */ WAKES, /** somebody else's, or not there any more */ GONE }

    /** asked now and then */
    fun look(): Look {
        val state = remote.state()
        val paused = state == "PAUSED_PLAYBACK"
        if (server.heard && !paused) {
            lost = 0
            if (resting) return if (state == "PLAYING") Look.WAKES else Look.HERE
            behind()
            return Look.HERE
        }
        // no answer at all: the wi-fi may be back in a moment
        if (state == null) return if (++lost > 4) Look.GONE else Look.HERE
        val plays = remote.plays()
        if (!plays.isNullOrEmpty() && plays != address) return Look.GONE
        if (resting) return Look.HERE
        // it lets go by itself when a wav is as long as it can count, or while it still means to play.
        // else somebody pressed a button on it, and it doesn't start over their head
        val itself = state == "PLAYING" || state == "TRANSITIONING" || server.sent * 4 > LONG_WAV
        if (paused || !itself) {
            resting = true
            return Look.RESTS
        }
        if (++lost > 1) try {
            if (begin(server.wire)) lost = 0
        } catch (_: IOException) {
        }
        return if (lost > 4) Look.GONE else Look.HERE
    }

    /** it rested, now it's wanted again */
    fun again(): Boolean = try {
        resting = false
        begin(server.wire)
    } catch (_: IOException) {
        false
    }

    /** it counts in whole seconds, so this is right to half of one at first and gets better by looking often */
    private fun behind() {
        val at = remote.position() ?: return
        if (at <= 0) return
        val made = server.made * 1000 / mix.rate
        val seen = (made - at * 1000L - 500 + SoundMix.MARGIN_MS).takeIf { it in 0..15_000 } ?: return
        lagMs = if (lagMs == USUAL_LAG_MS) seen else (lagMs * 3 + seen) / 4
    }

    /** stop trying */
    fun giveUp() {
        closed = true
    }

    fun close(stop: Boolean) {
        closed = true
        // a last word, so it's silent at once and not when its buffer is empty
        if (stop) try {
            remote.stop()
        } catch (_: IOException) {
        }
        server.close()
        pump.interrupt()
    }

    companion object {
        /** what most of them hold before they play */
        const val USUAL_LAG_MS = 1200L
        const val HOLDS_MS = 900
        /** a sonos has had enough of a wav at 2 GB, others at 4 */
        const val LONG_WAV = 1_900_000_000L
    }
}
