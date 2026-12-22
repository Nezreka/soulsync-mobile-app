package net.ssync.app.player

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import net.ssync.player.GuideScheduleChannel
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/**
 * The guide scheduled on the server (GET /api/player/guide/schedule,
 * core/player/guide): the web guide's own schedule, the same on every
 * screen. When it's here and fresh, [buildDesktopParityChannels] hands it
 * out instead of building and scheduling every channel on this device; a
 * server from before the route (or one that can't answer) leaves the guide
 * to be built here exactly as before.
 *
 * One wide window is fetched (an hour back, twelve on), so browsing a few
 * hours either way reads the same lineup. A music channel keeps its tracks
 * in airing order: cut to the asked window and merged into the grid's
 * blocks, and its pool is those tracks, so a tune plays on in that order.
 */
internal object ServerGuide {
    private const val FRESH_MS = 5 * 60_000L
    private const val PAGE = 250
    private const val BACK_SEC = 3_600L
    private const val AHEAD_SEC = 12L * 3_600L

    private class Held(
        val base: String,
        val fromSec: Long,
        val toSec: Long,
        val atMs: Long,
        val channels: List<EpgChannel>,
    )

    @Volatile private var held: Held? = null
    // a base whose server has no such route (an older one): not asked again this run
    @Volatile private var unsupportedBase: String? = null
    // bumped by forget(): a load begun for the profile before a switch is dropped
    @Volatile private var generation = 0
    private val lock = Mutex()

    /** the server's channels for [ws, we), or null: build them here */
    fun channelsFor(base: String, ws: Long, we: Long): List<EpgChannel>? {
        val h = held ?: return null
        if (h.base != base || System.currentTimeMillis() - h.atMs > FRESH_MS) return null
        if (ws < h.fromSec || we > h.toSec) return null
        return h.channels.map { c ->
            val inWindow = c.programs.filter { it.endEpochSec > ws && it.startEpochSec < we }
            if (c.isMusic) {
                c.copy(programs = mergeMusicBlocks(c.name, c.blurb, inWindow), musicPool = inWindow.map(::trackPoolItem))
            } else {
                c.copy(programs = inWindow)
            }
        }
    }

    fun forget() {
        generation++
        held = null
    }

    /** fetch (or keep) the server's schedule around now; false: build here */
    suspend fun load(
        api: PlayerApiClient,
        nowSec: Long = System.currentTimeMillis() / 1000L,
        /** a channel was just saved: the first page asks the server to build the guide again */
        refresh: Boolean = false,
    ): Boolean {
        val base = api.baseUrl
        if (unsupportedBase == base) return false
        val gen = generation
        lock.withLock {
            val ws = guideWindowStartSec(nowSec)
            held?.let { h ->
                if (h.base == base && System.currentTimeMillis() - h.atMs < FRESH_MS &&
                    ws - BACK_SEC >= h.fromSec && ws + 4 * 3_600L <= h.toSec
                ) return true
            }
            val fromSec = ws - BACK_SEC
            val toSec = ws + AHEAD_SEC
            val out = ArrayList<EpgChannel>()
            var offset = 0
            var waits = 0
            var busy = 0
            while (true) {
                val answer = when (val r = api.fetchGuideSchedule(
                    fromSec * 1000L, toSec * 1000L, offset, PAGE, refresh = refresh && offset == 0,
                )) {
                    is MusicApiResult.Success -> r.data
                    is MusicApiResult.Error -> {
                        if (r.message.contains("HTTP 503") && busy < 3) {
                            // the server's request watchdog turning calls away
                            // for a moment: ask again (a guide it can't build
                            // answers 500, and we build here)
                            delay(1_500L * ++busy)
                            continue
                        }
                        if (r.message.contains("HTTP 404")) unsupportedBase = base
                        return false
                    }
                    MusicApiResult.DeviceRevoked -> return false
                }
                if (answer.building) {
                    // the day's first schedule is still being made
                    if (++waits > 30) return false
                    delay(2_000L)
                    continue
                }
                val baseS = answer.baseS?.toLongOrNull() ?: return false
                answer.channels.forEach { out += toEpg(it, baseS) { a -> api.artwork.resolve(a) } }
                offset += answer.channels.size
                if (answer.channels.isEmpty() || offset >= answer.total) break
            }
            if (gen != generation) return false
            held = Held(base, fromSec, toSec, System.currentTimeMillis(), out)
            return true
        }
    }

    /**
     * one channel's programs on the server's clock from [fromSec] to [toSec]
     * (what's airing at [fromSec] included), or null: the server can't say
     * (an older one, a guide still being built, offline). a guide channel
     * moves on by this, so every device airs the same thing at the same
     * minute and a channel never runs out of queue
     */
    suspend fun channelPrograms(api: PlayerApiClient, channelId: String, fromSec: Long, toSec: Long): List<EpgProgram>? {
        if (unsupportedBase == api.baseUrl) return null
        val answer = (api.fetchGuideSchedule(fromSec * 1000L, toSec * 1000L, 0, 1, listOf(channelId)) as? MusicApiResult.Success)?.data
            ?: return null
        if (answer.building) return null
        val baseS = answer.baseS?.toLongOrNull() ?: return null
        val ch = answer.channels.firstOrNull { it.id == channelId } ?: return null
        return toEpg(ch, baseS) { a -> api.artwork.resolve(a) }.programs.sortedBy { it.startEpochSec }
    }

    private fun kindOf(kind: String): ChannelKind = when (kind) {
        "season" -> ChannelKind.SEASON
        "network" -> ChannelKind.NETWORK
        "pick" -> ChannelKind.PICK
        "server" -> ChannelKind.SERVER
        "rule" -> ChannelKind.RULE
        "type" -> ChannelKind.TYPE
        "genre" -> ChannelKind.GENRE
        "studio" -> ChannelKind.STUDIO
        "collection" -> ChannelKind.COLLECTION
        "decade" -> ChannelKind.DECADE
        "kids" -> ChannelKind.KIDS
        "playlist" -> ChannelKind.PLAYLIST
        "vibe" -> ChannelKind.VIBE
        "music" -> ChannelKind.MUSIC
        else -> ChannelKind.TYPE
    }

    private fun cell(row: JsonArray, i: Int): String? =
        row.getOrNull(i)?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull

    /** a channel of the server's schedule (or of home's favorites, the same
     *  shape) as the guide draws one; [resolveArt] makes a server path a url */
    internal fun toEpg(c: GuideScheduleChannel, baseS: Long, resolveArt: (String) -> String?): EpgChannel {
        val programs = c.programs.mapNotNull { row ->
            if (row.size < 7) return@mapNotNull null
            val start = row[0].jsonPrimitive.longOrNull ?: return@mapNotNull null
            val end = row[1].jsonPrimitive.longOrNull ?: return@mapNotNull null
            EpgProgram(
                itemType = cell(row, 2).orEmpty(),
                itemId = cell(row, 3).orEmpty(),
                detailId = row.getOrNull(4)?.takeUnless { it is JsonNull }?.jsonPrimitive?.intOrNull,
                title = cell(row, 5).orEmpty(),
                subtitle = cell(row, 6).orEmpty(),
                artworkUrl = cell(row, 7)?.let(resolveArt),
                startEpochSec = baseS + start,
                endEpochSec = baseS + end,
                premiere = cell(row, 8) == "1",
            )
        }
        return EpgChannel(
            id = c.id,
            number = c.number,
            name = c.name,
            kind = kindOf(c.kind),
            blurb = c.blurb,
            isMusic = c.music,
            mosaicArt = c.art.mapNotNull(resolveArt),
            programs = programs,
        )
    }

    private fun trackPoolItem(p: EpgProgram): PoolItem = PoolItem(
        key = "track:${p.itemId}",
        itemType = "track",
        itemId = p.itemId,
        detailId = p.detailId,
        title = p.title,
        subtitle = p.subtitle,
        seconds = (p.endEpochSec - p.startEpochSec).toInt(),
        posterUrl = p.artworkUrl,
        backdropUrl = p.artworkUrl,
    )
}

/** a music channel's run as the grid shows it: blocks of at least half an hour
 *  (scheduleMusicBlocks' merge, the web's mergeIntoBlocks + blockArtists) */
internal fun mergeMusicBlocks(channelName: String, blurb: String, raw: List<EpgProgram>): List<EpgProgram> {
    if (raw.isEmpty()) return emptyList()
    val minSec = 1800L
    val blocks = mutableListOf<MutableList<EpgProgram>>()
    for (p in raw) {
        val current = blocks.lastOrNull()
        if (current == null || current.last().endEpochSec != p.startEpochSec ||
            (current.last().endEpochSec - current.first().startEpochSec) >= minSec
        ) {
            blocks.add(mutableListOf(p))
        } else {
            current.add(p)
        }
    }
    return blocks.map { items ->
        val lead = items.first()
        val artists = items.mapNotNull { it.subtitle.trim().takeIf { s -> s.isNotEmpty() } }.distinct()
        val sub = when {
            artists.isEmpty() -> blurb
            artists.size <= 2 -> artists.joinToString(", ")
            else -> "${artists.take(2).joinToString(", ")} and ${artists.size - 2} more"
        }
        EpgProgram(
            itemType = "track",
            itemId = lead.itemId,
            detailId = lead.detailId,
            title = channelName,
            subtitle = sub,
            artworkUrl = lead.artworkUrl,
            startEpochSec = lead.startEpochSec,
            endEpochSec = items.last().endEpochSec,
        )
    }
}
