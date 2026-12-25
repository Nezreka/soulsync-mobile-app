package net.ssync.player

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

/** two songs that follow each other: their places in the queue, and what the server calls them */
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
)

/** "sleep at the end of this song" is on: it plays to its end, and nothing goes over into it */
object SongEnd {
    @Volatile var stops = false
}

/**
 * Gets the sound between the song that plays and the next while there's time,
 * and lays it on the [desk]. Told a few times a second what plays and what's
 * next: that can change up to the last moment.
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
) {
    private data class Ask(val pair: MixPair, val mode: AutoMix, val longest: Int)

    private var asked: Ask? = null
    private var job: Job? = null

    /**
     * [now] and [next] are the rows of the queue; [pair]: null when nothing may
     * go between them. true: the two go over into each other by themselves, no
     * other fade is wanted
     */
    fun watch(now: String, next: String?, pair: MixPair?, mode: AutoMix, longest: Int, leftMs: Long): Boolean {
        val mine = asked?.pair
        if (desk.playing != null && mine != null) {
            // in the second song already, or on the way there
            if (now == mine.to || (now == mine.from && next == mine.to)) return true
            if (now == mine.from) again()
            forget()
            return false
        }
        val want = if (pair == null || mode == AutoMix.OFF) null else Ask(pair, mode, longest)
        if (want != asked) {
            forget()
            if (want == null || leftMs !in LEAST_MS..AHEAD_MS) return false
            asked = want
            job = scope.launch { get(want) }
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

    private suspend fun get(ask: Ask) {
        // more than the server turns a song up: the ordinary fade does it
        if (max(ask.pair.fromDb, ask.pair.toDb) > MOST_DB) return
        val base = ask.pair.base ?: home() ?: return
        val server = client(base)
        repeat(TRIES) { n ->
            if (n > 0) delay(EVERY_MS)
            when (val said = server.mix(ask.pair.fromId, ask.pair.toId, ask.mode, ask.longest, ask.pair.fromDb, ask.pair.toDb)) {
                is Reply.Refused -> return
                Reply.Unreachable -> Unit
                is Reply.Ok -> when (val mix = said.data) {
                    MixAnswer.Making -> Unit
                    is MixAnswer.Nothing -> return
                    is MixAnswer.Ready -> {
                        val file = server.mixSound(mix.url) ?: return@repeat
                        desk.ready = withContext(away) { prepare(mix.times, file) }
                        return
                    }
                }
            }
        }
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
        const val MOST_DB = 12f
    }
}
