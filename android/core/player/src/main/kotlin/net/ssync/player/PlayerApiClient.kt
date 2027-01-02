package net.ssync.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Full 1:1 SoulSync `/player` API client covering Movies, TV, YouTube, Music,
 * Podcasts, Audiobooks, Guide, Watchlist, Presence (Who's Watching), Progress,
 * and Player Settings over the cert-pinned, Bearer-authenticated OkHttpClient.
 */

/** the home layout id for this app on a phone (8-64 of [A-Za-z0-9_-], core/player/home_layout.py) */
/**
 * the id every Android device used to send for its "own" layout. kept only to
 * find a layout saved under it; a device's real id is made once per install
 * (PlayerDevicePrefs.layoutDeviceId).
 */
const val PHONE_LAYOUT_DEVICE = "android-phone"

private val APP_PRESENCE_SESSION: String = "android-" + java.util.UUID.randomUUID().toString().take(12)

class PlayerApiClient(
    val baseUrl: String,
    val pinnedAuthenticatedClient: OkHttpClient,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
        isLenient = true
    },
) {
    private val base = baseUrl.trimEnd('/')
    val artwork = PlayerArtwork(base)

    /** ratings and reviews, over the same pinned client */
    val ratings: RatingsApiClient by lazy { RatingsApiClient(base, pinnedAuthenticatedClient) }

    /** pinned playlists and the person's own order of them */
    val playlists: PlaylistClient by lazy { PlaylistClient(base, pinnedAuthenticatedClient) }

    val folders: FolderClient by lazy { FolderClient(base, pinnedAuthenticatedClient) }
    val shelves: PlaylistShelfClient by lazy { PlaylistShelfClient(base, pinnedAuthenticatedClient) }

    /** friends, their pages and the playlist catalog. it reads other servers' lists: that can take a while */
    val social: net.ssync.player.social.SocialClient by lazy {
        net.ssync.player.social.SocialClient(base, pinnedAuthenticatedClient.newBuilder().readTimeout(95, java.util.concurrent.TimeUnit.SECONDS).build())
    }

    /** lets another device in by the code on its screen */
    val linking: LinkClient by lazy { LinkClient(base, pinnedAuthenticatedClient) }

    /** what the recommendations aren't learned from */
    val taste: TasteClient by lazy { TasteClient(base, pinnedAuthenticatedClient) }

    /** radios, sonic adventures and the shuffle that never repeats */
    val next: MusicNextClient by lazy { MusicNextClient(base, pinnedAuthenticatedClient) }

    /** the equalizer's curves, and headphones to find one for */
    val equalizer: net.ssync.player.eq.EqClient by lazy { net.ssync.player.eq.EqClient(base, pinnedAuthenticatedClient) }

    /** looks for Now Playing that people here share */
    val skins: net.ssync.player.skins.SkinClient by lazy { net.ssync.player.skins.SkinClient(base, pinnedAuthenticatedClient) }

    /** hear: identify a song playing nearby, against this server and its network */
    val hear: HearApiClient by lazy { HearApiClient(base, pinnedAuthenticatedClient) }

    @Volatile private var cachedVideoCatalog: Pair<Long, VideoCatalog>? = null
    /** the last catalog answer's fingerprint: the same answer hands back the same object */
    @Volatile private var cachedVideoCatalogPrint: Long = 0L
    @Volatile private var cachedMusicChannels: Pair<Long, List<MusicChannel>>? = null

    fun streamUrl(itemType: String, itemId: String): String =
        "$base/api/player/stream/$itemType/$itemId"

    /**
     * a podcast episode's audio through this server's relay: the player's
     * connection trusts only this server, so the podcast's own host (acast,
     * megaphone) was refused and nothing played. the server checks the
     * address before it fetches anything
     */
    fun podcastAudioUrl(enclosureUrl: String): String =
        "$base/api/podcasts/audio-proxy?url=" + java.net.URLEncoder.encode(enclosureUrl, "UTF-8")

    suspend fun fetchPlayable(
        itemType: String,
        itemId: String,
        quality: String = "original",
        part: String? = null,
        delayMs: Int = 0,
        caps: DeviceCaps? = null,
        /** for one that starts now: with the tracks to start with */
        pick: Boolean = false,
    ): MusicApiResult<PlayableDecision> = getJson(
        "$base/api/player/playable/$itemType/$itemId?q=$quality" + (part?.let { "&part=$it" } ?: "") +
            AudioDelay.param(delayMs) + (caps?.declaration() ?: "") + if (pick) "&pick=1" else "",
    ) { body ->
        val root = json.parseToJsonElement(body).jsonObject
        val url = (root["url"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        val transcodeObj = root["transcode"] as? JsonObject
        val needsTranscode = transcodeObj != null
        val durationSec = (root["duration"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
        PlayableDecision(
            url = if (url.startsWith("/")) "$base$url" else url,
            needsTranscode = needsTranscode,
            durationMs = durationSec?.let { (it * 1000.0).toLong() } ?: 0L,
            fileId = (root["file_id"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() },
            quality = parsePlayQuality(root),
            converterUrl = converterUrl(root),
            pick = TrackPick.from(root),
            loudness = filmLoudness(root),
            makesFilmSound = root["film_sound"] is JsonObject,
        )
    }

    /**
     * auto quality: the device's abilities, its measured speed and any stall
     * cap go with the ask; the answer is what the server picked, or the 4k
     * question (needsChoice) to put to the person before converting
     */
    suspend fun fetchPlayableAuto(
        itemType: String,
        itemId: String,
        caps: DeviceCaps,
        part: String? = null,
        cap: String? = null,
        confirm4k: String? = null,
    ): MusicApiResult<PlayableDecision> {
        val kbps = SpeedProbe.remembered() ?: measureSpeed()
        val q = buildString {
            append("q=auto&pick=1&").append(caps.query())
            if (kbps != null) append("&kbps=").append(kbps)
            if (!part.isNullOrBlank()) append("&part=").append(part)
            if (!cap.isNullOrBlank()) append("&cap=").append(cap)
            if (!confirm4k.isNullOrBlank()) append("&confirm4k=").append(confirm4k)
        }
        return getJson("$base/api/player/playable/$itemType/$itemId?$q") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            fun str(o: JsonObject?, k: String) = (o?.get(k) as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
            val ask = root["needs_choice"] as? JsonObject
            val question = ask?.let { a ->
                val copy = a["copy"] as? JsonObject
                FourKQuestion(
                    message = str(a, "message").orEmpty(),
                    quality = str(a, "quality") ?: "1080p",
                    itemId = str(a, "item_id")?.toIntOrNull(),
                    options = (a["options"] as? JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }.orEmpty(),
                    copyLibraryId = str(copy, "library_id")?.toIntOrNull(),
                    copyLibrary = str(copy, "library"),
                    never = str(a, "never") == "true",
                )
            }
            val url = str(root, "url").orEmpty()
            val auto = (root["auto"] as? JsonObject)?.let { a ->
                AutoPick(
                    quality = str(a, "quality") ?: "original",
                    converts = str(a, "converts") == "true",
                    fileId = str(a, "file_id"),
                    itemId = str(a, "item_id"),
                    outHeight = str(a, "out_height")?.toIntOrNull(),
                )
            }
            PlayableDecision(
                url = if (url.startsWith("/")) "$base$url" else url,
                needsTranscode = root["transcode"] is JsonObject,
                durationMs = str(root, "duration")?.toDoubleOrNull()?.let { (it * 1000.0).toLong() } ?: 0L,
                auto = auto,
                needsChoice = question,
                quality = parsePlayQuality(root),
                converterUrl = converterUrl(root),
                pick = TrackPick.from(root),
                loudness = filmLoudness(root),
                makesFilmSound = root["film_sound"] is JsonObject,
            )
        }
    }

    private fun filmLoudness(root: JsonObject): FilmLoudness? =
        (root["loudness"] as? JsonObject)?.let { runCatching { json.decodeFromJsonElement(FilmLoudness.serializer(), it) }.getOrNull() }

    private fun converterUrl(root: JsonObject): String? = ConverterHls.from(
        (root["stream_transcode_url"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull,
        (root["token_transcode_hls"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull == "true",
        base,
    )

    /** times 2 mb of random bytes from the server: its upload and this download */
    private suspend fun measureSpeed(): Int? = withContext(Dispatchers.IO) {
        runCatching {
            val started = Clock.now()
            val req = Request.Builder().url("$base/api/player/speedtest?bytes=2097152").get().build()
            val bytes = pinnedAuthenticatedClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@runCatching null
                res.body?.bytes()?.size ?: 0
            }
            val secs = ((Clock.now() - started) / 1000.0).coerceAtLeast(0.05)
            val kbps = (bytes * 8 / secs / 1000).toInt()
            if (kbps > 0) SpeedProbe.remember(kbps)
            kbps.takeIf { it > 0 }
        }.getOrNull()
    }

    /** a smaller copy of a movie in another library (#2029), from the 4k question */
    suspend fun requestCopy(movieRowId: Int, libraryId: Int): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val body = """{"media_id": $movieRowId, "media_source": "library", "library_id": $libraryId}"""
        execute(
            Request.Builder().url("$base/api/video/downloads/quality/copies")
                .post(body.toRequestBody(JSON_MEDIA_TYPE)).build(),
        ) { }
    }

    fun transcodeUrl(
        itemType: String,
        itemId: String,
        startSec: Double = 0.0,
        screenId: String? = null,
        quality: String = "original",
        part: String? = null,
        delayMs: Int = 0,
        audioIndex: Int = 0,
        caps: DeviceCaps? = null,
        /** a picture subtitle's number in the file, drawn into the film */
        burn: Int? = null,
        /** brought up while it's converted (FilmSound.askConverter) */
        voices: Boolean = false,
    ): String = buildString {
        append("$base/api/player/transcode/$itemType/$itemId?q=$quality")
        if (!part.isNullOrBlank()) append("&part=$part")
        append(AudioDelay.audioParam(audioIndex))
        if (burn != null) append("&burn=$burn")
        append(AudioDelay.param(delayMs))
        // what this device plays, as playable heard it: without it the converter
        // planned by browser rules and copied a 4k av1 picture to a shield with
        // no av1 decoder (black screen, sound playing)
        append(caps?.declaration() ?: "")
        if (voices) append("&voices=1")
        if (startSec > 0.5) {
            // three places: the server's seek point sits a fraction past a keyframe
            append("&t=${String.format(java.util.Locale.US, "%.3f", startSec)}")
        }
        if (!screenId.isNullOrBlank()) {
            append("&ps=$screenId")
        }
    }

    /**
     * where a converted stream asked to start at [atSec] really starts. a
     * copied picture can only begin on a keyframe, often seconds before the
     * asked time: [TranscodeStart.start] is the stream's clock (subtitles and
     * the progress bar), [TranscodeStart.seek] the t to ask for so ffmpeg
     * lands on it. null when the server can't say: ask for [atSec] as before.
     */
    suspend fun transcodeStart(
        itemType: String,
        itemId: String,
        atSec: Double,
        quality: String = "original",
        part: String? = null,
        delayMs: Int = 0,
        audioIndex: Int = 0,
        caps: DeviceCaps? = null,
        burn: Int? = null,
    ): TranscodeStart? {
        val t = String.format(java.util.Locale.US, "%.3f", atSec)
        val p = (part?.let { "&part=$it" } ?: "") + AudioDelay.audioParam(audioIndex) +
            (burn?.let { "&burn=$it" } ?: "") + AudioDelay.param(delayMs) + (caps?.declaration() ?: "")
        val res = getJson("$base/api/player/transcode/$itemType/$itemId/start?q=$quality&t=$t$p") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val start = (root["start"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
            val seek = (root["seek"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
            if (start != null && seek != null && start >= 0.0 && seek >= start) TranscodeStart(start, seek) else null
        }
        return (res as? MusicApiResult.Success)?.data
    }

    // ── Home & Continue Watching ─────────────────────────────────────────────

    /** the friends' places this profile may visit, for the server switcher (an older server: an error, no friends) */
    suspend fun fetchFriends(): MusicApiResult<List<FriendPlace>> =
        getJson("$base/api/friends") { body -> json.decodeFromString<FriendsResponse>(body).friends }

    /** what a friend lets this server copy (an admin's profile only). asked of your own server */
    suspend fun fetchCopying(friend: Int): MusicApiResult<CopyingHere> =
        getJson("$base/api/friend-servers/$friend/copies") { body -> json.decodeFromString<CopyingHere>(body) }

    /** your server copies a friend's movie, episode, track, show (or one [season]) or album. [kind] and [id] are theirs */
    suspend fun copyFromFriend(friend: Int, kind: String, id: String, season: Int? = null): MusicApiResult<CopyOutcome> =
        withContext(Dispatchers.IO) {
            val body = kotlinx.serialization.json.buildJsonObject {
                put("kind", kotlinx.serialization.json.JsonPrimitive(kind))
                put("id", kotlinx.serialization.json.JsonPrimitive(id))
                if (season != null) put("season", kotlinx.serialization.json.JsonPrimitive(season))
            }
            val req = Request.Builder().url("$base/api/friend-servers/$friend/copies")
                .post(body.toString().toRequestBody(JSON_MEDIA_TYPE)).build()
            executeSaying(req) { json.decodeFromString<CopyOutcome>(it) }
        }

    /** what a friend's server has for this profile. asked on a visit's own client */
    suspend fun fetchSharedHere(): MusicApiResult<SharedHere> = withContext(Dispatchers.IO) {
        runCatching {
            pinnedAuthenticatedClient.newCall(Request.Builder().url("$base/api/player/shared").get().build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (r.isSuccessful) {
                    MusicApiResult.Success(json.decodeFromString<SharedHere>(body))
                } else {
                    // the server says why in words made to be read: offline, shares nothing, too old
                    val said = runCatching { json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                    MusicApiResult.Error(said?.takeIf { it.isNotBlank() } ?: "It isn't sharing anything with you right now.")
                }
            }
        }.getOrElse { MusicApiResult.Error("Your server isn't answering right now.") }
    }

    /** [friends]: with what you're part way through at a friend's, for a screen that can open it there */
    suspend fun fetchContinue(limit: Int = 50, friends: Boolean = false): MusicApiResult<List<ProgressRow>> =
        getJson("$base/api/player/continue?limit=$limit" + if (friends) "&friends=1" else "") { body ->
            json.decodeFromString<ContinueResponse>(body).items
        }

    /**
     * [forceRefresh]: the server reads its library again (pull to refresh).
     * [revalidate]: past this device's cache, but the server's own is fine (home's
     * once a minute check). an answer the same as the last one is the same
     * object: nothing downstream rebuilds (home re-derived every row and redrew
     * itself each minute, on every device, for a catalogue that hadn't changed)
     */
    suspend fun fetchVideoCatalog(forceRefresh: Boolean = false, revalidate: Boolean = false): MusicApiResult<VideoCatalog> {
        val now = System.currentTimeMillis()
        val hit = cachedVideoCatalog
        if (!forceRefresh && !revalidate && hit != null && now - hit.first < 5 * 60_000L) {
            return MusicApiResult.Success(hit.second)
        }
        val url = if (forceRefresh) "$base/api/player/video-catalog?refresh=1" else "$base/api/player/video-catalog"
        val res = getJson(url) { body ->
            val print = CatalogPrint.of(body)
            val same = hit?.second
            if (same != null && print == cachedVideoCatalogPrint) {
                same
            } else {
                val root = json.parseToJsonElement(body).jsonObject
                VideoCatalogDecoder.decode(root).also { cachedVideoCatalogPrint = print }
            }
        }
        if (res is MusicApiResult.Success) {
            cachedVideoCatalog = now to res.data
        }
        return res
    }

    /**
     * the Live Guide's pool: the catalog as it was the first time anyone asked
     * today (core/player/guide_day.py). every device schedules from it, so a
     * download mid-day doesn't re-seed the shared timeline. browse screens keep
     * [fetchVideoCatalog]
     */
    suspend fun fetchGuideCatalog(): MusicApiResult<VideoCatalog> =
        getJson("$base/api/player/video-catalog?guide=1") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            // the clock the guide's days are counted on: the server's, so this
            // device lays out the same guide as every other, wherever it is
            (root["clock"] as? JsonObject)?.let { clock ->
                GuideClock.set(
                    tz = clock["tz"]?.jsonPrimitive?.contentOrNull,
                    offsetMinutes = clock["offset_minutes"]?.jsonPrimitive?.intOrNull,
                )
            }
            VideoCatalogDecoder.decode(root)
        }

    /** what's new and when it airs: the same slots and channels on every device */
    /** a page of the guide the server scheduled: [fromMs, toMs) for the
     *  channels from [offset] ([limit] of them). an older server has no such
     *  route: an Error, and the guide is built on this device as before */
    suspend fun fetchGuideSchedule(
        fromMs: Long,
        toMs: Long,
        offset: Int,
        limit: Int,
        ids: List<String> = emptyList(),
        /** a channel was just saved: the server builds the guide again before answering */
        refresh: Boolean = false,
    ): MusicApiResult<GuideScheduleAnswer> =
        getJson(
            "$base/api/player/guide/schedule?from=$fromMs&to=$toMs&offset=$offset&limit=$limit" +
                (if (ids.isEmpty()) "" else "&ids=" + java.net.URLEncoder.encode(ids.joinToString(","), "UTF-8")) +
                (if (refresh) "&refresh=1" else ""),
        ) { body ->
            json.decodeFromString<GuideScheduleAnswer>(body)
        }

    /** home's Favorite channels row: this profile's favorite guide channels
     *  in its order, each as [fetchGuideSchedule] draws a channel, from now
     *  to [hours] on. no favorites (or video off): no channels. [building]
     *  while the day's first guide is made; an older server: an Error */
    suspend fun fetchGuideFavoritesNow(hours: Int = 6): MusicApiResult<GuideScheduleAnswer> =
        getJson("$base/api/player/guide/favorites/now?hours=$hours") { body ->
            json.decodeFromString<GuideScheduleAnswer>(body)
        }

    /** a song's measured loudness (200 levels, 0..255) from the server's
     *  music analysis; null when it isn't analysed yet or the server can't say.
     *  now=1: a song not analysed yet is analysed now (newer servers), so
     *  asking again a few seconds later finds it */
    suspend fun fetchTrackWaveform(trackId: String): List<Int>? {
        val res = getJson("$base/api/analysis/track/$trackId?now=1") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val analysis = root["analysis"] as? JsonObject
            val wave = analysis?.get("waveform") as? kotlinx.serialization.json.JsonArray
            wave?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() }
                ?.takeIf { it.isNotEmpty() }
        }
        return (res as? MusicApiResult.Success)?.data
    }

    suspend fun fetchGuidePremieres(): MusicApiResult<List<GuidePremiere>> =
        getJson("$base/api/player/guide/premieres") { body ->
            json.decodeFromString<GuidePremieresEnvelope>(body).premieres
        }

    // ── Movies & TV Detail ───────────────────────────────────────────────────

    suspend fun fetchMovieDetail(movieId: Int): MusicApiResult<MovieDetail> =
        getJson("$base/api/video/detail/movie/$movieId") { body ->
            json.decodeFromString<MovieDetail>(body).let { d ->
                // the player only shows a title, so it shows the one Settings picks (#2367)
                if (!d.displayTitle.isNullOrBlank()) d.copy(title = d.displayTitle) else d
            }
        }

    suspend fun fetchShowDetail(showId: Int): MusicApiResult<ShowDetail> =
        getJson("$base/api/video/detail/show/$showId") { body ->
            json.decodeFromString<ShowDetail>(body).let { d ->
                if (!d.displayTitle.isNullOrBlank()) d.copy(title = d.displayTitle) else d
            }
        }

    // ── Music (Library v2 + Playlists + Lyrics) ──────────────────────────────

    suspend fun fetchArtists(search: String = "", limit: Int = 80, page: Int = 1, sort: String = "name"): MusicApiResult<List<LibArtist>> =
        fetchArtistsPage(search, limit, page, sort).items()

    /** [letter]: only the names that start with it, "#" for the ones that start with none */
    suspend fun fetchArtistsPage(search: String = "", limit: Int = 80, page: Int = 1, sort: String = "name", letter: String = ""): MusicApiResult<LibPage<LibArtist>> {
        val url = "$base/api/library/v2/artists".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("sort", sort)
            .apply {
                if (search.isNotBlank()) addQueryParameter("search", search.trim())
                if (letter.isNotBlank()) addQueryParameter("letter", letter)
            }
            .build()
        return getJson(url.toString()) { body ->
            json.decodeFromString<ArtistsEnvelope>(body).let { LibPage(it.artists, it.pagination?.hasNext ?: (it.artists.size >= limit), it.pagination?.known) }
        }
    }

    /** [resolve] for their own page: with the releases that aren't in the library, which the server looks up in the background */
    suspend fun fetchArtistDetail(artistId: Int, resolve: Boolean = false): MusicApiResult<LibArtistDetail> =
        getJson("$base/api/library/v2/artists/$artistId" + if (resolve) "?resolve=1" else "") { body ->
            requireNotNull(json.decodeFromString<ArtistDetailEnvelope>(body).artist) {
                "Artist not found"
            }.inPageOrder()
        }

    /** asks again until the server has looked up everything the artist released, or [maxWaitMs] */
    suspend fun pollArtistListing(
        artistId: Int,
        intervalMs: Long = 2_000L,
        maxWaitMs: Long = 90_000L,
        onUpdate: (LibArtistDetail) -> Unit,
    ) {
        var waited = 0L
        while (waited < maxWaitMs) {
            delay(intervalMs)
            waited += intervalMs
            val r = fetchArtistDetail(artistId, resolve = true)
            if (r is MusicApiResult.DeviceRevoked) return
            val now = (r as? MusicApiResult.Success)?.data ?: continue
            if (now.isListingPending) continue
            return onUpdate(now)
        }
    }

    suspend fun fetchAlbums(
        search: String = "",
        limit: Int = 80,
        page: Int = 1,
        genre: String = "",
        sort: String = "added",
    ): MusicApiResult<List<LibAlbum>> = fetchAlbumsPage(search, limit, page, genre, sort).items()

    suspend fun fetchAlbumsPage(
        search: String = "",
        limit: Int = 80,
        page: Int = 1,
        genre: String = "",
        sort: String = "added",
        label: String = "",
        letter: String = "",
    ): MusicApiResult<LibPage<LibAlbum>> {
        val url = "$base/api/library/v2/albums".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("sort", sort)
            .apply {
                if (search.isNotBlank()) addQueryParameter("search", search.trim())
                if (genre.isNotBlank()) addQueryParameter("genre", genre.trim())
                if (label.isNotBlank()) addQueryParameter("label", label.trim())
                if (letter.isNotBlank()) addQueryParameter("letter", letter)
            }
            .build()
        return getJson(url.toString()) { body ->
            json.decodeFromString<AlbumsEnvelope>(body).let { env ->
                // a release the library has no title for still needs words on its tile
                val albums = env.albums.map { if (it.title.isBlank()) it.copy(title = UNTITLED_ALBUM) else it }
                LibPage(albums, env.pagination?.hasNext ?: (env.albums.size >= limit), env.pagination?.known)
            }
        }
    }

    /** resolve = true asks the server to fetch the release's real tracklist in the background (tracklist_sync) */
    suspend fun fetchAlbumDetail(albumId: Int, resolve: Boolean = false): MusicApiResult<LibAlbumDetail> =
        getJson("$base/api/library/v2/albums/$albumId" + if (resolve) "?resolve=1" else "") { body ->
            requireNotNull(json.decodeFromString<AlbumDetailEnvelope>(body).album) {
                "Album not found"
            }.let { if (it.title.isBlank()) it.copy(title = UNTITLED_ALBUM) else it }
        }

    /**
     * while the server is still fetching an album's real tracklist, refetch it every
     * intervalMs and hand each copy to onUpdate. stops once it isn't pending, after
     * maxWaitMs, or when the caller's coroutine is cancelled (the screen left).
     */
    suspend fun pollAlbumTracklist(
        albumId: Int,
        intervalMs: Long = 2_000L,
        maxWaitMs: Long = 60_000L,
        onDeviceRevoked: () -> Unit = {},
        onUpdate: (LibAlbumDetail) -> Unit,
    ) {
        var waited = 0L
        while (waited < maxWaitMs) {
            delay(intervalMs)
            waited += intervalMs
            when (val r = fetchAlbumDetail(albumId, resolve = true)) {
                is MusicApiResult.Success -> {
                    onUpdate(r.data)
                    if (!r.data.isTracklistPending) return
                }
                MusicApiResult.DeviceRevoked -> {
                    onDeviceRevoked()
                    return
                }
                is MusicApiResult.Error -> Unit
            }
        }
    }

    /**
     * songs from the whole library in a random order, for "shuffle my
     * library". a random sort would scan the whole song table (an 11 GB
     * library), so it reads a few title-ordered pages from random places
     * across it (each on the index) and shuffles them together
     */
    suspend fun fetchLibraryShuffle(pages: Int = 4, perPage: Int = 50): MusicApiResult<List<LibSong>> =
        withContext(Dispatchers.IO) {
            // the server's own shuffle (random ids, primary-key reads): a
            // moment, where reading pages took ~25 s on a big library. an
            // older server answers 404 and the pages below run instead
            val quick = getJson("$base/api/library/v2/songs/shuffle?count=150") { body ->
                json.decodeFromString<SongsEnvelope>(body).songs
            }
            if (quick is MusicApiResult.Success && quick.data.isNotEmpty()) return@withContext quick
            if (quick is MusicApiResult.DeviceRevoked) return@withContext quick
            val first = "$base/api/library/v2/songs?page=1&limit=$perPage&sort=title"
            val head = getJson(first) { body -> json.decodeFromString<SongsEnvelope>(body) }
            if (head !is MusicApiResult.Success) {
                @Suppress("UNCHECKED_CAST")
                return@withContext head as MusicApiResult<List<LibSong>>
            }
            val total = head.data.pagination?.totalPages ?: 1
            val picks = if (total <= pages) (1..total).toList() else (1..total).shuffled().take(pages)
            val songs = kotlinx.coroutines.coroutineScope {
                picks.map { p ->
                    async {
                        if (p == 1) head.data.songs
                        else (fetchSongs(limit = perPage, page = p) as? MusicApiResult.Success)?.data.orEmpty()
                    }
                }.awaitAll().flatten()
            }
            MusicApiResult.Success(songs.distinctBy { it.id }.shuffled())
        }

    // ── play on: drive another SoulSync screen through the server ──

    /** this profile's other screens that can be driven, and what each is playing */
    suspend fun fetchRemoteTargets(): MusicApiResult<List<RemoteTarget>> =
        getJson("$base/api/player/remote/targets") { body ->
            json.decodeFromString<RemoteTargetsEnvelope>(body).targets
        }

    /** this screen waits for commands (up to [waitSeconds]); none is an empty list */
    suspend fun pollRemoteInbox(waitSeconds: Int = 25): MusicApiResult<List<RemoteCommand>> =
        getJson("$base/api/player/remote/inbox?wait=$waitSeconds") { body ->
            json.decodeFromString<RemoteInboxEnvelope>(body).commands
        }

    /** send [action] to [deviceId]: play_item, play, pause, toggle, seek, seek_by, next, prev, stop */
    suspend fun sendRemoteCommand(deviceId: String, action: String, args: kotlinx.serialization.json.JsonObject = kotlinx.serialization.json.JsonObject(emptyMap())): MusicApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val body = kotlinx.serialization.json.buildJsonObject {
                put("action", kotlinx.serialization.json.JsonPrimitive(action))
                put("args", args)
            }.toString()
            val req = Request.Builder()
                .url("$base/api/player/remote/${encodeSeg(deviceId)}/command")
                .post(body.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            execute(req) { }
        }

    suspend fun fetchSongs(search: String = "", limit: Int = 100, page: Int = 1, sort: String = "title"): MusicApiResult<List<LibSong>> =
        fetchSongsPage(search, limit, page, sort).items()

    suspend fun fetchSongsPage(search: String = "", limit: Int = 100, page: Int = 1, sort: String = "title"): MusicApiResult<LibPage<LibSong>> {
        val url = "$base/api/library/v2/songs".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("sort", sort)
            .apply { if (search.isNotBlank()) addQueryParameter("search", search.trim()) }
            .build()
        return getJson(url.toString()) { body ->
            json.decodeFromString<SongsEnvelope>(body).let { LibPage(it.songs, it.pagination?.hasNext ?: (it.songs.size >= limit), it.pagination?.known) }
        }
    }

    /**
     * the search box's music answer in one quick read: top artists, albums
     * and songs. the three library page readers it replaces took 8-22s on a
     * big library under load; this is about a second. an older server
     * without it answers 404, and the caller asks those three instead.
     */
    /**
     * home's Recently Added Music: the newest albums you own, read off the
     * added index (17s cold through the album list on a big library, under
     * a second this way). an older server answers 404, and the album list is
     * asked instead.
     */
    suspend fun fetchRecentAlbums(limit: Int = 50): MusicApiResult<List<LibAlbum>> {
        val quick = getJson("$base/api/library/v2/recent-albums?limit=$limit") { body ->
            json.decodeFromString<RecentAlbumsEnvelope>(body).albums
        }
        return if (quick is MusicApiResult.Error) fetchAlbums(limit = limit) else quick
    }

    suspend fun quickSearchMusic(query: String, artists: Int = 12, albums: Int = 12, songs: Int = 20): MusicApiResult<MusicQuickSearch> {
        val url = "$base/api/library/v2/quick-search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query.trim())
            .addQueryParameter("artists", artists.toString())
            .addQueryParameter("albums", albums.toString())
            .addQueryParameter("songs", songs.toString())
            .build()
        // search as you type: a newer search cancels this one, and the socket goes with it
        return getJsonCancellable(url.toString()) { body -> json.decodeFromString<MusicQuickSearch>(body) }
    }

    /**
     * movies and shows that aren't in the library, from tmdb (/api/video/search;
     * the kids cap and "not interested" already applied there). owned titles
     * and people are left out: search finds those in the library itself
     */
    suspend fun searchUnownedTitles(query: String): MusicApiResult<List<ExtraTitle>> {
        val url = "$base/api/video/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query.trim())
            .build()
        return getJsonCancellable(url.toString()) { body ->
            UnownedSearch.missing(json.decodeFromString<VideoSearchResponse>(body).results)
        }
    }

    suspend fun fetchPlaylists(): MusicApiResult<List<MusicPlaylist>> =
        getJson("$base/api/player/playlists") { body ->
            val env = json.decodeFromString<PlayerPlaylistsEnvelope>(body)
            playlists.mayCreate.value = env.mayCreate
            env.yours + env.mirrored
        }

    suspend fun fetchPlaylistDetail(playlistId: Int): MusicApiResult<PlaylistDetail> =
        getJson("$base/api/player/playlists/$playlistId") { body ->
            requireNotNull(json.decodeFromString<PlaylistDetailEnvelope>(body).playlist) {
                "Playlist not found"
            }
        }

    suspend fun fetchDiscoverPlaylistDetail(key: String): MusicApiResult<DiscoverPlaylistDetail> =
        getJson("$base/api/player/discover-playlists/${encodeSeg(key)}") { body ->
            requireNotNull(json.decodeFromString<DiscoverPlaylistDetailEnvelope>(body).playlist) {
                "Discover playlist not found"
            }
        }

    suspend fun likeTrack(song: SongRefPayload): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val payload = PlaylistTracksWriteRequest(listOf(song))
        val req = Request.Builder()
            .url("$base/api/user-playlists/liked")
            .post(json.encodeToString(PlaylistTracksWriteRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { }
    }

    suspend fun unlikeTrack(song: SongRefPayload): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val payload = PlaylistTracksWriteRequest(listOf(song))
        val req = Request.Builder()
            .url("$base/api/user-playlists/liked/remove")
            .post(json.encodeToString(PlaylistTracksWriteRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { }
    }

    suspend fun fetchTrackLyrics(trackId: String): MusicApiResult<String?> =
        getJson("$base/api/player/lyrics/track/$trackId") { body ->
            json.decodeFromString<LyricsResponse>(body).best
        }

    /** whether the server can translate lyrics (an ai is set up); older servers: no */
    suspend fun fetchLyricsAi(): MusicApiResult<LyricsAiStatus> =
        getJson("$base/api/player/lyrics/sources") { body ->
            json.decodeFromString<LyricsSourcesResponse>(body).ai
        }

    /** mode: "translate" | "romanise" | "both". [lines] are the lines on screen, answered by index */
    suspend fun translateLyrics(trackId: String, mode: String, lines: List<String>): MusicApiResult<List<LyricTranslationLine>> =
        withContext(Dispatchers.IO) {
            val payload = json.encodeToString(LyricsTranslateRequest.serializer(), LyricsTranslateRequest(mode, lines.take(500)))
            val req = Request.Builder()
                .url("$base/api/player/lyrics/track/$trackId/translate")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            executeSaying(req) { body -> json.decodeFromString<LyricsTranslateResponse>(body).lines }
        }

    /** under an album: playlists with its songs, similar library albums (an older server: nothing) */
    suspend fun fetchAlbumMore(albumId: Int, limit: Int = 12): MusicApiResult<AlbumMore> =
        getJson("$base/api/player/music/album/$albumId/more?limit=$limit") { body ->
            json.decodeFromString<AlbumMore>(body)
        }

    /** any music link (spotify, apple, tidal, youtube, song.link, ...): what it is and whether it's here.
     *  null from a server that predates links (404) */
    suspend fun resolveLink(url: String): MusicApiResult<ResolvedLink?> = withContext(Dispatchers.IO) {
        val payload = json.encodeToString(LinkResolveRequest.serializer(), LinkResolveRequest(url))
        val req = Request.Builder()
            .url("$base/api/links/resolve")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        when (val res = executeSaying(req, useErrorField = true) { body -> json.decodeFromString<ResolvedLink>(body) }) {
            // a server from before links: 404, or the device gate refusing a route it doesn't know
            is MusicApiResult.Error -> if (linksMissing(res.message)) MusicApiResult.Success(null) else res
            else -> res
        }
    }

    /** "wishlist" | "download": the server resolves the link again (it's cached) and queues it */
    suspend fun linkAction(url: String, action: String): MusicApiResult<LinkActionResponse> = withContext(Dispatchers.IO) {
        val payload = json.encodeToString(LinkActionRequest.serializer(), LinkActionRequest(action, url))
        val req = Request.Builder()
            .url("$base/api/links/action")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        executeSaying(req, useErrorField = true) { body -> json.decodeFromString<LinkActionResponse>(body) }
    }

    /** admin: move the song's lyric timing for good (the .lrc and the tags) */
    suspend fun saveLyricsOffset(trackId: String, offsetMs: Int): MusicApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val payload = json.encodeToString(LyricsOffsetRequest.serializer(), LyricsOffsetRequest(offsetMs))
            val req = Request.Builder()
                .url("$base/api/player/lyrics/track/$trackId/offset")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            executeSaying(req) { }
        }

    // ── YouTube, Podcasts & Audiobooks ───────────────────────────────────────

    suspend fun fetchYoutubeOverview(): MusicApiResult<YtOverviewResponse> =
        getJson("$base/api/player/youtube") { body ->
            json.decodeFromString<YtOverviewResponse>(body)
        }

    suspend fun fetchYoutubeChannel(channelId: String): MusicApiResult<YtChannelDetailResponse> =
        getJson("$base/api/player/youtube/channel/$channelId") { body ->
            json.decodeFromString<YtChannelDetailResponse>(body)
        }

    suspend fun fetchPodcastSubs(): MusicApiResult<List<PodcastSub>> =
        getJson("$base/api/podcasts/watchlist") { body ->
            json.decodeFromString<PodcastsWatchlistEnvelope>(body).podcasts
        }

    /**
     * a show and its episodes, the notes left out (a whole feed is up to 6 MB, and
     * nothing here shows them). [newest] asks for that many episodes and the ones
     * you're in the middle of. an older server sends everything
     */
    suspend fun fetchPodcastShow(feedUrl: String, newest: Int? = null): MusicApiResult<PodcastShow> {
        val url = "$base/api/podcasts/show".toHttpUrl().newBuilder()
            .addQueryParameter("url", feedUrl)
            .addQueryParameter("brief", "1")
            .apply { if (newest != null) addQueryParameter("limit", newest.toString()) }
            .build()
        return getJson(url.toString()) { body ->
            val env = json.decodeFromString<PodcastShowEnvelope>(body)
            val show = env.show ?: throw IllegalStateException(env.error ?: "That podcast couldn't be loaded")
            // the short answer says the show's own picture once
            if (show.artworkUrl == null || show.episodes.none { it.artworkUrl == null }) show
            else show.copy(episodes = show.episodes.map { if (it.artworkUrl == null) it.copy(artworkUrl = show.artworkUrl) else it })
        }
    }

    suspend fun fetchAudiobooks(): MusicApiResult<List<OwnedBook>> =
        getJson("$base/api/audiobooks/library") { body ->
            json.decodeFromString<AudiobooksLibraryEnvelope>(body).books
        }

    /**
     * one book's page: its blurb and rating (when matched), the rest of its
     * series in reading order and more by its author. an older server has no
     * such route: an Error, and the page draws from the book alone
     */
    suspend fun fetchBookAbout(asin: String): MusicApiResult<BookAbout> =
        getJson("$base/api/audiobooks/library/${encodeSeg(asin)}/about") { body ->
            json.decodeFromString<BookAbout>(body)
        }

    /** a book's chapters, read from its files by the server (the playable route) */
    suspend fun fetchBookChapters(asin: String): MusicApiResult<List<VideoChapter>> =
        getJson("$base/api/player/playable/audiobook/${encodeSeg(asin)}") { body -> parseChapters(body) }

    /** where you are in every book and episode you've started */
    suspend fun fetchListening(limit: Int = 50): MusicApiResult<List<ProgressRow>> =
        getJson("$base/api/player/continue?item_type=audiobook,podcast_episode&limit=$limit") { body ->
            json.decodeFromString<ContinueResponse>(body).items
        }

    /** what this profile played, as albums and artists of its library */
    suspend fun fetchMusicListening(): MusicApiResult<MusicListening> =
        getJson("$base/api/player/music/listening") { body -> json.decodeFromString<MusicListening>(body) }

    // ── Guide, Watchlist, Presence & Settings ────────────────────────────────

    suspend fun fetchGuideChannels(): MusicApiResult<List<GuideChannel>> =
        getJson("$base/api/player/guide/channels") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val arr = (root["channels"] as? JsonArray) ?: JsonArray(emptyList())
            arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: id
                GuideChannel(
                    id = id,
                    name = name,
                    number = obj["number"]?.jsonPrimitive?.intOrNull,
                    kind = obj["kind"]?.jsonPrimitive?.contentOrNull ?: "video",
                    description = obj["description"]?.jsonPrimitive?.contentOrNull,
                    currentTitle = obj["current_title"]?.jsonPrimitive?.contentOrNull,
                    currentItemType = obj["current_item_type"]?.jsonPrimitive?.contentOrNull,
                    currentItemId = obj["current_item_id"]?.jsonPrimitive?.contentOrNull,
                    nextTitle = obj["next_title"]?.jsonPrimitive?.contentOrNull,
                )
            }
        }

    suspend fun fetchSavedGuideChannels(): MusicApiResult<List<SavedGuideChannel>> =
        getJson("$base/api/player/guide/channels") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val out = mutableListOf<SavedGuideChannel>()
            val canServer = root["can_edit_server"]?.jsonPrimitive?.contentOrNull == "true"
            fun parseScope(arrKey: String, defaultScope: String) {
                val arr = root[arrKey] as? JsonArray ?: return
                for (el in arr) {
                    val obj = el as? JsonObject ?: continue
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: continue
                    val scope = obj["scope"]?.jsonPrimitive?.contentOrNull ?: defaultScope
                    val specEl = obj["spec"] as? JsonObject ?: continue
                    val spec = runCatching {
                        json.decodeFromJsonElement(GuideChannelSpec.serializer(), specEl)
                    }.getOrNull() ?: continue
                    out += SavedGuideChannel(id = id, scope = scope, spec = spec, editable = scope == "mine" || canServer)
                }
            }
            parseScope("server", "server")
            parseScope("mine", "mine")
            out
        }

    suspend fun createSavedGuideChannel(
        scope: String = "mine",
        spec: GuideChannelSpec,
    ): MusicApiResult<SavedGuideChannel> = withContext(Dispatchers.IO) {
        val bodyObj = kotlinx.serialization.json.buildJsonObject {
            put("scope", kotlinx.serialization.json.JsonPrimitive(scope))
            put("spec", json.encodeToJsonElement(GuideChannelSpec.serializer(), spec))
        }
        val req = Request.Builder()
            .url("$base/api/player/guide/channels")
            .post(bodyObj.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val chObj = root["channel"] as? JsonObject
                ?: throw IllegalStateException("Invalid channel response")
            val id = chObj["id"]?.jsonPrimitive?.contentOrNull ?: ""
            val sc = chObj["scope"]?.jsonPrimitive?.contentOrNull ?: scope
            val sp = chObj["spec"]?.let { json.decodeFromJsonElement(GuideChannelSpec.serializer(), it) } ?: spec
            SavedGuideChannel(id = id, scope = sc, spec = sp)
        }
    }

    /** PUT /api/player/guide/channels/<id> {spec}: change one of yours (or, for an admin, a server one) */
    suspend fun updateSavedGuideChannel(
        channelId: String,
        spec: GuideChannelSpec,
    ): MusicApiResult<SavedGuideChannel> = withContext(Dispatchers.IO) {
        val bodyObj = kotlinx.serialization.json.buildJsonObject {
            put("spec", json.encodeToJsonElement(GuideChannelSpec.serializer(), spec))
        }
        val req = Request.Builder()
            .url("$base/api/player/guide/channels/${encodeSeg(channelId)}")
            .put(bodyObj.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val chObj = root["channel"] as? JsonObject
            val sc = chObj?.get("scope")?.jsonPrimitive?.contentOrNull ?: "mine"
            val sp = chObj?.get("spec")?.let { json.decodeFromJsonElement(GuideChannelSpec.serializer(), it) } ?: spec
            SavedGuideChannel(id = channelId, scope = sc, spec = sp)
        }
    }

    /**
     * POST /api/player/guide/channels/preview: what [spec] would air, scheduled
     * the way the guide will. [channelId] (a saved channel's id) keeps one being
     * changed on its own schedule. an older server answers 404: no preview
     */
    suspend fun previewGuideChannel(
        spec: GuideChannelSpec,
        channelId: String? = null,
    ): MusicApiResult<ChannelPreview> = withContext(Dispatchers.IO) {
        val bodyObj = kotlinx.serialization.json.buildJsonObject {
            put("spec", json.encodeToJsonElement(GuideChannelSpec.serializer(), spec))
            if (channelId != null) put("channel_id", kotlinx.serialization.json.JsonPrimitive("made-$channelId"))
        }
        val req = Request.Builder()
            .url("$base/api/player/guide/channels/preview")
            .post(bodyObj.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body -> parseChannelPreview(json.parseToJsonElement(body).jsonObject) }
    }

    suspend fun deleteSavedGuideChannel(channelId: String): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$base/api/player/guide/channels/${encodeSeg(channelId)}")
            .delete()
            .build()
        execute(req) { }
    }

    suspend fun fetchGuideLineup(): MusicApiResult<List<GuideLineupEntry>> =
        getJson("$base/api/player/guide/lineup") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val arr = root["entries"] as? JsonArray ?: return@getJson emptyList()
            arr.mapNotNull { el ->
                runCatching { json.decodeFromJsonElement(GuideLineupEntry.serializer(), el) }.getOrNull()
            }
        }

    suspend fun fetchMusicChannels(forceRefresh: Boolean = false): MusicApiResult<List<MusicChannel>> {
        val now = System.currentTimeMillis()
        val hit = cachedMusicChannels
        if (!forceRefresh && hit != null && now - hit.first < 10 * 60_000L) {
            return MusicApiResult.Success(hit.second)
        }
        val res = getJson("$base/api/player/music-channels") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val arr = root["channels"] as? JsonArray ?: return@getJson emptyList()
            arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: id
                val kind = obj["kind"]?.jsonPrimitive?.contentOrNull ?: "genre"
                val count = obj["count"]?.jsonPrimitive?.intOrNull
                    ?: obj["track_count"]?.jsonPrimitive?.intOrNull
                    ?: 0
                val rawTracks = obj["tracks"] as? JsonArray ?: JsonArray(emptyList())
                val parsedItems = mutableListOf<MusicChannelTrack>()
                val parsedIds = mutableListOf<Int>()
                for (t in rawTracks) {
                    when (t) {
                        is JsonArray -> {
                            val tid = t.getOrNull(0)?.jsonPrimitive?.intOrNull ?: continue
                            val title = t.getOrNull(1)?.jsonPrimitive?.contentOrNull ?: "Track"
                            val artist = t.getOrNull(2)?.jsonPrimitive?.contentOrNull ?: ""
                            val secs = t.getOrNull(3)?.jsonPrimitive?.intOrNull ?: 210
                            val albumId = t.getOrNull(4)?.jsonPrimitive?.intOrNull
                            parsedIds += tid
                            parsedItems += MusicChannelTrack(tid, title, artist, secs, albumId)
                        }
                        else -> {
                            t.jsonPrimitive.intOrNull?.let { parsedIds += it }
                        }
                    }
                }
                MusicChannel(
                    id = id,
                    name = name,
                    kind = kind,
                    count = if (count > 0) count else parsedIds.size,
                    description = obj["description"]?.jsonPrimitive?.contentOrNull,
                    trackCount = if (count > 0) count else parsedIds.size,
                    tracks = parsedIds,
                    trackItems = parsedItems,
                )
            }
        }
        if (res is MusicApiResult.Success) {
            cachedMusicChannels = now to res.data
        }
        return res
    }

    suspend fun fetchGuideFavorites(): MusicApiResult<Set<String>> =
        getJson("$base/api/player/guide/favorites") { body ->
            json.decodeFromString<GuideFavoritesEnvelope>(body).channels.toSet()
        }

    suspend fun fetchGuideFavoritesList(): MusicApiResult<List<String>> =
        getJson("$base/api/player/guide/favorites") { body ->
            json.decodeFromString<GuideFavoritesEnvelope>(body).channels
        }

    suspend fun fetchWatchlist(): MusicApiResult<List<WatchlistItem>> =
        getJson("$base/api/player/watchlist") { body ->
            json.decodeFromString<WatchlistEnvelope>(body).items
        }

    suspend fun addToWatchlist(
        itemType: String,
        itemId: String,
        meta: ProgressMeta? = null,
    ): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val payload = WatchlistPutRequest(itemType, itemId, meta)
        val req = Request.Builder()
            .url("$base/api/player/watchlist")
            .put(json.encodeToString(WatchlistPutRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { }
    }

    suspend fun removeFromWatchlist(itemType: String, itemId: String): MusicApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val url = "$base/api/player/watchlist".toHttpUrl().newBuilder()
                .addQueryParameter("item_type", itemType)
                .addQueryParameter("item_id", itemId)
                .build()
            val req = Request.Builder().url(url).delete().build()
            execute(req) { }
        }

    suspend fun fetchPresence(): MusicApiResult<PresenceResponse> =
        getJson("$base/api/player/presence") { body ->
            json.decodeFromString<PresenceResponse>(body)
        }

    suspend fun fetchWatchTogether(): MusicApiResult<List<TogetherTitle>> =
        getJson("$base/api/player/presence/together") { body ->
            json.decodeFromString<TogetherEnvelope>(body).titles
        }

    // ── Watch Parties (Watch Together + Theater Waiting Rooms) ──────────

    private fun encodeSeg(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    suspend fun fetchWatchParties(): MusicApiResult<List<WatchParty>> =
        getJson("$base/api/player/parties") { body ->
            json.decodeFromString<WatchPartiesEnvelope>(body).parties
        }

    suspend fun fetchWatchParty(partyId: String): MusicApiResult<WatchParty> =
        getJson("$base/api/player/parties/${encodeSeg(partyId)}") { body ->
            json.decodeFromString<WatchPartyEnvelope>(body).party
        }

    suspend fun createWatchParty(
        title: String,
        itemType: String,
        itemId: String,
        meta: ProgressMeta? = null,
        showId: Int? = null,
        scheduledForSec: Long? = null,
        controlMode: String = "host",
        lobbyMusic: Boolean = true,
        /** finish together: where "start" begins, kept by the server for whoever starts it */
        startAtSec: Double? = null,
    ): MusicApiResult<WatchParty> = withContext(Dispatchers.IO) {
        val bodyObj = kotlinx.serialization.json.buildJsonObject {
            put("title", kotlinx.serialization.json.JsonPrimitive(title))
            put("item_type", kotlinx.serialization.json.JsonPrimitive(itemType))
            put("item_id", kotlinx.serialization.json.JsonPrimitive(itemId))
            if (meta != null) put("meta", json.encodeToJsonElement(ProgressMeta.serializer(), meta))
            if (showId != null) put("show_id", kotlinx.serialization.json.JsonPrimitive(showId))
            if (scheduledForSec != null) put("scheduled_for", kotlinx.serialization.json.JsonPrimitive(scheduledForSec))
            put("control_mode", kotlinx.serialization.json.JsonPrimitive(controlMode))
            put("lobby_music", kotlinx.serialization.json.JsonPrimitive(lobbyMusic))
            if (startAtSec != null && startAtSec > 0.0) put("start_at", kotlinx.serialization.json.JsonPrimitive(startAtSec))
        }
        val req = Request.Builder()
            .url("$base/api/player/parties")
            .post(bodyObj.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { json.decodeFromString<WatchPartyEnvelope>(it).party }
    }

    suspend fun joinWatchParty(
        partyId: String,
        ready: Boolean? = null,
        rsvp: Boolean = false,
    ): MusicApiResult<WatchParty> = withContext(Dispatchers.IO) {
        val bodyObj = kotlinx.serialization.json.buildJsonObject {
            if (ready != null) put("ready", kotlinx.serialization.json.JsonPrimitive(ready))
            put("rsvp", kotlinx.serialization.json.JsonPrimitive(rsvp))
        }
        val req = Request.Builder()
            .url("$base/api/player/parties/${encodeSeg(partyId)}/join")
            .post(bodyObj.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { json.decodeFromString<WatchPartyEnvelope>(it).party }
    }

    suspend fun leaveWatchParty(partyId: String): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$base/api/player/parties/${encodeSeg(partyId)}/leave")
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { }
    }

    suspend fun updateWatchPartyState(
        partyId: String,
        action: String? = null,
        position: Double? = null,
        shuffleLobbyMusic: Boolean = false,
    ): MusicApiResult<WatchParty> = withContext(Dispatchers.IO) {
        val bodyObj = kotlinx.serialization.json.buildJsonObject {
            if (action != null) put("action", kotlinx.serialization.json.JsonPrimitive(action))
            if (position != null) put("position", kotlinx.serialization.json.JsonPrimitive(position))
            if (shuffleLobbyMusic) put("shuffle_lobby_music", kotlinx.serialization.json.JsonPrimitive(true))
        }
        val req = Request.Builder()
            .url("$base/api/player/parties/${encodeSeg(partyId)}/state")
            .post(bodyObj.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { json.decodeFromString<WatchPartyEnvelope>(it).party }
    }

    suspend fun postWatchPartyChat(
        partyId: String,
        kind: String,
        bodyText: String,
    ): MusicApiResult<WatchPartyMessage> = withContext(Dispatchers.IO) {
        val bodyObj = kotlinx.serialization.json.buildJsonObject {
            put("kind", kotlinx.serialization.json.JsonPrimitive(kind))
            put("body", kotlinx.serialization.json.JsonPrimitive(bodyText))
        }
        val req = Request.Builder()
            .url("$base/api/player/parties/${encodeSeg(partyId)}/chat")
            .post(bodyObj.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { json.decodeFromString<WatchPartyMessageEnvelope>(it).message }
    }

    suspend fun deleteWatchParty(partyId: String): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$base/api/player/parties/${encodeSeg(partyId)}")
            .delete()
            .build()
        execute(req) { }
    }

    // one id for the app's run, not per client: a new client (a wi-fi/mobile
    // switch, a profile change) left the old id's "watching" entry behind
    private val presenceSessionId: String get() = APP_PRESENCE_SESSION

    suspend fun sendPresence(
        itemType: String,
        itemId: String,
        title: String,
        subtitle: String? = null,
        artwork: String? = null,
        positionSeconds: Double = 0.0,
        durationSeconds: Double? = null,
        paused: Boolean = false,
        live: Boolean = false,
        channel: PresenceChannelRef? = null,
        playlistId: Int? = null,
        mixKey: String? = null,
    ): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val payload = PresenceHeartbeatRequest(
            session = presenceSessionId,
            itemType = itemType,
            itemId = itemId,
            position = positionSeconds.coerceAtLeast(0.0),
            duration = durationSeconds?.takeIf { it > 0.0 },
            playing = !paused,
            live = live,
            channel = channel,
            meta = ProgressMeta(
                title = title.takeIf { it.isNotBlank() },
                subtitle = subtitle?.takeIf { it.isNotBlank() },
                artwork = artwork?.takeIf { it.isNotBlank() },
                backdrop = artwork?.takeIf { it.isNotBlank() },
            ),
            buffering = StallSignal.consume(),
            context = SongPlaysClient.contextOf(playlistId, mixKey),
        )
        val req = Request.Builder()
            .url("$base/api/player/presence")
            .post(json.encodeToString(PresenceHeartbeatRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        // the answer can carry an admin's order for this screen (stop, or a
        // message): handed to the app through ServerOrders
        execute(req) { body ->
            ServerOrders.parse(body)?.let(ServerOrders::post)
            Unit
        }
    }

    suspend fun clearPresence(): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$base/api/player/presence?session=${encodeSeg(presenceSessionId)}").delete().build()
        execute(req) { }
    }

    suspend fun markWatched(
        itemType: String,
        itemId: String,
        watched: Boolean = true,
        itemIds: List<String>? = null,
    ): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val payload = kotlinx.serialization.json.buildJsonObject {
            put("item_type", kotlinx.serialization.json.JsonPrimitive(itemType))
            put("item_id", kotlinx.serialization.json.JsonPrimitive(itemId))
            put("watched", kotlinx.serialization.json.JsonPrimitive(watched))
            if (!itemIds.isNullOrEmpty()) {
                put(
                    "item_ids",
                    kotlinx.serialization.json.JsonArray(
                        itemIds.map { kotlinx.serialization.json.JsonPrimitive(it) },
                    ),
                )
            }
        }
        val req = Request.Builder()
            .url("$base/api/player/watched")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        // the server forgot the place either way: whatever the app still holds goes too
        execute(req) { }.also { if (it is MusicApiResult.Success) WatchedMarks.note(itemType, itemId, itemIds, watched, from = net.ssync.network.VisitPaths.friendId(base)) }
    }

    /** the saved position for one item: (seconds, finished), or null when there is none */
    suspend fun fetchProgress(itemType: String, itemId: String): MusicApiResult<Pair<Double, Boolean>?> =
        getJson("$base/api/player/progress?item_type=${encodeSeg(itemType)}&item_id=${encodeSeg(itemId)}") { body ->
            val row = json.parseToJsonElement(body).jsonObject["progress"] as? kotlinx.serialization.json.JsonObject
                ?: return@getJson null
            val pos = (row["position_seconds"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
            val done = (row["finished"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true"
            pos to done
        }

    suspend fun fetchWatchedIds(itemType: String): MusicApiResult<Set<String>> =
        getJson("$base/api/player/watched?item_type=${encodeSeg(itemType)}") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val arr = root["ids"] as? kotlinx.serialization.json.JsonArray ?: return@getJson emptySet()
            arr.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.toSet()
        }

    suspend fun saveProgress(
        itemType: String,
        itemId: String,
        positionSeconds: Double,
        durationSeconds: Double? = null,
        finished: Boolean = false,
        meta: ProgressMeta? = null,
    ): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val payload = PlaybackProgressRequest(
            itemType = itemType,
            itemId = itemId,
            positionSeconds = positionSeconds,
            durationSeconds = durationSeconds,
            finished = finished,
            meta = meta,
        )
        val req = Request.Builder()
            .url("$base/api/player/progress")
            .put(json.encodeToString(PlaybackProgressRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { }
    }

    suspend fun fetchSettings(): MusicApiResult<PlayerSettings> =
        getJson("$base/api/player/settings") { body ->
            json.decodeFromString<PlayerSettingsEnvelope>(body).let {
                it.settings.copy(server = it.server.copy(songKbps = it.songKbps, languages = it.languages, social = it.social))
            }
        }

    /** which sides the server turned off (soulsync #2783); an older server can't say */
    suspend fun fetchSidesOff(): SidesRead = withContext(Dispatchers.IO) {
        try {
            pinnedAuthenticatedClient.newCall(Request.Builder().url("$base/api/sides").get().build()).execute().use { r ->
                val off = if (r.isSuccessful) ServerSides.parseOff(r.body?.string().orEmpty()) else null
                if (off != null) SidesRead.Known(off) else SidesRead.Unknown
            }
        } catch (e: java.io.IOException) {
            SidesRead.Unreachable
        } catch (e: Exception) {
            SidesRead.Unknown
        }
    }

    suspend fun saveSettings(settings: PlayerSettings): MusicApiResult<PlayerSettings> {
        val all = json.encodeToJsonElement(PlayerSettings.serializer(), settings).jsonObject
        return putSettings(JsonObject(all - LANGUAGE_KEYS), settings.server)
    }

    /** one of the language settings, alone: [key] is "audio_language", "subtitle_language" or "subtitles" */
    suspend fun saveLanguage(key: String, value: String, server: ServerPrefs): MusicApiResult<PlayerSettings> =
        putSettings(JsonObject(mapOf(key to kotlinx.serialization.json.JsonPrimitive(value))), server)

    private suspend fun putSettings(changes: JsonObject, server: ServerPrefs): MusicApiResult<PlayerSettings> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url("$base/api/player/settings")
                .put(changes.toString().toRequestBody(JSON_MEDIA_TYPE)).build()
            execute(req) { body ->
                // a save answers with the settings alone: what the server is stays as it was
                json.decodeFromString<PlayerSettingsEnvelope>(body).settings.copy(server = server)
            }
        }

    // ── Retro Commercial Breaks ──────────────────────────────────────────────

    /** [forGuide]: the clips the day's breaks are scheduled from, frozen for the day */
    suspend fun fetchCommercialsConfig(forGuide: Boolean = false): MusicApiResult<CommercialsConfig> =
        getJson("$base/api/player/commercials/config" + if (forGuide) "?guide=1" else "") { body ->
            json.decodeFromString<CommercialsConfig>(body)
        }

    suspend fun saveCommercialsConfig(
        enabled: Boolean? = null,
        era: String? = null,
        mode: String? = null,
    ): MusicApiResult<CommercialsConfig> = withContext(Dispatchers.IO) {
        // only the fields being changed: a null era read as "none" (refused)
        // and a null enabled as off on servers before the fix
        val payload = kotlinx.serialization.json.buildJsonObject {
            enabled?.let { put("enabled", kotlinx.serialization.json.JsonPrimitive(it)) }
            era?.let { put("era", kotlinx.serialization.json.JsonPrimitive(it)) }
            mode?.let { put("mode", kotlinx.serialization.json.JsonPrimitive(it)) }
        }
        val req = Request.Builder()
            .url("$base/api/player/commercials/config")
            .put(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body ->
            json.decodeFromString<CommercialsConfig>(body)
        }
    }

    suspend fun fetchCommercialsStatus(): MusicApiResult<CommercialsStatus> =
        getJson("$base/api/player/commercials/status") { body ->
            json.decodeFromString<CommercialsStatus>(body)
        }

    suspend fun warmCommercials(era: String = "mix"): MusicApiResult<CommercialsStatus> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$base/api/player/commercials/warm")
                .post("""{"era":"$era"}""".toRequestBody(JSON_MEDIA_TYPE))
                .build()
            execute(req) { body ->
                json.decodeFromString<CommercialsStatus>(body)
            }
        }

    suspend fun clearCommercialsCache(): MusicApiResult<CommercialsStatus> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$base/api/player/commercials/cache")
                .delete()
                .build()
            execute(req) { body ->
                json.decodeFromString<CommercialsStatus>(body)
            }
        }

    // ── Media Issue Reporting (all media types) ──────────────────────────────

    suspend fun fetchIssues(status: String? = null): MusicApiResult<PlayerIssuesResponse> {
        val url = if (!status.isNullOrBlank()) "$base/api/player/issues?status=$status" else "$base/api/player/issues"
        return getJson(url) { body ->
            json.decodeFromString<PlayerIssuesResponse>(body)
        }
    }

    suspend fun reportIssue(
        itemType: String,
        itemId: String,
        title: String,
        subtitle: String = "",
        category: String = "playback",
        note: String = "",
        positionSec: Int = 0,
        // which copy (a file id); null lets the server take the main one
        part: String? = null,
    ): MusicApiResult<PlayerIssue?> = withContext(Dispatchers.IO) {
        val payload = PlayerIssueCreateRequest(
            itemType = itemType,
            itemId = itemId,
            title = title,
            subtitle = subtitle,
            category = category,
            note = note,
            positionSec = positionSec,
            part = part,
        )
        val req = Request.Builder()
            .url("$base/api/player/issues")
            .post(json.encodeToString(PlayerIssueCreateRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body ->
            json.decodeFromString<PlayerIssueEnvelope>(body).issue
        }
    }

    suspend fun updateIssueStatus(
        issueId: Int,
        status: String,
        adminNote: String? = null,
    ): MusicApiResult<PlayerIssue?> = withContext(Dispatchers.IO) {
        val payload = PlayerIssueUpdateRequest(status = status, adminNote = adminNote)
        val req = Request.Builder()
            .url("$base/api/player/issues/$issueId")
            .put(json.encodeToString(PlayerIssueUpdateRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body ->
            json.decodeFromString<PlayerIssueEnvelope>(body).issue
        }
    }

    suspend fun fetchCommercialSchedule(
        items: List<CommercialScheduleItem>,
        era: String? = null,
        mode: String? = null,
        channelId: String? = null,
        channelName: String? = null,
        minGapSeconds: Int = 300,
    ): MusicApiResult<Map<String, List<CommercialClip>>> = withContext(Dispatchers.IO) {
        val payload = CommercialScheduleRequest(
            items = items,
            era = era,
            mode = mode,
            channelId = channelId,
            channelName = channelName,
            minGapSeconds = minGapSeconds,
        )
        val req = Request.Builder()
            .url("$base/api/player/commercials/schedule")
            .post(json.encodeToString(CommercialScheduleRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body ->
            json.decodeFromString<CommercialScheduleEnvelope>(body).breaks
        }
    }

    suspend fun fetchCommercialBreak(
        era: String? = null,
        mode: String? = null,
        channelId: String? = null,
        channelName: String? = null,
        year: Int? = null,
    ): MusicApiResult<List<CommercialClip>> {
        val url = "$base/api/player/commercials/break".toHttpUrl().newBuilder()
            .apply {
                if (!era.isNullOrBlank()) addQueryParameter("era", era)
                if (!mode.isNullOrBlank()) addQueryParameter("mode", mode)
                if (!channelId.isNullOrBlank()) addQueryParameter("channel_id", channelId)
                if (!channelName.isNullOrBlank()) addQueryParameter("channel_name", channelName)
                if (year != null && year in 1950..2029) addQueryParameter("year", year.toString())
            }
            .build()
        return getJson(url.toString()) { body ->
            json.decodeFromString<CommercialBreakEnvelope>(body).clips
        }
    }

    // ── Home Layout (Shared / Per-Device Customizable Dashboard) ─────────────

    suspend fun fetchHomeLayout(device: String = PHONE_LAYOUT_DEVICE): MusicApiResult<HomeLayoutResponse> =
        getJson("$base/api/player/home-layout?device=$device") { body ->
            json.decodeFromString<HomeLayoutResponse>(body)
        }

    /**
     * save Home's rows: [shared] for every screen of this profile (and this
     * screen's own rows go), else for this screen only ([device])
     */
    suspend fun saveHomeLayout(
        layout: HomeLayout,
        device: String = PHONE_LAYOUT_DEVICE,
        shared: Boolean = true,
    ): MusicApiResult<HomeLayoutResponse> = withContext(Dispatchers.IO) {
        val payload = if (shared) {
            HomeLayoutPutRequest(layout = layout, device = "*", fromDevice = device)
        } else {
            HomeLayoutPutRequest(layout = layout, device = device)
        }
        val req = Request.Builder()
            .url("$base/api/player/home-layout")
            .put(json.encodeToString(HomeLayoutPutRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body ->
            runCatching { json.decodeFromString<HomeLayoutResponse>(body) }
                .getOrDefault(HomeLayoutResponse(layout = layout, scope = if (shared) "all" else "device"))
        }
    }

    /**
     * [device]: that screen follows the profile's shared rows again.
     * null: every screen of the profile goes back to the default.
     */
    suspend fun resetHomeLayout(device: String? = PHONE_LAYOUT_DEVICE): MusicApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val url = if (device == null) "$base/api/player/home-layout" else "$base/api/player/home-layout?device=$device"
            val req = Request.Builder().url(url).delete().build()
            execute(req) { }
        }

    // ── Page layouts: the rows of Movies, TV, Music and YouTube ──────────────
    // the same contract as Home's, one per page (SoulSync core/player/page_layout.py).
    // [page] is "movies", "tv", "music", "youtube", or one library's "<page>:lib:<id>".

    suspend fun fetchPageLayout(page: String, device: String): MusicApiResult<HomeLayoutResponse> =
        getJson("$base/api/player/page-layout/${encodeSeg(page)}?device=$device") { body ->
            json.decodeFromString<HomeLayoutResponse>(body)
        }

    /** [shared]: for every screen of the profile (this screen's own rows go), else this screen only */
    suspend fun savePageLayout(
        page: String,
        layout: HomeLayout,
        device: String,
        shared: Boolean,
    ): MusicApiResult<HomeLayoutResponse> = withContext(Dispatchers.IO) {
        val payload = if (shared) {
            HomeLayoutPutRequest(layout = layout, device = "*", fromDevice = device)
        } else {
            HomeLayoutPutRequest(layout = layout, device = device)
        }
        val req = Request.Builder()
            .url("$base/api/player/page-layout/${encodeSeg(page)}")
            .put(json.encodeToString(HomeLayoutPutRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body -> json.decodeFromString<HomeLayoutResponse>(body) }
    }

    /** [device]: that screen follows the shared rows again. null: the page's default, on every screen. */
    suspend fun resetPageLayout(page: String, device: String?): MusicApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val url = "$base/api/player/page-layout/${encodeSeg(page)}" + (device?.let { "?device=$it" } ?: "")
            execute(Request.Builder().url(url).delete().build()) { }
        }

    // ── Discover: tmdb's picks, the rows the web player's Movies and TV pages draw ──

    /** picked from what this profile watches: titles it has and titles it doesn't */
    suspend fun fetchDiscoverForYou(): MusicApiResult<List<ExtraTitle>> =
        getJson("$base/api/video/discover/foryou") { body ->
            json.decodeFromString<ExtraItemsResponse>(body).items
        }

    /** "more like <a title you own>" rails */
    suspend fun fetchDiscoverMoreLike(): MusicApiResult<List<ExtraRail>> =
        getJson("$base/api/video/discover/morelike") { body ->
            json.decodeFromString<ExtraRailsResponse>(body).rails
        }

    /** a curated tmdb list by key: popular_movies, now_playing, upcoming_movies, top_movies, popular_shows, airing_today, on_the_air, top_shows */
    suspend fun fetchDiscoverList(key: String, pages: Int = 2): MusicApiResult<List<ExtraTitle>> =
        getJson("$base/api/video/discover/list?key=${encodeSeg(key)}&pages=$pages") { body ->
            json.decodeFromString<ExtraItemsResponse>(body).items
        }

    // ── Extras, Person, Notes, Guide Favorites & Discover Playlists ──────────

    /** a title not in the library, and its extras (trailer, similar) from the same answer */
    suspend fun fetchTmdbTitle(kind: String, tmdbId: Int): MusicApiResult<Pair<TmdbTitle, TitleExtras>> =
        getJson("$base/api/video/tmdb/$kind/$tmdbId") { body ->
            json.decodeFromString<TmdbTitle>(body) to json.decodeFromString<TitleExtras>(body)
        }

    /** every copy of a movie or episode, best first ("Play version") */
    suspend fun fetchVersions(kind: String, id: String): MusicApiResult<List<TitleVersion>> =
        getJson("$base/api/player/versions/$kind/$id") { body ->
            json.decodeFromString<TitleVersionsEnvelope>(body).versions
        }

    /** the stream of one file of a title */
    fun streamUrl(itemType: String, itemId: String, part: String?): String =
        streamUrl(itemType, itemId) + (part?.let { "?part=$it" } ?: "")

    suspend fun fetchEpisodeContext(episodeId: Int): MusicApiResult<EpisodeContext> =
        getJson("$base/api/player/episode/$episodeId/context") { body ->
            json.decodeFromString<EpisodeContext>(body)
        }

    suspend fun fetchTmdbSeason(tvId: Int, season: Int): MusicApiResult<TmdbSeasonDetail> =
        getJson("$base/api/video/tmdb/show/$tvId/season/$season") { body ->
            json.decodeFromString<TmdbSeasonDetail>(body)
        }

    /**
     * the tv home's hero preview for a movie, show or episode (HeroPreview.kt):
     * which clip to play while focus rests on it, and what Play starts. an
     * older server has no route (404): the hero keeps its art
     */
    suspend fun fetchHeroPreview(kind: String, id: String): MusicApiResult<HeroPreviewPlan> =
        getJson("$base/api/player/preview/${encodeSeg(kind)}/${encodeSeg(id)}") { body ->
            parseHeroPreview(json.parseToJsonElement(body).jsonObject["preview"] as? JsonObject)
        }

    suspend fun fetchTitleExtras(kind: String, id: Int): MusicApiResult<TitleExtras> =
        getJson("$base/api/video/detail/$kind/$id/extras") { body ->
            json.decodeFromString<TitleExtras>(body)
        }

    suspend fun fetchPerson(tmdbId: Int): MusicApiResult<PersonDetail> =
        getJson("$base/api/video/person/$tmdbId") { body ->
            json.decodeFromString<PersonDetail>(body)
        }

    /** the person page's local half: their titles here, up next, collaborators, follow state */
    suspend fun fetchPersonLibrary(tmdbId: Int): MusicApiResult<PersonLibrary> =
        getJson("$base/api/video/person/$tmdbId/library") { body ->
            json.decodeFromString<PersonLibrary>(body)
        }

    /** follow or unfollow someone (the video watchlist's person follow); the answer is the new state */
    suspend fun followPerson(tmdbId: Int, follow: Boolean, name: String, photo: String?): MusicApiResult<Boolean> =
        withContext(Dispatchers.IO) {
            val url = "$base/api/video/person/$tmdbId/follow"
            val req = if (follow) {
                val body = kotlinx.serialization.json.buildJsonObject {
                    put("name", kotlinx.serialization.json.JsonPrimitive(name))
                    put("photo", kotlinx.serialization.json.JsonPrimitive(photo))
                }
                Request.Builder().url(url).post(body.toString().toRequestBody(JSON_MEDIA_TYPE)).build()
            } else {
                Request.Builder().url(url).delete().build()
            }
            executeSaying(req) { text ->
                val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
                (root?.get("following") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: follow
            }
        }

    suspend fun fetchCollections(): MusicApiResult<List<StudioCollection>> =
        getJson("$base/api/player/collections") { body ->
            json.decodeFromString<StudioCollectionsEnvelope>(body).collections
        }

    suspend fun fetchEpisodeExtra(tmdbId: Int, season: Int, episode: Int): MusicApiResult<EpisodeExtra> =
        getJson("$base/api/video/episode/$tmdbId/$season/$episode") { body ->
            json.decodeFromString<EpisodeExtra>(body)
        }

    suspend fun fetchVideoCalendar(
        start: String,
        days: Int = 14,
        scope: String = "all",
    ): MusicApiResult<VideoCalendarResponse> {
        val url = "$base/api/video/calendar".toHttpUrl().newBuilder()
            .addQueryParameter("start", start)
            .addQueryParameter("days", days.toString())
            .addQueryParameter("scope", scope)
            .build()
        return getJson(url.toString()) { body ->
            json.decodeFromString<VideoCalendarResponse>(body)
        }
    }

    suspend fun fetchVideoCalendarFollowed(
        start: String,
        days: Int = 14,
    ): MusicApiResult<List<CalendarEpisode>> {
        val url = "$base/api/video/calendar/followed".toHttpUrl().newBuilder()
            .addQueryParameter("start", start)
            .addQueryParameter("days", days.toString())
            .build()
        return getJson(url.toString()) { body ->
            json.decodeFromString<VideoCalendarFollowedEnvelope>(body).episodes
        }
    }

    // ── Offline Downloads Tracking & Admin User Management ───────────────────

    suspend fun fetchMyDownloads(includeRemoved: Boolean = false): MusicApiResult<MyDownloadsResponse> {
        val url = if (includeRemoved) "$base/api/player/downloads?include_removed=1" else "$base/api/player/downloads"
        return getJson(url) { body ->
            json.decodeFromString<MyDownloadsResponse>(body)
        }
    }

    suspend fun logOfflineDownload(
        itemType: String,
        itemId: String,
        title: String,
        subtitle: String? = null,
        artwork: String? = null,
        deviceId: String = "android",
        deviceName: String = android.os.Build.MODEL ?: "Android",
        quality: String = "original",
        sizeBytes: Long = 0L,
    ): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val payload = kotlinx.serialization.json.buildJsonObject {
            put("item_type", kotlinx.serialization.json.JsonPrimitive(itemType))
            put("item_id", kotlinx.serialization.json.JsonPrimitive(itemId))
            put("title", kotlinx.serialization.json.JsonPrimitive(title))
            if (subtitle != null) put("subtitle", kotlinx.serialization.json.JsonPrimitive(subtitle))
            if (artwork != null) put("artwork", kotlinx.serialization.json.JsonPrimitive(artwork))
            put("device_id", kotlinx.serialization.json.JsonPrimitive(deviceId))
            put("device_name", kotlinx.serialization.json.JsonPrimitive(deviceName))
            put("quality", kotlinx.serialization.json.JsonPrimitive(quality))
            put("size_bytes", kotlinx.serialization.json.JsonPrimitive(sizeBytes))
        }
        val req = Request.Builder()
            .url("$base/api/player/downloads")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { Unit }
    }

    suspend fun markOfflineDownloadRemoved(
        itemType: String,
        itemId: String,
        deviceId: String = "android",
    ): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val payload = kotlinx.serialization.json.buildJsonObject {
            put("item_type", kotlinx.serialization.json.JsonPrimitive(itemType))
            put("item_id", kotlinx.serialization.json.JsonPrimitive(itemId))
            put("device_id", kotlinx.serialization.json.JsonPrimitive(deviceId))
        }
        val req = Request.Builder()
            .url("$base/api/player/downloads/removed")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { Unit }
    }

    suspend fun fetchAdminUsers(
        profileId: Int? = null,
        itemType: String? = null,
        status: String? = null,
    ): MusicApiResult<AdminUsersOverview> {
        val b = "$base/api/player/admin/users".toHttpUrl().newBuilder()
        if (profileId != null) b.addQueryParameter("profile_id", profileId.toString())
        if (!itemType.isNullOrBlank()) b.addQueryParameter("item_type", itemType)
        if (!status.isNullOrBlank()) b.addQueryParameter("status", status)
        return getJson(b.build().toString()) { body ->
            json.decodeFromString<AdminUsersOverview>(body)
        }
    }

    suspend fun setAdminUserDownloadPerm(
        targetProfileId: Int,
        allowDownloads: Boolean,
        maxItems: Int = 0,
    ): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val payload = kotlinx.serialization.json.buildJsonObject {
            put("allow_downloads", kotlinx.serialization.json.JsonPrimitive(allowDownloads))
            put("max_items", kotlinx.serialization.json.JsonPrimitive(maxItems))
        }
        val req = Request.Builder()
            .url("$base/api/player/admin/users/$targetProfileId/downloads")
            .put(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { Unit }
    }

    suspend fun submitVideoIssue(
        entityType: String,
        entityId: Int,
        category: String,
        title: String,
        description: String? = null,
    ): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val payload = VideoIssueCreateRequest(
            entityType = entityType,
            entityId = entityId,
            category = category,
            title = title,
            description = description?.trim()?.takeIf { it.isNotEmpty() },
        )
        val req = Request.Builder()
            .url("$base/api/video/issues")
            .post(json.encodeToString(VideoIssueCreateRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body ->
            val resp = runCatching { json.decodeFromString<VideoIssueResponse>(body) }.getOrNull()
            if (resp != null && !resp.success) {
                throw IllegalStateException(resp.error ?: "Could not submit issue")
            }
        }
    }

    suspend fun fetchNotes(itemType: String, itemId: String): MusicApiResult<List<PlayerNote>> =
        getJson("$base/api/player/notes/$itemType/$itemId") { body ->
            json.decodeFromString<NotesEnvelope>(body).notes
        }

    suspend fun addNote(itemType: String, itemId: String, text: String): MusicApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val payload = NoteCreateRequest(body = text)
            val req = Request.Builder()
                .url("$base/api/player/notes/$itemType/$itemId")
                .post(json.encodeToString(NoteCreateRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
                .build()
            execute(req) { }
        }

    /** a mark: a moment in a video, a note optional, yours alone unless shared */
    suspend fun addMark(itemType: String, itemId: String, atSeconds: Double, text: String = "", shared: Boolean = false): MusicApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val payload = NoteCreateRequest(body = text, at = atSeconds, shared = shared)
            val req = Request.Builder()
                .url("$base/api/player/notes/$itemType/$itemId")
                .post(json.encodeToString(NoteCreateRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
                .build()
            execute(req) { }
        }

    suspend fun deleteNote(noteId: Int): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$base/api/player/note/$noteId").delete().build()
        execute(req) { }
    }

    /** a reply to a comment (one level) */
    suspend fun replyToNote(itemType: String, itemId: String, parentId: Int, text: String): MusicApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val payload = NoteCreateRequest(body = text, parentId = parentId)
            val req = Request.Builder()
                .url("$base/api/player/notes/$itemType/$itemId")
                .post(json.encodeToString(NoteCreateRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
                .build()
            executeSaying(req) { }
        }

    /** the skip markers of a video (intro, recap, credits), best source first */
    suspend fun fetchMarkers(itemType: String, itemId: String, part: String? = null): MusicApiResult<List<VideoMarker>> =
        getJson(
            "$base/api/player/markers/$itemType/${encodeSeg(itemId)}" +
                (part?.takeIf { it.isNotBlank() }?.let { "?part=${encodeSeg(it)}" } ?: ""),
        ) { body ->
            json.decodeFromString<MarkersEnvelope>(body).markers
        }

    // ── the social layer: reactions, moments, send to ───────────────────────

    suspend fun fetchSocial(): MusicApiResult<SocialHome> =
        getJson("$base/api/player/social") { body -> json.decodeFromString<SocialHome>(body) }

    suspend fun saveSocialPrefs(see: String? = null, tellSender: Boolean? = null, ratePrompt: Boolean? = null): MusicApiResult<SocialPrefs> =
        withContext(Dispatchers.IO) {
            val body = kotlinx.serialization.json.buildJsonObject {
                see?.let { put("see", kotlinx.serialization.json.JsonPrimitive(it)) }
                tellSender?.let { put("tell_sender", kotlinx.serialization.json.JsonPrimitive(it)) }
                ratePrompt?.let { put("rate_prompt", kotlinx.serialization.json.JsonPrimitive(it)) }
            }.toString()
            val req = Request.Builder().url("$base/api/player/social/prefs")
                .put(body.toRequestBody(JSON_MEDIA_TYPE)).build()
            executeSaying(req) { b ->
                json.decodeFromString<SocialPrefsEnvelope>(b).prefs
            }
        }

    suspend fun fetchMoments(itemType: String, itemId: String, durationSeconds: Double? = null, buckets: Int = 120): MusicApiResult<Moments> {
        val url = "$base/api/player/social/moments/$itemType/${encodeSeg(itemId)}".toHttpUrl().newBuilder()
            .apply { if (durationSeconds != null && durationSeconds > 0) addQueryParameter("duration", durationSeconds.toString()) }
            .addQueryParameter("buckets", buckets.toString())
            .build()
        return getJson(url.toString()) { body ->
            val e = json.decodeFromString<MomentsEnvelope>(body)
            Moments(e.see, e.reactions, e.heat, e.peaks, e.activity, e.line)
        }
    }

    suspend fun reactAt(itemType: String, itemId: String, atSeconds: Double, emoji: String): MusicApiResult<MomentReaction> =
        withContext(Dispatchers.IO) {
            val body = kotlinx.serialization.json.buildJsonObject {
                put("at", kotlinx.serialization.json.JsonPrimitive(atSeconds))
                put("emoji", kotlinx.serialization.json.JsonPrimitive(emoji))
            }.toString()
            val req = Request.Builder().url("$base/api/player/social/react/$itemType/${encodeSeg(itemId)}")
                .post(body.toRequestBody(JSON_MEDIA_TYPE)).build()
            executeSaying(req) { b -> json.decodeFromString<ReactionEnvelope>(b).reaction }
        }

    /** add or take back a reaction on a comment; the new counts and the viewer's own */
    suspend fun toggleNoteReaction(noteId: Int, emoji: String): MusicApiResult<Pair<Map<String, Int>, List<String>>> =
        withContext(Dispatchers.IO) {
            val body = kotlinx.serialization.json.buildJsonObject {
                put("emoji", kotlinx.serialization.json.JsonPrimitive(emoji))
            }.toString()
            val req = Request.Builder().url("$base/api/player/note/$noteId/react")
                .post(body.toRequestBody(JSON_MEDIA_TYPE)).build()
            executeSaying(req) { b ->
                val e = json.decodeFromString<NoteReactEnvelope>(b)
                e.reactions to e.myReactions
            }
        }

    suspend fun fetchSharePeople(): MusicApiResult<List<SocialPerson>> =
        getJson("$base/api/player/social/people") { body -> json.decodeFromString<PeopleEnvelope>(body).people }

    suspend fun sendShare(
        to: List<Int>,
        item: ShareItem,
        atSeconds: Double? = null,
        message: String = "",
        emoji: String? = null,
    ): MusicApiResult<SendResult> = withContext(Dispatchers.IO) {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("to", kotlinx.serialization.json.JsonArray(to.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            put("item", kotlinx.serialization.json.buildJsonObject {
                put("item_type", kotlinx.serialization.json.JsonPrimitive(item.itemType))
                put("item_id", kotlinx.serialization.json.JsonPrimitive(item.itemId))
                put("title", kotlinx.serialization.json.JsonPrimitive(item.title))
                item.subtitle?.let { put("subtitle", kotlinx.serialization.json.JsonPrimitive(it)) }
                item.artwork?.let { put("artwork", kotlinx.serialization.json.JsonPrimitive(it)) }
                item.parentId?.let { put("parent_id", kotlinx.serialization.json.JsonPrimitive(it)) }
            })
            atSeconds?.let { put("at", kotlinx.serialization.json.JsonPrimitive(it)) }
            if (message.isNotBlank()) put("message", kotlinx.serialization.json.JsonPrimitive(message.trim()))
            emoji?.let { put("emoji", kotlinx.serialization.json.JsonPrimitive(it)) }
        }.toString()
        val req = Request.Builder().url("$base/api/player/social/send")
            .post(body.toRequestBody(JSON_MEDIA_TYPE)).build()
        executeSaying(req) { b ->
            val e = json.decodeFromString<SendEnvelope>(b)
            SendResult(e.sent, e.to.filterNotNull(), e.skipped)
        }
    }

    /** the one-time links this profile made; refused when it may not make any (ShareLinks.allowed) */
    suspend fun fetchShareLinks(): MusicApiResult<Unit> = getJson("$base/api/share-links") { }

    suspend fun createShareLink(ask: ShareLinkAsk): MusicApiResult<ShareLinkMade> = withContext(Dispatchers.IO) {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("kind", kotlinx.serialization.json.JsonPrimitive(ask.kind))
            put("id", kotlinx.serialization.json.JsonPrimitive(ask.id))
            ask.season?.let { put("season", kotlinx.serialization.json.JsonPrimitive(it)) }
        }.toString()
        val req = Request.Builder().url("$base/api/share-links").post(body.toRequestBody(JSON_MEDIA_TYPE)).build()
        executeSaying(req) { b -> json.decodeFromString<ShareLinkMade>(b) }
    }

    suspend fun endShareLink(id: Int): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        executeSaying(Request.Builder().url("$base/api/share-links/$id").delete().build()) { }
    }

    /** what people sent this profile and it hasn't played through yet */
    suspend fun fetchShareInbox(all: Boolean = false): MusicApiResult<List<Share>> =
        getJson("$base/api/player/social/inbox" + if (all) "?all=1" else "") { body ->
            json.decodeFromString<SharesEnvelope>(body).shares
        }

    suspend fun fetchShare(shareId: Int): MusicApiResult<Pair<Share, Boolean>> =
        getJson("$base/api/player/social/share/$shareId") { body ->
            val e = json.decodeFromString<ShareEnvelope>(body)
            e.share to e.mine
        }

    suspend fun replyToShare(shareId: Int, emoji: String): MusicApiResult<Share> =
        withContext(Dispatchers.IO) {
            val body = kotlinx.serialization.json.buildJsonObject {
                put("emoji", kotlinx.serialization.json.JsonPrimitive(emoji))
            }.toString()
            val req = Request.Builder().url("$base/api/player/social/share/$shareId/reply")
                .post(body.toRequestBody(JSON_MEDIA_TYPE)).build()
            executeSaying(req) { b -> json.decodeFromString<ShareEnvelope>(b).share }
        }

    suspend fun hideShare(shareId: Int): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$base/api/player/social/share/$shareId").delete().build()
        executeSaying(req) { }
    }

    suspend fun saveGuideFavorites(channels: List<String>): MusicApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val payload = GuideFavoritesPutRequest(channels = channels)
            val req = Request.Builder()
                .url("$base/api/player/guide/favorites")
                .put(json.encodeToString(GuideFavoritesPutRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
                .build()
            execute(req) { }
        }

    suspend fun fetchDiscoverPlaylists(): MusicApiResult<List<DiscoverPlaylistSummary>> =
        getJson("$base/api/player/discover-playlists") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val out = mutableListOf<DiscoverPlaylistSummary>()
            fun parseItem(obj: JsonObject, secLabel: String = "", section: String = ""): DiscoverPlaylistSummary? {
                val key = obj["key"]?.jsonPrimitive?.contentOrNull ?: return null
                val title = obj["name"]?.jsonPrimitive?.contentOrNull
                    ?: obj["title"]?.jsonPrimitive?.contentOrNull
                    ?: return null
                val subtitle = obj["blurb"]?.jsonPrimitive?.contentOrNull
                    ?: obj["subtitle"]?.jsonPrimitive?.contentOrNull
                val trackCount = obj["track_count"]?.jsonPrimitive?.intOrNull ?: 0
                val coverUrl = obj["cover_url"]?.jsonPrimitive?.contentOrNull
                val tiles = (obj["cover_tiles"] as? JsonArray)
                    ?.mapNotNull { it.jsonPrimitive.content.takeIf { s -> s.isNotBlank() && s != "null" } }
                    .orEmpty()
                return DiscoverPlaylistSummary(
                    key = key,
                    title = title,
                    subtitle = subtitle,
                    trackCount = trackCount,
                    coverUrl = coverUrl ?: tiles.firstOrNull(),
                    coverTiles = tiles,
                    sectionLabel = secLabel,
                    section = section,
                )
            }
            val sections = root["sections"] as? JsonArray
            if (sections != null) {
                for (sec in sections) {
                    val secObj = sec as? JsonObject ?: continue
                    val secLabel = secObj["label"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val section = secObj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val pls = secObj["playlists"] as? JsonArray ?: continue
                    for (p in pls) {
                        (p as? JsonObject)?.let { parseItem(it, secLabel, section) }?.let { out += it }
                    }
                }
            } else {
                val pls = root["playlists"] as? JsonArray
                if (pls != null) {
                    for (p in pls) {
                        (p as? JsonObject)?.let(::parseItem)?.let { out += it }
                    }
                }
            }
            out
        }

    /** off Continue Watching for good (dismiss): only forgetting our own place
     *  let the media server's card for the same film come back */
    suspend fun hideFromContinue(itemType: String, itemId: String): MusicApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val url = "$base/api/player/progress".toHttpUrl().newBuilder()
                .addQueryParameter("item_type", itemType)
                .addQueryParameter("item_id", itemId)
                .addQueryParameter("dismiss", "1")
                .build()
            execute(Request.Builder().url(url).delete().build()) { }
        }

    suspend fun fetchLogos(items: List<String>): MusicApiResult<Map<String, String>> {
        if (items.isEmpty()) return MusicApiResult.Success(emptyMap())
        val url = "$base/api/player/logos".toHttpUrl().newBuilder()
            .addQueryParameter("items", items.take(12).joinToString(","))
            .build()
        return getJson(url.toString()) { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val map = (root["logos"] as? JsonObject) ?: return@getJson emptyMap()
            map.mapNotNull { (k, v) ->
                val p = v as? kotlinx.serialization.json.JsonPrimitive ?: return@mapNotNull null
                if (p is kotlinx.serialization.json.JsonNull) return@mapNotNull null
                p.content.takeIf { it.isNotBlank() }?.let { k to it }
            }.toMap()
        }
    }

    suspend fun fetchActiveDeviceProfile(): MusicApiResult<DeviceProfileInfo?> =
        getJson("$base/api/devices/me") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val prof = root["profile"] as? JsonObject ?: return@getJson null
            val id = (prof["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
                ?: return@getJson null
            val name = (prof["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: ""
            val avatarColor = (prof["avatar_color"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
            val avatarUrl = (prof["avatar_url"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
            val guest = (prof["guest"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false
            DeviceProfileInfo(id = id, name = name, avatarColor = avatarColor, avatarUrl = avatarUrl, guest = guest)
        }

    suspend fun fetchDeviceAddresses(): MusicApiResult<List<String>> =
        getJson("$base/api/devices/me") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val arr = (root["addresses"] as? kotlinx.serialization.json.JsonArray) ?: return@getJson emptyList()
            arr.mapNotNull { el ->
                (el as? kotlinx.serialization.json.JsonPrimitive)
                    ?.takeIf { it !is kotlinx.serialization.json.JsonNull }
                    ?.content
                    ?.takeIf { it.startsWith("https://") }
            }
        }

    /** the addresses, plus the server's public one (a tunnel) when it has one */
    suspend fun fetchDeviceReach(): MusicApiResult<DeviceReach> =
        getJson("$base/api/devices/me") { body -> parseDeviceReach(body) }

    suspend fun fetchDeviceProfiles(): MusicApiResult<List<DeviceProfileInfo>> =
        getJson("$base/api/devices/me/profiles") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val arr = (root["profiles"] as? kotlinx.serialization.json.JsonArray) ?: return@getJson emptyList()
            arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = (obj["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
                    ?: return@mapNotNull null
                val name = (obj["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: return@mapNotNull null
                val avatarColor = (obj["avatar_color"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
                val avatarUrl = (obj["avatar_url"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
                val isAdmin = (obj["is_admin"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content?.toBooleanStrictOrNull() ?: false
                DeviceProfileInfo(id = id, name = name, avatarColor = avatarColor, avatarUrl = avatarUrl, isAdmin = isAdmin,
                    guest = (obj["guest"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false)
            }
        }

    suspend fun pickDeviceProfile(profileId: Int): MusicApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val payload = """{"profile_id":$profileId}"""
            val req = Request.Builder()
                .url("$base/api/devices/me/profile")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            execute(req) { }
        }

    /**
     * the server signs people in (login mode, #2846): someone else signs in with
     * their own username and password ([signInAsAccount]), the switch list holds
     * only this account (and the Guest). read from the last switch list.
     */
    @Volatile var signInRequired: Boolean = false
        private set

    suspend fun fetchSwitchProfiles(): MusicApiResult<List<DeviceProfileInfo>> =
        getJson("$base/api/devices/me/switch-profiles") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            signInRequired = ((root["sign_in"] as? JsonObject)?.get("required") as? kotlinx.serialization.json.JsonPrimitive)
                ?.content?.toBooleanStrictOrNull() ?: false
            val arr = (root["profiles"] as? kotlinx.serialization.json.JsonArray) ?: return@getJson emptyList()
            arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = (obj["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
                    ?: return@mapNotNull null
                val name = (obj["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: return@mapNotNull null
                val avatarColor = (obj["avatar_color"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
                val avatarUrl = (obj["avatar_url"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
                val needs = (obj["needs"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
                val active = (obj["active"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content?.toBooleanStrictOrNull() ?: false
                DeviceProfileInfo(
                    id = id,
                    name = name,
                    avatarColor = avatarColor,
                    avatarUrl = avatarUrl,
                    needs = needs,
                    active = active,
                    guest = (obj["guest"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false,
                )
            }
        }

    /** sign this device in as another account, by its own username and password (#2846) */
    suspend fun signInAsAccount(username: String, password: String): MusicApiResult<DeviceProfileInfo> =
        withContext(Dispatchers.IO) {
            val str = kotlinx.serialization.serializer<String>()
            val payload = """{"username":${json.encodeToString(str, username.trim())},"password":${json.encodeToString(str, password)}}"""
            val req = Request.Builder()
                .url("$base/api/devices/me/sign-in")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            try {
                pinnedAuthenticatedClient.newCall(req).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (response.code == 401 && net.ssync.network.isRevocation(body)) return@withContext MusicApiResult.DeviceRevoked
                    val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                    val prof = root?.get("profile") as? JsonObject
                    if (response.isSuccessful && prof != null) {
                        fun s(k: String) = (prof[k] as? kotlinx.serialization.json.JsonPrimitive)
                            ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
                        MusicApiResult.Success(
                            DeviceProfileInfo(
                                id = s("id")?.toIntOrNull() ?: 0,
                                name = s("name").orEmpty(),
                                avatarColor = s("avatar_color"),
                                avatarUrl = s("avatar_url"),
                                needs = "password", active = true,
                                guest = s("guest")?.toBooleanStrictOrNull() ?: false,
                            ),
                        )
                    } else {
                        val msg = when (response.code) {
                            401 -> "Wrong username or password."
                            429 -> "Too many attempts. Wait a moment and try again."
                            else -> (root?.get("message") as? kotlinx.serialization.json.JsonPrimitive)?.content
                                ?: (root?.get("error") as? kotlinx.serialization.json.JsonPrimitive)?.content
                                ?: "Could not sign in (HTTP ${response.code})"
                        }
                        MusicApiResult.Error(msg)
                    }
                }
            } catch (e: Exception) {
                MusicApiResult.Error(e.message ?: "Network error")
            }
        }

    suspend fun switchDeviceProfile(
        profileId: Int,
        pin: String? = null,
        password: String? = null,
    ): MusicApiResult<DeviceProfileInfo> = withContext(Dispatchers.IO) {
        val fields = buildList {
            add(""""profile_id":$profileId""")
            if (!pin.isNullOrBlank()) add(""""pin":${json.encodeToString(kotlinx.serialization.serializer<String>(), pin)}""")
            if (!password.isNullOrBlank()) add(""""password":${json.encodeToString(kotlinx.serialization.serializer<String>(), password)}""")
        }
        val req = Request.Builder()
            .url("$base/api/devices/me/switch-profile")
            .post("{${fields.joinToString(",")}}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        try {
            pinnedAuthenticatedClient.newCall(req).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == 401 && net.ssync.network.isRevocation(body)) return@withContext MusicApiResult.DeviceRevoked
                val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                if (response.isSuccessful && (root?.get("success") as? kotlinx.serialization.json.JsonPrimitive)?.content == "true") {
                    val prof = root["profile"] as? JsonObject
                    val id = (prof?.get("id") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: profileId
                    val name = (prof?.get("name") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: ""
                    val color = (prof?.get("avatar_color") as? kotlinx.serialization.json.JsonPrimitive)
                        ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
                    val avatar = (prof?.get("avatar_url") as? kotlinx.serialization.json.JsonPrimitive)
                        ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
                    val guest = (prof?.get("guest") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false
                    // what it took to get in: the server asks on every pick, so none means none is set
                    val asked = if (!pin.isNullOrBlank()) "pin" else if (!password.isNullOrBlank()) "password" else null
                    MusicApiResult.Success(DeviceProfileInfo(id = id, name = name, avatarColor = color, avatarUrl = avatar, needs = asked, active = true, guest = guest))
                } else {
                    val msg = (root?.get("message") as? kotlinx.serialization.json.JsonPrimitive)?.content
                        ?: (root?.get("error") as? kotlinx.serialization.json.JsonPrimitive)?.content
                        ?: "Could not switch profile (HTTP ${response.code})"
                    MusicApiResult.Error(msg)
                }
            }
        } catch (e: Exception) {
            MusicApiResult.Error(e.message ?: "Network error")
        }
    }

    suspend fun createCastToken(
        itemType: String,
        itemId: String,
        part: String? = null,
        sound: CastSound? = null,
    ): MusicApiResult<CastTokenResponse> = withContext(Dispatchers.IO) {
        val fields = buildList {
            add(""""item_type":${json.encodeToString(kotlinx.serialization.serializer<String>(), itemType)}""")
            add(""""item_id":${json.encodeToString(kotlinx.serialization.serializer<String>(), itemId)}""")
            if (!part.isNullOrBlank()) add(""""part":${json.encodeToString(kotlinx.serialization.serializer<String>(), part)}""")
            if (sound != null) add(""""even":"${sound.even}","voices":${sound.voices},"level":${sound.level}""")
        }
        val req = Request.Builder()
            .url("$base/api/player/cast-token")
            .post("{${fields.joinToString(",")}}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body ->
            val root = json.parseToJsonElement(body).jsonObject
            CastTokenResponse(
                token = (root["token"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty(),
                streamPath = (root["stream_path"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty(),
                streamUrl = (root["stream_url"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" },
                artworkBaseUrl = (root["artwork_base_url"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" },
                connectTls = (root["connect_tls"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" },
                contentType = (root["content_type"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: "video/mp4",
                durationMs = (root["duration_ms"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L,
                transcoded = (root["transcoded"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false,
                hls = (root["hls"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false,
                expiresIn = (root["expires_in"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
                    ?: 21600,
            )
        }
    }

    suspend fun searchSubtitles(kind: String, itemId: Int, lang: String = "en"): MusicApiResult<List<SubtitleCandidate>> {
        val url = "$base/api/video/subtitles/search/$kind/$itemId".toHttpUrl().newBuilder()
            .addQueryParameter("lang", lang)
            .build()
        return getJson(url.toString()) { body ->
            json.decodeFromString<SubtitleSearchEnvelope>(body).candidates
        }
    }

    suspend fun downloadSubtitle(
        kind: String,
        itemId: Int,
        lang: String,
        candidateId: String,
    ): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val payload = SubtitleDownloadRequest(
            kind = kind,
            itemId = itemId,
            lang = lang,
            candidateId = candidateId,
        )
        val req = Request.Builder()
            .url("$base/api/video/subtitles/manual-download")
            .post(json.encodeToString(SubtitleDownloadRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { }
    }

    /** the profile's sidebar weather (null inside: weather off or not set up) */
    suspend fun fetchSidebarWeather(): MusicApiResult<SidebarWeather?> =
        getJson("$base/api/weather") { body -> SidebarWeather.parse(body) }

    /** the weather at a point (a phone away from home); the server rounds it and keeps nothing (3.7.3) */
    suspend fun fetchSidebarWeatherHere(lat: Double, lon: Double): MusicApiResult<SidebarWeather?> =
        getJson("$base/api/weather/here?lat=${"%.3f".format(java.util.Locale.US, lat)}&lon=${"%.3f".format(java.util.Locale.US, lon)}") { body ->
            SidebarWeather.parse(body)
        }

    /**
     * may this profile get or ask for a movie, a show, a youtube video.
     * [showTmdbId]: the show the button is for. an anime show goes by the
     * profile's anime setting, not tv's, and only the server knows which it is
     */
    suspend fun fetchVideoRequestOptions(showTmdbId: Int? = null): MusicApiResult<VideoRequestModes> =
        getJson("$base/api/video/requests/options" + if (showTmdbId != null && showTmdbId > 0) "?kind=show&tmdb_id=$showTmdbId" else "") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val modes = root["modes"] as? JsonObject
            val movie = (modes?.get("movie") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "none"
            // the answer for the one show asked about, else the one for shows
            val show = (root["mode"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                ?: (modes?.get("show") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "none"
            val youtube = (modes?.get("youtube") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "none"
            val follow = (root["follow"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true"
            VideoRequestModes(movie = movie, show = show, youtube = youtube, follow = follow)
        }

    suspend fun requestVideoTitle(
        kind: String,
        tmdbId: Int,
        title: String,
        year: String? = null,
        posterUrl: String? = null,
        season: Int? = null,
        episode: Int? = null,
        get: Boolean = false,
        /** a show: which of its episodes, and new ones too or not */
        seasons: ShowSeasons? = null,
        follow: Boolean? = null,
    ): MusicApiResult<VideoRequestResult> = withContext(Dispatchers.IO) {
        val payload = VideoRequestPayload(
            kind = kind,
            tmdbId = tmdbId,
            title = title,
            year = year,
            posterUrl = posterUrl,
            season = season,
            episode = episode,
            get = get,
            monitor = seasons?.id,
            follow = follow,
        )
        postVideoRequest(json.encodeToString(VideoRequestPayload.serializer(), payload))
    }

    /**
     * get or ask for one youtube video a channel page lists but the library
     * doesn't have, the way an episode is asked for. [get] on a profile that
     * downloads right away puts it on the youtube wishlist now.
     */
    suspend fun requestYoutubeVideo(
        videoId: String,
        title: String,
        channelId: String?,
        channelTitle: String?,
        get: Boolean,
    ): MusicApiResult<VideoRequestResult> = withContext(Dispatchers.IO) {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("kind", kotlinx.serialization.json.JsonPrimitive("youtube"))
            put("youtube_id", kotlinx.serialization.json.JsonPrimitive(videoId))
            put("title", kotlinx.serialization.json.JsonPrimitive(title))
            put("get", kotlinx.serialization.json.JsonPrimitive(get))
            if (!channelId.isNullOrBlank()) {
                put(
                    "channel",
                    kotlinx.serialization.json.buildJsonObject {
                        put("youtube_id", kotlinx.serialization.json.JsonPrimitive(channelId))
                        put("title", kotlinx.serialization.json.JsonPrimitive(channelTitle ?: ""))
                    },
                )
            }
        }
        postVideoRequest(body.toString())
    }

    /** POST /api/video/requests and read what came of it */
    private fun postVideoRequest(bodyJson: String): MusicApiResult<VideoRequestResult> {
        val req = Request.Builder()
            .url("$base/api/video/requests")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return try {
            pinnedAuthenticatedClient.newCall(req).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == 401 && net.ssync.network.isRevocation(body)) return MusicApiResult.DeviceRevoked
                val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                val success = (root?.get("success") as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content?.toBooleanStrictOrNull() ?: false
                val got = (root?.get("got") as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content?.toBooleanStrictOrNull() ?: false
                val already = (root?.get("already") as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content?.toBooleanStrictOrNull() ?: false
                val onTheWay = (root?.get("on_the_way") as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content?.toBooleanStrictOrNull() ?: false
                val error = (root?.get("error") as? kotlinx.serialization.json.JsonPrimitive)?.content
                val message = (root?.get("message") as? kotlinx.serialization.json.JsonPrimitive)?.content
                val result = when {
                    success && got -> VideoRequestResult.Got
                    success -> VideoRequestResult.Asked(already = already)
                    onTheWay -> VideoRequestResult.OnTheWay
                    (error ?: "").contains("already in the library", ignoreCase = true) -> VideoRequestResult.Owned
                    else -> VideoRequestResult.Error(message ?: error ?: "Could not request title (HTTP ${response.code})")
                }
                MusicApiResult.Success(result)
            }
        } catch (e: Exception) {
            MusicApiResult.Error(e.message ?: "Network error")
        }
    }

    suspend fun requestMusicTrack(
        title: String,
        artist: String,
        album: String? = null,
        albumId: Int? = null,
        artistId: Int? = null,
        trackId: Int? = null,
        trackNumber: Int? = null,
        discNumber: Int? = null,
        durationMs: Long? = null,
        year: Int? = null,
        imageUrl: String? = null,
    ): MusicApiResult<MusicTrackRequestResult> = withContext(Dispatchers.IO) {
        val payload = MusicTrackRequestPayload(
            title = title,
            artist = artist,
            album = album,
            albumId = albumId,
            artistId = artistId,
            trackId = trackId,
            trackNumber = trackNumber,
            discNumber = discNumber,
            durationMs = durationMs,
            year = year,
            imageUrl = imageUrl,
        )
        val req = Request.Builder()
            .url("$base/api/player/music/request-track")
            .post(json.encodeToString(MusicTrackRequestPayload.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        try {
            pinnedAuthenticatedClient.newCall(req).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == 401 && net.ssync.network.isRevocation(body)) return@withContext MusicApiResult.DeviceRevoked
                val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                val success = (root?.get("success") as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content?.toBooleanStrictOrNull() ?: false
                val skipped = (root?.get("skipped") as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content?.toBooleanStrictOrNull() ?: false
                val mode = (root?.get("mode") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "download"
                val error = (root?.get("error") as? kotlinx.serialization.json.JsonPrimitive)?.content
                val message = (root?.get("message") as? kotlinx.serialization.json.JsonPrimitive)?.content
                val result = when {
                    success && skipped -> MusicTrackRequestResult.Owned
                    success -> if (mode == "ask") MusicTrackRequestResult.Requested else MusicTrackRequestResult.Wishlist
                    else -> MusicTrackRequestResult.Error(message ?: error ?: "Could not request track (HTTP ${response.code})")
                }
                MusicApiResult.Success(result)
            }
        } catch (e: Exception) {
            MusicApiResult.Error(e.message ?: "Network error")
        }
    }

    /**
     * Fetches real per-profile listening history & top plays from /api/stats/cached
     * (instant precomputed cache), falling back to live /api/stats/recent when needed.
     */
    suspend fun fetchListeningStats(range: String = "30d"): MusicApiResult<ListeningStatsSnapshot> {
        val res = getJson("$base/api/stats/cached?range=${encodeSeg(range)}") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            fun parseArtists(el: JsonElement?): List<StatsTopArtist> =
                (el as? JsonArray)?.mapNotNull { item ->
                    val o = item as? JsonObject ?: return@mapNotNull null
                    val name = o["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    StatsTopArtist(
                        id = o["id"]?.jsonPrimitive?.intOrNull,
                        name = name,
                        playCount = o["play_count"]?.jsonPrimitive?.intOrNull ?: o["plays"]?.jsonPrimitive?.intOrNull ?: 0,
                        imageUrl = o["image_url"]?.jsonPrimitive?.contentOrNull,
                    )
                }.orEmpty()

            fun parseAlbums(el: JsonElement?): List<StatsTopAlbum> =
                (el as? JsonArray)?.mapNotNull { item ->
                    val o = item as? JsonObject ?: return@mapNotNull null
                    val name = (o["name"] ?: o["album"] ?: o["title"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    StatsTopAlbum(
                        id = o["id"]?.jsonPrimitive?.intOrNull,
                        name = name,
                        artist = o["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        artistId = o["artist_id"]?.jsonPrimitive?.intOrNull,
                        playCount = o["play_count"]?.jsonPrimitive?.intOrNull ?: o["plays"]?.jsonPrimitive?.intOrNull ?: 0,
                        imageUrl = o["image_url"]?.jsonPrimitive?.contentOrNull,
                    )
                }.orEmpty()

            fun parseTracks(el: JsonElement?): List<StatsTopTrack> =
                (el as? JsonArray)?.mapNotNull { item ->
                    val o = item as? JsonObject ?: return@mapNotNull null
                    val name = (o["name"] ?: o["title"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    StatsTopTrack(
                        id = o["id"]?.jsonPrimitive?.intOrNull,
                        name = name,
                        artist = o["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        album = o["album"]?.jsonPrimitive?.contentOrNull,
                        artistId = o["artist_id"]?.jsonPrimitive?.intOrNull,
                        playCount = o["play_count"]?.jsonPrimitive?.intOrNull ?: o["plays"]?.jsonPrimitive?.intOrNull ?: 0,
                        imageUrl = o["image_url"]?.jsonPrimitive?.contentOrNull,
                        albumId = o["album_id"]?.jsonPrimitive?.intOrNull,
                    )
                }.orEmpty()

            fun parseRecent(el: JsonElement?): List<StatsRecentTrack> =
                (el as? JsonArray)?.mapNotNull { item ->
                    val o = item as? JsonObject ?: return@mapNotNull null
                    val title = (o["title"] ?: o["name"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    StatsRecentTrack(
                        title = title,
                        artist = o["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        album = o["album"]?.jsonPrimitive?.contentOrNull,
                        playedAt = o["played_at"]?.jsonPrimitive?.contentOrNull,
                        imageUrl = o["image_url"]?.jsonPrimitive?.contentOrNull,
                        artistDbId = o["artist_db_id"]?.jsonPrimitive?.intOrNull,
                    )
                }.orEmpty()

            fun parseGenres(el: JsonElement?): List<StatsGenreCount> =
                (el as? JsonArray)?.mapNotNull { item ->
                    val o = item as? JsonObject ?: return@mapNotNull null
                    val g = (o["genre"] ?: o["name"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    StatsGenreCount(
                        genre = g,
                        count = o["count"]?.jsonPrimitive?.intOrNull ?: o["play_count"]?.jsonPrimitive?.intOrNull ?: o["plays"]?.jsonPrimitive?.intOrNull ?: 0,
                    )
                }.orEmpty()

            ListeningStatsSnapshot(
                topArtists = parseArtists(root["top_artists"]),
                topAlbums = parseAlbums(root["top_albums"]),
                topTracks = parseTracks(root["top_tracks"]),
                recent = parseRecent(root["recent"]),
                genres = parseGenres(root["genres"]),
            )
        }
        val cached = (res as? MusicApiResult.Success)?.data
        if (cached != null && (cached.topAlbums.isNotEmpty() || cached.topTracks.isNotEmpty() || cached.topArtists.isNotEmpty())) {
            return MusicApiResult.Success(cached)
        }
        // Cache miss or empty range -> fall back to live /api/stats/* endpoints!
        val liveArtists = (getJson("$base/api/stats/top-artists?range=${encodeSeg(range)}&limit=14") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            (root["artists"] as? JsonArray)?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val name = o["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                StatsTopArtist(
                    id = o["id"]?.jsonPrimitive?.intOrNull,
                    name = name,
                    playCount = o["play_count"]?.jsonPrimitive?.intOrNull ?: o["plays"]?.jsonPrimitive?.intOrNull ?: 0,
                    imageUrl = o["image_url"]?.jsonPrimitive?.contentOrNull,
                )
            }.orEmpty()
        } as? MusicApiResult.Success)?.data.orEmpty()

        val liveAlbums = (getJson("$base/api/stats/top-albums?range=${encodeSeg(range)}&limit=20") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            (root["albums"] as? JsonArray)?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val name = (o["name"] ?: o["album"] ?: o["title"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                StatsTopAlbum(
                    id = o["id"]?.jsonPrimitive?.intOrNull,
                    name = name,
                    artist = o["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    artistId = o["artist_id"]?.jsonPrimitive?.intOrNull,
                    playCount = o["play_count"]?.jsonPrimitive?.intOrNull ?: o["plays"]?.jsonPrimitive?.intOrNull ?: 0,
                    imageUrl = o["image_url"]?.jsonPrimitive?.contentOrNull,
                )
            }.orEmpty()
        } as? MusicApiResult.Success)?.data.orEmpty()

        val liveTracks = (getJson("$base/api/stats/top-tracks?range=${encodeSeg(range)}&limit=20") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            (root["tracks"] as? JsonArray)?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val name = (o["name"] ?: o["title"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                StatsTopTrack(
                    id = o["id"]?.jsonPrimitive?.intOrNull,
                    name = name,
                    artist = o["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    album = o["album"]?.jsonPrimitive?.contentOrNull,
                    artistId = o["artist_id"]?.jsonPrimitive?.intOrNull,
                    playCount = o["play_count"]?.jsonPrimitive?.intOrNull ?: o["plays"]?.jsonPrimitive?.intOrNull ?: 0,
                    imageUrl = o["image_url"]?.jsonPrimitive?.contentOrNull,
                    albumId = o["album_id"]?.jsonPrimitive?.intOrNull,
                )
            }.orEmpty()
        } as? MusicApiResult.Success)?.data.orEmpty()

        val liveGenres = (getJson("$base/api/stats/genres?range=${encodeSeg(range)}") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            (root["genres"] as? JsonArray)?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val g = (o["genre"] ?: o["name"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                StatsGenreCount(
                    genre = g,
                    count = o["count"]?.jsonPrimitive?.intOrNull ?: o["play_count"]?.jsonPrimitive?.intOrNull ?: o["plays"]?.jsonPrimitive?.intOrNull ?: 0,
                )
            }.orEmpty()
        } as? MusicApiResult.Success)?.data.orEmpty()

        return MusicApiResult.Success(
            ListeningStatsSnapshot(
                topArtists = liveArtists.ifEmpty { cached?.topArtists.orEmpty() },
                topAlbums = liveAlbums.ifEmpty { cached?.topAlbums.orEmpty() },
                topTracks = liveTracks.ifEmpty { cached?.topTracks.orEmpty() },
                recent = cached?.recent.orEmpty(),
                genres = liveGenres.ifEmpty { cached?.genres.orEmpty() },
            ),
        )
    }

    suspend fun fetchRecentStatsTracks(limit: Int = 24): MusicApiResult<List<StatsRecentTrack>> =
        getJson("$base/api/stats/recent?limit=$limit") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            (root["tracks"] as? JsonArray)?.mapNotNull { item ->
                val o = item as? JsonObject ?: return@mapNotNull null
                val title = (o["title"] ?: o["name"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                StatsRecentTrack(
                    title = title,
                    artist = o["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    album = o["album"]?.jsonPrimitive?.contentOrNull,
                    playedAt = o["played_at"]?.jsonPrimitive?.contentOrNull,
                    imageUrl = o["image_url"]?.jsonPrimitive?.contentOrNull,
                    artistDbId = o["artist_db_id"]?.jsonPrimitive?.intOrNull,
                )
            }.orEmpty()
        }

    suspend fun resolveStatsTrack(title: String, artist: String): MusicApiResult<ResolvedTrackInfo?> =
        withContext(Dispatchers.IO) {
            val payload = kotlinx.serialization.json.buildJsonObject {
                put("title", kotlinx.serialization.json.JsonPrimitive(title))
                put("artist", kotlinx.serialization.json.JsonPrimitive(artist))
            }
            val req = Request.Builder()
                .url("$base/api/stats/resolve-track")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            execute(req) { body ->
                val root = json.parseToJsonElement(body).jsonObject
                val tObj = (root["track"] as? JsonObject) ?: root
                val id = (tObj["lib2_track_id"] ?: tObj["id"])?.jsonPrimitive?.intOrNull ?: return@execute null
                ResolvedTrackInfo(
                    id = id,
                    title = tObj["title"]?.jsonPrimitive?.contentOrNull ?: title,
                    artistName = tObj["artist_name"]?.jsonPrimitive?.contentOrNull ?: artist,
                    albumTitle = tObj["album_title"]?.jsonPrimitive?.contentOrNull,
                    imageUrl = tObj["image_url"]?.jsonPrimitive?.contentOrNull,
                    artistId = (tObj["lib2_artist_id"] ?: tObj["artist_id"])?.jsonPrimitive?.intOrNull,
                    albumId = tObj["album_id"]?.jsonPrimitive?.intOrNull,
                )
            }
        }

    suspend fun fetchArtistTopTracks(artistId: Int, limit: Int = 10): MusicApiResult<List<ArtistTopTrack>> =
        getJson("$base/api/player/music/artist/$artistId/top?limit=$limit") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            (root["tracks"] as? JsonArray)?.mapNotNull { el -> topTrackFrom(el as? JsonObject) }.orEmpty()
        }

    /**
     * a video's chapters, plex's chapter picker. the server never reads the
     * file for this (only what the player and its worker already know), so
     * it's cheap to ask when a video opens. none is an empty list
     */
    suspend fun fetchChapters(itemType: String, itemId: String, part: String? = null): MusicApiResult<List<VideoChapter>> =
        getJson(
            "$base/api/player/chapters/${encodeSeg(itemType)}/${encodeSeg(itemId)}" +
                (part?.takeIf { it.isNotBlank() }?.let { "?part=${encodeSeg(it)}" } ?: ""),
        ) { body -> parseChapters(body) }

    internal fun parseChapters(body: String): List<VideoChapter> {
        val root = json.parseToJsonElement(body).jsonObject
        return (root["chapters"] as? JsonArray)?.mapIndexedNotNull { i, el ->
            val o = el as? JsonObject ?: return@mapIndexedNotNull null
            val start = o["start"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: return@mapIndexedNotNull null
            VideoChapter(
                startMs = (start * 1000).toLong().coerceAtLeast(0L),
                endMs = o["end"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.let { (it * 1000).toLong() },
                title = o["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "Chapter ${i + 1}",
                thumbUrl = artwork.resolve(o["thumb"]?.jsonPrimitive?.contentOrNull),
            )
        }?.sortedBy { it.startMs }.orEmpty()
    }

    suspend fun fetchArtistYourPlays(artistId: Int): MusicApiResult<ArtistListeningStats?> =
        getJson("$base/api/library/v2/artists/$artistId/your-plays") { body ->
            val root = json.parseToJsonElement(body).jsonObject
            val lObj = root["listening"] as? JsonObject ?: return@getJson null
            val months = (lObj["months"] as? JsonArray)?.mapNotNull { mEl ->
                val mo = mEl as? JsonObject ?: return@mapNotNull null
                ArtistListeningMonth(
                    month = mo["month"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    plays = mo["plays"]?.jsonPrimitive?.intOrNull ?: 0,
                )
            }.orEmpty()
            val topTracks = (lObj["top_tracks"] as? JsonArray)?.mapNotNull { tEl ->
                val to = tEl as? JsonObject ?: return@mapNotNull null
                ArtistListeningTopTrack(
                    title = to["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    album = to["album"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    playCount = to["play_count"]?.jsonPrimitive?.intOrNull ?: 0,
                    trackId = to["track_id"]?.jsonPrimitive?.intOrNull,
                    albumId = to["album_id"]?.jsonPrimitive?.intOrNull,
                    thumbUrl = to["thumb_url"]?.jsonPrimitive?.contentOrNull,
                )
            }.orEmpty()
            ArtistListeningStats(
                playCount = lObj["play_count"]?.jsonPrimitive?.intOrNull ?: 0,
                plays30d = lObj["plays_30d"]?.jsonPrimitive?.intOrNull ?: 0,
                rank = lObj["rank"]?.jsonPrimitive?.intOrNull,
                artistsPlayed = lObj["artists_played"]?.jsonPrimitive?.intOrNull,
                firstPlayed = lObj["first_played"]?.jsonPrimitive?.contentOrNull,
                lastPlayed = lObj["last_played"]?.jsonPrimitive?.contentOrNull,
                months = months,
                topTracks = topTracks,
            )
        }

    // ── Up Next & Video Playlists ────────────────────────────────────────────

    suspend fun fetchUpNext(itemType: String, itemId: String, limit: Int = 20): MusicApiResult<UpNextResponse> =
        getJson("$base/api/player/up-next/$itemType/$itemId?limit=$limit") { body ->
            json.decodeFromString<UpNextResponse>(body)
        }

    suspend fun fetchVideoPlaylists(): MusicApiResult<List<VideoPlaylistSummary>> =
        getJson("$base/api/player/video-playlists") { body ->
            json.decodeFromString<VideoPlaylistsEnvelope>(body).playlists
        }

    suspend fun fetchVideoPlaylist(playlistId: Int): MusicApiResult<VideoPlaylistDetail?> =
        getJson("$base/api/player/video-playlists/$playlistId") { body ->
            json.decodeFromString<VideoPlaylistEnvelope>(body).playlist
        }

    suspend fun createVideoPlaylist(
        name: String,
        description: String = "",
        items: List<VideoPlaylistEntry> = emptyList(),
    ): MusicApiResult<VideoPlaylistDetail?> = withContext(Dispatchers.IO) {
        val bodyStr = json.encodeToString(
            CreateVideoPlaylistRequest.serializer(),
            CreateVideoPlaylistRequest(name = name, description = description, items = items),
        )
        val req = Request.Builder()
            .url("$base/api/player/video-playlists")
            .post(bodyStr.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body ->
            json.decodeFromString<VideoPlaylistEnvelope>(body).playlist
        }
    }

    suspend fun addVideoPlaylistItem(
        playlistId: Int,
        item: VideoPlaylistEntry,
    ): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val bodyStr = json.encodeToString(VideoPlaylistEntry.serializer(), item)
        val req = Request.Builder()
            .url("$base/api/player/video-playlists/$playlistId/items")
            .post(bodyStr.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { Unit }
    }

    suspend fun removeVideoPlaylistItem(
        playlistId: Int,
        entryId: Int,
    ): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$base/api/player/video-playlists/$playlistId/items/$entryId")
            .delete()
            .build()
        execute(req) { Unit }
    }

    suspend fun deleteVideoPlaylist(playlistId: Int): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$base/api/player/video-playlists/$playlistId")
            .delete()
            .build()
        execute(req) { Unit }
    }

    // ── HLS VOD Transcoding & Quality Switching ──────────────────────────────

    suspend fun fetchHlsCapabilities(): MusicApiResult<HlsCapabilities> =
        getJson("$base/api/player/hls/capabilities") { body ->
            json.decodeFromString<HlsCapabilities>(body)
        }

    suspend fun startHlsVod(
        kind: String,
        itemId: Int,
        quality: String = "original",
        startS: Double = 0.0,
        audioIndex: Int = 0,
        replaceSessionId: String? = null,
        hdrSupported: Boolean = false,
    ): MusicApiResult<HlsVodSession> = withContext(Dispatchers.IO) {
        val bodyStr = json.encodeToString(
            HlsStartRequest.serializer(),
            HlsStartRequest(
                kind = kind,
                id = itemId,
                quality = quality,
                startS = startS,
                audio = audioIndex,
                replaceSessionId = replaceSessionId,
                hdrSupported = hdrSupported,
            ),
        )
        val req = Request.Builder()
            .url("$base/api/player/hls/start")
            .post(bodyStr.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { body ->
            val env = json.decodeFromString<HlsStartEnvelope>(body)
            env.session ?: throw IllegalStateException(env.error ?: "Failed to start HLS session")
        }
    }

    suspend fun stopHlsVod(sessionId: String): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$base/api/player/hls/${encodeSeg(sessionId)}")
            .delete()
            .build()
        execute(req) { Unit }
    }

    fun resolveServerPath(path: String): String =
        if (path.startsWith("http://", ignoreCase = true) || path.startsWith("https://", ignoreCase = true)) {
            path
        } else {
            "$base${if (path.startsWith("/")) path else "/$path"}"
        }

    // ── Video Trickplay Seek Thumbnails ──────────────────────────────────────

    suspend fun fetchTrickplay(kind: String, itemId: Int): MusicApiResult<TrickplayManifest?> =
        getJson("$base/api/analysis/video/${encodeSeg(kind)}/$itemId/trickplay") { body ->
            val env = json.decodeFromString<TrickplayEnvelope>(body)
            if (env.available) env.manifest else null
        }

    fun trickplaySpriteUrl(kind: String, itemId: Int, spriteIndex: Int): String =
        "$base/api/analysis/video/${encodeSeg(kind)}/$itemId/trickplay/$spriteIndex.jpg"

    // ── Real Live TV (HDHomeRun / IPTV / M3U) ────────────────────────────────

    suspend fun fetchLiveTvChannels(): MusicApiResult<List<LiveTvChannel>> =
        getJson("$base/api/live/channels") { body ->
            json.decodeFromString<LiveTvChannelsEnvelope>(body).channels
        }

    suspend fun fetchLiveTvPrograms(startTs: Long, endTs: Long): MusicApiResult<Map<String, List<LiveTvProgram>>> =
        getJson("$base/api/live/programs?start=$startTs&end=$endTs") { body ->
            json.decodeFromString<LiveTvProgramsEnvelope>(body).programs
        }

    /** the tune waits on the server for the channel's first playlist, up to
     *  the admin's startup timeout (at most 120 s), and answers then: okhttp's
     *  10 s read timeout gave up first on a cold converted channel (#2698) */
    private val tuneClient by lazy {
        pinnedAuthenticatedClient.newBuilder()
            .readTimeout(130, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(140, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    suspend fun tuneLiveTvChannel(channelId: String): MusicApiResult<LiveTvTuneSession> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$base/api/live/tune/${encodeSeg(channelId)}")
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req, tuneClient) { body ->
            val env = json.decodeFromString<LiveTvTuneEnvelope>(body)
            env.session ?: throw IllegalStateException(env.message ?: env.error ?: "Could not tune live channel")
        }
    }

    suspend fun leaveLiveTvChannel(channelId: String): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$base/api/live/leave/${encodeSeg(channelId)}")
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { Unit }
    }

    suspend fun heartbeatLiveTvChannel(channelId: String): MusicApiResult<Unit> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$base/api/live/heartbeat/${encodeSeg(channelId)}")
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(req) { Unit }
    }

    private suspend fun <T> getJson(url: String, parser: (String) -> T): MusicApiResult<T> =
        withContext(Dispatchers.IO) {
            execute(Request.Builder().url(url).get().build(), parser)
        }

    /** [getJson] whose http call is cancelled with the coroutine (a blocking execute ran on to the end) */
    private suspend fun <T> getJsonCancellable(url: String, parser: (String) -> T): MusicApiResult<T> =
        kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            val call = pinnedAuthenticatedClient.newCall(Request.Builder().url(url).get().build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                    if (cont.isActive) cont.resumeWith(Result.success(MusicApiResult.Error(e.message ?: "Unable to reach SoulSync server")))
                }

                // parsed here, on okhttp's thread: nothing heavy reaches the main thread
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    val result = try {
                        response.use { readResponse(it, parser) }
                    } catch (e: Exception) {
                        MusicApiResult.Error(e.message ?: "Unable to reach SoulSync server")
                    }
                    if (cont.isActive) cont.resumeWith(Result.success(result))
                }
            })
        }

    private fun <T> readResponse(response: okhttp3.Response, parser: (String) -> T): MusicApiResult<T> {
        val body = response.body?.string().orEmpty()
        return when {
            response.isSuccessful -> MusicApiResult.Success(parser(body))
            response.code == 401 && net.ssync.network.isRevocation(body) -> MusicApiResult.DeviceRevoked
            response.code == 401 -> MusicApiResult.Error("Not signed in to SoulSync. Pick your profile again.")
            else -> MusicApiResult.Error("Server returned HTTP ${response.code}")
        }
    }

    private fun <T> execute(request: Request, parser: (String) -> T): MusicApiResult<T> =
        execute(request, pinnedAuthenticatedClient, parser)

    private fun <T> execute(request: Request, client: OkHttpClient, parser: (String) -> T): MusicApiResult<T> {
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> MusicApiResult.Success(parser(body))
                    response.code == 401 && net.ssync.network.isRevocation(body) -> MusicApiResult.DeviceRevoked
                    response.code == 401 -> MusicApiResult.Error("Not signed in to SoulSync. Pick your profile again.")
                    else -> MusicApiResult.Error("Server returned HTTP ${response.code}")
                }
            }
        } catch (e: Exception) {
            MusicApiResult.Error(e.message ?: "Unable to reach SoulSync server")
        }
    }

    /** like [execute], but a refusal reads as the server's own words */
    private fun <T> executeSaying(request: Request, useErrorField: Boolean = false, parser: (String) -> T): MusicApiResult<T> {
        return try {
            pinnedAuthenticatedClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> MusicApiResult.Success(parser(body))
                    response.code == 401 && net.ssync.network.isRevocation(body) -> MusicApiResult.DeviceRevoked
                    response.code == 401 -> MusicApiResult.Error("Not signed in to SoulSync. Pick your profile again.")
                    else -> MusicApiResult.Error(
                        runCatching {
                            json.decodeFromString<ErrorEnvelope>(body).let { e ->
                                e.message?.takeIf { it.isNotBlank() } ?: e.error.takeIf { useErrorField }
                            }
                        }.getOrNull()
                            ?.takeIf { it.isNotBlank() } ?: "Server returned HTTP ${response.code}",
                    )
                }
            }
        } catch (e: Exception) {
            MusicApiResult.Error(e.message ?: "Unable to reach SoulSync server")
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        /** saved one by one (saveLanguage), never along with the rest */
        private val LANGUAGE_KEYS = setOf("audio_language", "subtitle_language", "subtitles")
    }
}

private fun <T> MusicApiResult<LibPage<T>>.items(): MusicApiResult<List<T>> = when (this) {
    is MusicApiResult.Success -> MusicApiResult.Success(data.items)
    is MusicApiResult.Error -> this
    MusicApiResult.DeviceRevoked -> MusicApiResult.DeviceRevoked
}

/** what an album with no title in the library is called on screen */
const val UNTITLED_ALBUM = "Untitled album"

/** the answers an older server gives for /api/links (no route there yet) */
internal fun linksMissing(message: String): Boolean =
    "HTTP 404" in message || "HTTP 405" in message || message.contains("Paired devices can't use this", ignoreCase = true)

/**
 * a channel preview's answer: programs are rows in the order `fields` names
 * them (the /guide/schedule shape), start and end in seconds after `base_s`
 */
internal fun parseChannelPreview(root: JsonObject): ChannelPreview {
    fun prim(e: JsonElement?) = e as? kotlinx.serialization.json.JsonPrimitive
    val base = prim(root["base_s"])?.contentOrNull?.toDoubleOrNull()?.toLong() ?: 0L
    val fields = (root["fields"] as? JsonArray)?.mapNotNull { prim(it)?.contentOrNull }
        ?: listOf("start", "end", "type", "id", "detail_id", "title", "subtitle", "art", "premiere")
    fun at(name: String) = fields.indexOf(name)
    val iStart = at("start"); val iEnd = at("end"); val iType = at("type")
    val iTitle = at("title"); val iSub = at("subtitle"); val iArt = at("art")
    val programs = (root["programs"] as? JsonArray).orEmpty().mapNotNull { el ->
        val row = el as? JsonArray ?: return@mapNotNull null
        fun cell(i: Int) = if (i in row.indices) prim(row[i])?.contentOrNull else null
        val start = cell(iStart)?.toDoubleOrNull() ?: return@mapNotNull null
        val end = cell(iEnd)?.toDoubleOrNull() ?: return@mapNotNull null
        ChannelPreviewProgram(
            startSec = base + start.toLong(),
            endSec = base + end.toLong(),
            type = cell(iType).orEmpty(),
            title = cell(iTitle).orEmpty(),
            subtitle = cell(iSub)?.takeIf { it.isNotBlank() },
            art = cell(iArt)?.takeIf { it.isNotBlank() },
        )
    }
    return ChannelPreview(
        count = prim(root["count"])?.contentOrNull?.toIntOrNull() ?: 0,
        hours = prim(root["hours"])?.contentOrNull?.toDoubleOrNull() ?: 0.0,
        blurb = prim(root["blurb"])?.contentOrNull.orEmpty(),
        programs = programs,
    )
}
