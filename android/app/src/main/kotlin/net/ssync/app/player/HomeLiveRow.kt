package net.ssync.app.player

import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/**
 * Home's On Live TV right now (layout id "live-guide"), and the channels a
 * phone's Premieres tonight names, out of the guide the server scheduled
 * (GET /api/player/guide/schedule): a page of channels with what's on them.
 *
 * Home used to build the whole guide for this on the device: every channel,
 * its pool and its days, again for each new catalogue, and a build already
 * running went on beside the next one. With 9,000 films and 3,500 shows a few
 * of those beside a video that was loading filled the 192 MB a Shield gives
 * an app: it froze, and closed (Dec 22). Only a server that has no such route
 * still gets it built here ([Answer.BuildHere]), one at a time ([GuideBuilds]).
 */
internal object HomeLiveRow {
    const val CARDS = 12
    /** the cards stay on what's airing: asked again this often */
    const val EVERY_MS = 120_000L
    /** after a "not now" */
    const val AGAIN_MS = 30_000L
    /** first in the row, in this order; the guide's own first channels after them */
    val FIRST = listOf("type-movies", "type-tv", "pick-top", "pick-comfort", "pick-new", "pick-late")

    private const val AHEAD_SEC = 6L * 3_600L
    private const val PAGE = 30
    private const val NAMES_PAGE = 40
    private const val BUILD_WAITS = 15

    sealed interface Answer {
        class Row(val cards: List<HomeLiveHighlight>) : Answer
        /** an older server without the route, or one that can't make a guide: it's built on this device */
        data object BuildHere : Answer
        /** busy, offline, or still making the day's first guide: what's shown stays */
        data object NotNow : Answer
    }

    /** the row's channels, for the tune's channel surfing and its queue refill */
    @Volatile var latest: List<EpgChannel> = emptyList()
        private set

    /** the server says it has no guide to give (a 503 or no answer is only "not now") */
    fun noGuideThere(message: String): Boolean = message.contains("HTTP 404") || message.contains("HTTP 500")

    /** [FIRST] as they come there, then the guide's own order: no music, nothing without programs */
    fun choose(first: List<EpgChannel>, guide: List<EpgChannel>): List<EpgChannel> =
        (FIRST.mapNotNull { id -> first.firstOrNull { it.id == id } } + guide)
            .distinctBy { it.id }
            .filter { !it.isMusic && it.programs.isNotEmpty() }
            .take(CARDS)

    private class Got(val channels: List<EpgChannel>?, val why: Answer = Answer.NotNow)

    private suspend fun ask(api: PlayerApiClient, fromSec: Long, toSec: Long, limit: Int, ids: List<String>): Got {
        var waits = 0
        while (true) {
            val answer = when (val r = api.fetchGuideSchedule(fromSec * 1000L, toSec * 1000L, 0, limit, ids)) {
                is MusicApiResult.Success -> r.data
                is MusicApiResult.Error ->
                    return Got(null, if (noGuideThere(r.message)) Answer.BuildHere else Answer.NotNow)
                MusicApiResult.DeviceRevoked -> return Got(null)
            }
            if (answer.building) {
                if (++waits > BUILD_WAITS) return Got(null)
                delay(2_000L)
                continue
            }
            val baseS = answer.baseS?.toLongOrNull() ?: return Got(null, Answer.BuildHere)
            // off the main thread: it's a few thousand programs. one that can't be read is no answer
            return Got(
                withContext(Dispatchers.Default) {
                    runCatching {
                        answer.channels.map { ServerGuide.toEpg(it, baseS) { a -> api.artwork.resolve(a) } }
                    }.getOrNull()
                },
            )
        }
    }

    suspend fun load(api: PlayerApiClient, nowSec: Long = System.currentTimeMillis() / 1000L): Answer {
        val first = ask(api, nowSec, nowSec + AHEAD_SEC, FIRST.size, FIRST)
        val firsts = first.channels ?: return first.why
        val page = ask(api, nowSec, nowSec + AHEAD_SEC, PAGE, emptyList())
        val chosen = choose(firsts, page.channels ?: return page.why)
        latest = chosen
        return Answer.Row(
            HomeFavoriteChannels.highlights(chosen, System.currentTimeMillis() / 1000L) { ch ->
                { coord -> tuneRowChannel(ch, api, coord) { latest } }
            },
        )
    }

    /** these channels by id, for their numbers and names; null: the server can't say ([load]'s BuildHere) */
    suspend fun named(api: PlayerApiClient, ids: List<String>, nowSec: Long): Map<String, EpgChannel>? {
        val out = HashMap<String, EpgChannel>()
        for (some in ids.distinct().chunked(NAMES_PAGE)) {
            val got = ask(api, nowSec, nowSec + 60L, some.size, some)
            val channels = got.channels ?: if (got.why === Answer.BuildHere) return null else return out
            channels.associateByTo(out) { it.id }
        }
        return out
    }
}

/**
 * A guide built on this device (a server with no guide route): one at a time,
 * off the main thread, and stopped as soon as nobody waits for it. Home asks
 * again for every new catalogue, and each build holds a pool of the whole
 * library while it runs.
 */
internal object GuideBuilds {
    private val lock = Mutex()

    /** [build] calls the check it's given now and then: it throws once the build isn't wanted any more */
    suspend fun <T> one(build: (stillWanted: () -> Unit) -> T): T = lock.withLock {
        withContext(Dispatchers.Default) {
            val context = coroutineContext
            build { context.ensureActive() }
        }
    }
}
