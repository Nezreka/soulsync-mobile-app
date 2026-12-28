package net.ssync.player

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

/** two songs that follow each other: their places in the queue, and what the server calls them. [NOBODYS]: it doesn't have one */
data class MixPair(
    val from: String,
    val to: String,
    val fromId: Int,
    val toId: Int,
    /** the server they're from. null: only on this device, the paired one is asked */
    val base: String?,
    /** how far each is turned up or down (SongLevels.kt) */
    val fromDb: Float = 0f,
    val toDb: Float = 0f,
) {
    companion object {
        const val NOBODYS = -1
    }
}

/** "sleep at the end of this song" is on: it plays to its end, and nothing goes over into it */
object SongEnd {
    @Volatile var stops = false
}

/**
 * Gets the sound between the song that plays and the next while there's time,
 * and lays it on the [desk]: the server's when AutoMix is on, and the ordinary
 * fade made here ([PhoneFade]) when it's off or the server has none. Told a few
 * times a second what plays and what's next: that can change up to the last
 * moment.
 */
internal class SongMixer(
    private val desk: MixDesk,
    private val scope: CoroutineScope,
    private val client: (base: String) -> MusicNextClient,
    /** the paired server */
    private val home: suspend () -> String?,
    /** the song that plays goes on by itself from where it is */
    private val again: () -> Unit,
    private val decode: (ByteArray) -> MixDecoder.Sound? = MixDecoder::decode,
    private val away: CoroutineDispatcher = Dispatchers.IO,
    /** the ordinary fade of so many seconds between the two, at the output's rate */
    private val plain: (suspend (pair: MixPair, seconds: Int, rate: Int) -> SongMix?)? = null,
) {
    private data class Ask(val pair: MixPair, val mode: AutoMix, val longest: Int, val fade: Int)

    private var asked: Ask? = null
    private var job: Job? = null

    /**
     * [now] and [next] are the rows of the queue; [pair]: null when nothing may
     * go between them. [fade]: the ordinary one, in seconds. true: the two go
     * over into each other by themselves, no other fade is wanted
     */
    fun watch(now: String, next: String?, pair: MixPair?, mode: AutoMix, longest: Int, leftMs: Long, fade: Int = 0): Boolean {
        val mine = asked?.pair
        if (desk.playing != null && mine != null) {
            // in the second song already, or on the way there
            if (now == mine.to || (now == mine.from && next == mine.to)) return true
            if (now == mine.from) again()
            forget()
            return false
        }
        val want = if (pair == null || (mode == AutoMix.OFF && fade <= 0)) null else Ask(pair, mode, longest, fade)
        if (want != asked) {
            forget()
            if (want == null || leftMs !in LEAST_MS..AHEAD_MS) return false
            asked = want
            job = scope.launch { if (!get(want)) lay(want) }
        }
        val ready = desk.ready
        return ready != null && desk.missed !== ready
    }

    fun forget() {
        job?.cancel()
        job = null
        asked = null
        desk.ready = null
    }

    /** the ordinary fade: also when there's nothing better between these two */
    private suspend fun lay(ask: Ask) {
        if (ask.fade <= 0) return
        val rate = desk.rate.takeIf { it > 0 } ?: return
        plain?.invoke(ask.pair, ask.fade, rate)?.let { desk.ready = it }
    }

    /** the server's. false: it has none for them */
    private suspend fun get(ask: Ask): Boolean {
        if (ask.mode == AutoMix.OFF || ask.pair.fromId == MixPair.NOBODYS) return false
        // more than the server turns a song up: the ordinary fade does it
        if (max(ask.pair.fromDb, ask.pair.toDb) > MOST_DB) return false
        val base = ask.pair.base ?: home() ?: return false
        val server = client(base)
        var silent = 0
        repeat(TRIES) { n ->
            if (n > 0) delay(EVERY_MS)
            when (val said = server.mix(ask.pair.fromId, ask.pair.toId, ask.mode, ask.longest, ask.pair.fromDb, ask.pair.toDb)) {
                is Reply.Refused -> return false
                // no network: that may take longer than there is
                Reply.Unreachable -> if (++silent >= QUIET) return false
                is Reply.Ok -> when (val mix = said.data) {
                    MixAnswer.Making -> Unit
                    is MixAnswer.Nothing -> return false
                    is MixAnswer.Ready -> {
                        val file = server.mixSound(mix.url) ?: return@repeat
                        desk.ready = withContext(away) { prepare(mix.times, file) }
                        return desk.ready != null
                    }
                }
            }
        }
        return false
    }

    private fun prepare(times: MixTimes, file: ByteArray): SongMix? {
        val sound = decode(file) ?: return null
        if (sound.channels != 2 || sound.samples.size < sound.rate) return null
        // the output keeps the rate it has: the first song's
        val rate = desk.rate.takeIf { it > 0 } ?: sound.rate
        if (rate != sound.rate && !Retune.works(sound.rate, 2, rate)) return null
        return SongMix(times, rate, Retune.all(sound.samples, sound.rate, rate))
    }

    companion object {
        /** the server is asked this long before the first song ends */
        const val AHEAD_MS = 90_000L
        /** and not any later: it's a few seconds' work, and it begins before the end */
        const val LEAST_MS = 8_000L
        const val EVERY_MS = 2_000L
        const val TRIES = 30
        /** so often without an answer, and the phone does it alone */
        const val QUIET = 5
        const val MOST_DB = 12f
    }
}
