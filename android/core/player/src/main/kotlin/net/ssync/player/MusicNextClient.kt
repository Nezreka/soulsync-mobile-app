package net.ssync.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** an answer that keeps the server's no apart from no answer: a 404 is how an
 *  older server says it doesn't know a route, a 403 that this device or
 *  profile may not use it */
sealed interface Reply<out T> {
    data class Ok<T>(val data: T) : Reply<T>
    data class Refused(val code: Int, val error: String = "") : Reply<Nothing>
    data object Unreachable : Reply<Nothing>
}

fun <T> Reply<T>.orNull(): T? = (this as? Reply.Ok<T>)?.data

/** what a radio can start from, besides a song */
enum class RadioSet(val path: String) { ALBUM("album"), ARTIST("artist"), PLAYLIST("playlist") }

/**
 * a shuffle over more songs than a queue holds, and where it goes on. the
 * server hands them out a batch at a time, each once; [after] null: every song
 * had its turn, a new round is next
 */
data class ShuffleSpot(
    /** the songs it goes through, as the songs list filters them (search, letter, artist ...) */
    val view: Map<String, String>,
    val seed: String,
    val after: String?,
)

data class ShuffleBatch(val songs: List<LibSong>, val spot: ShuffleSpot)

/**
 * what plays next, asked of the server: radios (api/player.py music radio
 * routes), a sonic adventure, and a shuffle that never repeats. it takes any
 * call factory, so the playback service asks over the client it streams on.
 */
class MusicNextClient(baseUrl: String, private val http: Call.Factory) {
    private val base = baseUrl.trimEnd('/')

    /**
     * the songs that sound like [trackId], or its artist's while the analysis
     * hasn't reached it. [recent]: the songs heard last, newest first, so a
     * long radio drifts. [exclude]: songs it already had
     */
    suspend fun radio(
        trackId: Int,
        recent: List<Int> = emptyList(),
        exclude: List<Int> = emptyList(),
        count: Int = RADIO_SONGS,
    ): Reply<TrackRadio> = get("/api/player/music/radio/$trackId" + radioQuery(count, recent, exclude), ::parseRadio)

    /** a radio from a whole album, artist or playlist. its seed is the song that opens it */
    suspend fun radio(set: RadioSet, id: Int, count: Int = RADIO_SONGS): Reply<TrackRadio> =
        get("/api/player/music/radio/${set.path}/$id" + radioQuery(count, emptyList(), emptyList()), ::parseRadio)

    /**
     * a path of [steps] songs from [fromId] to [toId], each the nearest to that
     * point of the way. [avoid]: songs of earlier tries, for another way there
     */
    suspend fun adventure(fromId: Int, toId: Int, steps: Int = 12, avoid: List<Int> = emptyList()): Reply<SonicAdventure> =
        get(
            "/api/player/music/adventure?from=$fromId&to=$toId&steps=$steps" +
                if (avoid.isEmpty()) "" else "&avoid=" + avoid.takeLast(MOST_AVOIDED).joinToString(","),
            ::parseAdventure,
        )

    /**
     * the first songs of a shuffle over everything [view] matches. null: a
     * server that only knows the short shuffle, which would ignore the filters
     */
    suspend fun startShuffle(view: Map<String, String> = emptyMap(), count: Int = SHUFFLE_FIRST): Reply<ShuffleBatch?> =
        batch(view, seed = "", after = "0", count = count)

    /** the songs after those. an empty batch: there are none at all any more */
    suspend fun moreShuffled(spot: ShuffleSpot, count: Int = SHUFFLE_MORE): Reply<ShuffleBatch?> {
        val after = spot.after ?: return batch(spot.view, seed = "", after = "0", count = count)
        val next = batch(spot.view, spot.seed, after, count)
        // the round had ended on the last song it gave
        if (next is Reply.Ok && next.data?.songs?.isEmpty() == true) return batch(spot.view, seed = "", after = "0", count = count)
        return next
    }

    private suspend fun batch(view: Map<String, String>, seed: String, after: String, count: Int): Reply<ShuffleBatch?> {
        val query = buildString {
            append("?count=").append(count).append("&after=").append(seg(after))
            if (seed.isNotEmpty()) append("&seed=").append(seg(seed))
            view.forEach { (k, v) -> if (v.isNotBlank()) append('&').append(k).append('=').append(seg(v)) }
        }
        return get("/api/library/v2/songs/shuffle$query") { parseShuffle(it, view) }
    }

    private fun radioQuery(count: Int, recent: List<Int>, exclude: List<Int>) = buildString {
        append("?count=").append(count)
        if (recent.isNotEmpty()) append("&recent=").append(recent.take(MOST_RECENT).joinToString(","))
        if (exclude.isNotEmpty()) append("&exclude=").append(exclude.takeLast(MOST_EXCLUDED).joinToString(","))
    }

    /**
     * [songs] in an order that flows, starting from [seed] (api/media_analysis.py).
     * the ones the analysis hasn't reached may be missing
     */
    suspend fun flow(songs: List<Int>, seed: Int?): Reply<List<Int>> = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("track_ids", JsonArray(songs.map(::JsonPrimitive)))
            if (seed != null) put("seed_track_id", JsonPrimitive(seed))
        }.toString().toRequestBody("application/json".toMediaType())
        http.reply(Request.Builder().url("$base/api/analysis/automix/flow").post(body).build(), ::parseFlow)
    }

    /** the ways the DJ picks songs (api/player.py music_dj_modes). [Reply.Refused] 404: an older server */
    suspend fun djModes(): Reply<List<DjMode>> = get("/api/player/music/dj", ::parseDjModes)

    /** songs for a queue that's playing. it can take a while: songs nobody listened to yet are listened to first */
    suspend fun dj(ask: DjAsk): Reply<DjAnswer> = get("/api/player/music/dj/${seg(ask.mode)}?" + djQuery(ask), ::parseDj)

    private fun djQuery(ask: DjAsk) = buildList {
        fun list(name: String, ids: List<Int>) { if (ids.isNotEmpty()) add("$name=" + ids.joinToString(",")) }
        list("queue", ask.queue)
        if (ask.last) add("last=1")
        ask.start?.let { add("start=$it") }
        if (ask.count > 0) add("count=${ask.count}")
        list("recent", ask.recent)
        list("exclude", ask.exclude)
    }.joinToString("&")

    /**
     * the sound that goes between two songs (api/media_analysis.py). [longest]:
     * the most seconds they overlap. [fromDb], [toDb]: how far each is turned up
     * or down, the piece is too. [Reply.Refused] 404: an older server
     */
    suspend fun mix(from: Int, to: Int, mode: AutoMix, longest: Int, fromDb: Float = 0f, toDb: Float = 0f): Reply<MixAnswer> =
        get(
            "/api/player/music/blend/$from/$to?mode=${mode.key}&longest=$longest" +
                if (fromDb == 0f && toDb == 0f) "" else "&from_db=$fromDb&to_db=$toDb",
            ::parseMix,
        )

    /** how loud each of [songs] is, null where nobody measured it yet. [Reply.Refused] 404: an older server */
    suspend fun loudness(songs: List<Int>): Reply<Map<Int, SongLoudness?>> =
        get("/api/player/loudness?ids=" + songs.joinToString(","), SongLevelBook::parse)

    /** the sound itself, a flac */
    suspend fun mixSound(url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url(base + url).get().build()).execute().use { r ->
                r.body?.takeIf { r.isSuccessful }?.bytes()
            }
        }.getOrNull()
    }

    private suspend fun <T> get(path: String, parse: (String) -> T): Reply<T> =
        withContext(Dispatchers.IO) { http.reply(Request.Builder().url(base + path).get().build(), parse) }

    companion object {
        const val RADIO_SONGS = 50
        const val SHUFFLE_FIRST = 100
        const val SHUFFLE_MORE = 50
        const val MOST_RECENT = 5
        const val MOST_EXCLUDED = 250
        const val MOST_AVOIDED = 200

        internal fun parseRadio(body: String): TrackRadio {
            val root = lenient.parseToJsonElement(body).jsonObject
            return TrackRadio(
                kind = root["kind"]?.jsonPrimitive?.contentOrNull ?: "none",
                seed = topTrackFrom(root["seed"] as? JsonObject),
                tracks = songRows(root),
            )
        }

        internal fun parseFlow(body: String): List<Int> =
            (lenient.parseToJsonElement(body).jsonObject["track_ids"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.intOrNull }

        internal fun parseDjModes(body: String): List<DjMode> =
            (lenient.parseToJsonElement(body).jsonObject["modes"] as? JsonArray).orEmpty().mapNotNull { one ->
                val o = one as? JsonObject ?: return@mapNotNull null
                fun text(key: String) = (o[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
                DjMode(text("id"), text("name"), text("about"), holds = text("holds") == "true").takeIf { it.id.isNotEmpty() && it.name.isNotEmpty() }
            }

        internal fun parseDj(body: String): DjAnswer {
            val root = lenient.parseToJsonElement(body).jsonObject
            fun text(o: JsonObject, key: String) = (o[key] as? JsonPrimitive)?.contentOrNull
            return DjAnswer(
                picks = (root["picks"] as? JsonArray).orEmpty().mapNotNull { one ->
                    val o = one as? JsonObject ?: return@mapNotNull null
                    val song = topTrackFrom(o["track"] as? JsonObject) ?: return@mapNotNull null
                    DjPick((o["at"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null, text(o, "mode").orEmpty(), song)
                },
                planned = (root["planned"] as? JsonPrimitive)?.intOrNull ?: 0,
                reason = text(root, "reason"),
                message = text(root, "message"),
            )
        }

        internal fun parseMix(body: String): MixAnswer {
            val root = lenient.parseToJsonElement(body).jsonObject
            fun text(key: String) = (root[key] as? JsonPrimitive)?.contentOrNull
            fun number(key: String) = text(key)?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
            if (text("ready") != "true") return MixAnswer.Making
            val url = text("url")
            val kind = text("kind")
            if (url == null || (kind != "beat" && kind != "fade")) return MixAnswer.Nothing(text("why").orEmpty())
            val times = MixTimes(
                outS = number("out_s") ?: return MixAnswer.Nothing(""),
                leadS = number("lead_s") ?: return MixAnswer.Nothing(""),
                overS = number("over_s") ?: return MixAnswer.Nothing(""),
                ownS = number("own_s") ?: return MixAnswer.Nothing(""),
                inS = number("in_s") ?: return MixAnswer.Nothing(""),
                seconds = number("seconds") ?: return MixAnswer.Nothing(""),
                onBeat = kind == "beat",
                beats = number("beats")?.toInt() ?: 0,
            )
            return MixAnswer.Ready(times, url)
        }

        internal fun parseAdventure(body: String): SonicAdventure {
            val root = lenient.parseToJsonElement(body).jsonObject
            return SonicAdventure(
                kind = root["kind"]?.jsonPrimitive?.contentOrNull ?: "none",
                reason = root["reason"]?.jsonPrimitive?.contentOrNull,
                tracks = songRows(root),
            )
        }

        /** null when the answer has no seed: an older server's plain shuffle */
        internal fun parseShuffle(body: String, view: Map<String, String>): ShuffleBatch? {
            val root = lenient.parseToJsonElement(body).jsonObject
            val seed = root["seed"]?.jsonPrimitive?.contentOrNull ?: return null
            val next = root["next"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull
            val songs = lenient.decodeFromString<SongsEnvelope>(body).songs
            return ShuffleBatch(songs, ShuffleSpot(view, seed, next))
        }

        private fun songRows(root: JsonObject): List<ArtistTopTrack> =
            (root["tracks"] as? JsonArray)?.mapNotNull { topTrackFrom(it as? JsonObject) }.orEmpty()
    }
}

internal val lenient = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    isLenient = true
}

internal fun seg(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

/** one call, blocking: the answer, the server's no, or nothing at all */
internal fun <T> Call.Factory.reply(request: Request, parse: (String) -> T): Reply<T> = try {
    newCall(request).answer(parse)
} catch (_: Exception) {
    Reply.Unreachable
}

internal fun <T> Call.answer(parse: (String) -> T): Reply<T> = execute().use { r ->
    val body = r.body?.string().orEmpty()
    if (r.isSuccessful) Reply.Ok(parse(body)) else {
        val error = runCatching { lenient.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
        Reply.Refused(r.code, error.orEmpty())
    }
}

/** a row of an artist's top songs, a radio or an adventure: the same shape */
internal fun topTrackFrom(o: JsonObject?): ArtistTopTrack? {
    if (o == null) return null
    val id = (o["track_id"] ?: o["id"])?.jsonPrimitive?.intOrNull ?: return null
    val title = (o["title"] ?: o["name"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
    return ArtistTopTrack(
        id = id,
        title = title,
        artist = o["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        album = o["album"]?.jsonPrimitive?.contentOrNull,
        albumId = o["album_id"]?.jsonPrimitive?.intOrNull,
        durationMs = (o["duration_ms"] ?: o["duration"])?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
        playCount = (o["play_count"] ?: o["plays"])?.jsonPrimitive?.intOrNull ?: 0,
        imageUrl = (o["image_url"] ?: o["artwork"] ?: o["thumb_url"])?.jsonPrimitive?.contentOrNull,
    )
}
