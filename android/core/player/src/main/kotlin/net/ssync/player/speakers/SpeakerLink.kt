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

    /** asked now and then. false: the speaker is somebody else's now, or gone */
    fun look(): Boolean {
        if (server.heard) {
            lost = 0
            behind()
            return true
        }
        // it may only be between two requests
        if (++lost < 2) return true
        val plays = remote.plays()
        if (plays != null && plays.isNotEmpty() && plays != address) return false
        if (lost > 4) return false
        // a wav ends after 4 GB, a sonos has had enough at 2: on with a new one
        return try {
            begin(server.wire).also { if (it) lost = 0 } || lost <= 4
        } catch (_: IOException) {
            true
        }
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
    }
}
