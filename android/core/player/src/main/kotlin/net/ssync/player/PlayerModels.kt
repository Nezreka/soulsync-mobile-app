package net.ssync.player

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

// ── Progress & Continue Watching ──────────────────────────────────────────────

@Serializable
data class ProgressMeta(
    val title: String? = null,
    val subtitle: String? = null,
    val artwork: String? = null,
    val backdrop: String? = null,
    val href: String? = null,
    @SerialName("parent_id")
    val parentId: String? = null,
    @SerialName("parent_title")
    val parentTitle: String? = null,
    /** a watch party's finish-together start point, in seconds (core/player/parties.py); the server
     *  drops it once the party starts. progress saves never set it */
    @SerialName("start_at")
    val startAt: Double? = null,
)

@Serializable
data class FriendPlace(val id: Int, val name: String = "", val online: Boolean = false)

@Serializable
data class FriendsResponse(val friends: List<FriendPlace> = emptyList())

/** may titles be copied from a friend's server to yours: off, ask (they say yes each time) or auto */
@Serializable
data class CopyingHere(val copies: String = "off", val kinds: List<String> = emptyList()) {
    val on get() = copies != "off"

    /** a show comes as its episodes, an album as its songs */
    fun offers(kind: String): Boolean = when (kind) {
        "show", "season" -> "episode"
        "album" -> "track"
        else -> kind
    } in kinds
}

/** what came of asking, counted in movies, episodes or songs. [have]: here already */
@Serializable
data class CopyOutcome(val asked: Int = 0, val started: Int = 0, val refused: Int = 0, val have: Int = 0)

@Serializable
data class SharedHere(val movies: Boolean = false, val tv: Boolean = false, val music: Boolean = false)

@Serializable
data class ProgressRow(
    @SerialName("item_type")
    val itemType: String,
    @SerialName("item_id")
    val itemId: String,
    @SerialName("position_seconds")
    val positionSeconds: Double = 0.0,
    @SerialName("duration_seconds")
    val durationSeconds: Double? = null,
    val finished: Boolean = false,
    val meta: ProgressMeta? = null,
    @SerialName("updated_at")
    val updatedAt: String? = null,
    /**
     * the server's pick by card shape (core/player/card_art.py, #2819): a wide
     * card draws landscapeUrl (an episode's show banner, its logo on a clean
     * backdrop, else its still; a movie's backdrop), a tall one posterUrl.
     * null on an older server, or
     * when there is none
     */
    @SerialName("landscape_url")
    val landscapeUrl: String? = null,
    @SerialName("poster_url")
    val posterUrl: String? = null,
    /** where it is, when that's a friend's server: its number means nothing here */
    val friend: FriendPlace? = null,
) {
    val progressFraction: Float
        get() {
            val dur = durationSeconds ?: return 0f
            if (dur <= 0.0) return 0f
            return (positionSeconds / dur).toFloat().coerceIn(0f, 1f)
        }
}

@Serializable
internal data class ContinueResponse(
    val items: List<ProgressRow> = emptyList(),
)

data class PlayableDecision(
    val url: String,
    val needsTranscode: Boolean,
    val durationMs: Long = 0L,
    /** the library file that plays (two copies of one movie are two files), null when the server doesn't say */
    val fileId: String? = null,
    /** auto quality: what the server picked (null: asked for a fixed quality) */
    val auto: AutoPick? = null,
    /** auto quality: converting a 4k file needs the person's word first */
    val needsChoice: FourKQuestion? = null,
    /** the quality badges the hud shows (null: the server sent none) */
    val quality: PlayQuality? = null,
    /** the converter's signed address, for the quality menu (null: a server without it) */
    val converterUrl: String? = null,
    /** the tracks to start with (null: an older server, or the file's only language is yours) */
    val pick: TrackPick? = null,
    /** how loud the film is (null: not measured yet) */
    val loudness: FilmLoudness? = null,
    /** the converter can bring voices up (?voices=1) */
    val makesFilmSound: Boolean = false,
)

/**
 * the converter as VOD HLS (/index.m3u8 on its signed address): the whole item
 * in one playlist, so the player seeks inside it. a quality is ?q=, an audio
 * track ?audio=. the older /api/player/hls sessions were restarted by the
 * server on every seek.
 */
object ConverterHls {
    /** the signed converter address in a playable answer, when it answers as hls too */
    fun from(streamTranscodeUrl: String?, tokenTranscodeHls: Boolean, base: String): String? {
        val u = streamTranscodeUrl?.takeIf { tokenTranscodeHls && "/api/player/token-transcode/" in it && "ct=" in it } ?: return null
        return if (u.startsWith("/")) base.trimEnd('/') + u else u
    }

    fun playlist(converterUrl: String, quality: String, audioIndex: Int, burn: Int? = null, voices: Boolean = false): String {
        val path = converterUrl.substringBefore('?').removeSuffix("/start")
        val kept = converterUrl.substringAfter('?', "").split('&')
            .filter { it.isNotEmpty() && it.substringBefore('=') !in setOf("q", "t", "audio", "burn", "voices") }
        val picks = listOf("q=$quality") + (if (audioIndex > 0) listOf("audio=$audioIndex") else emptyList()) +
            listOfNotNull(burn?.let { "burn=$it" }, if (voices) "voices=1" else null)
        return "$path/index.m3u8?" + (picks + kept).joinToString("&")
    }
}

// ── Video Catalog (Movies, TV, Recent Episodes, YouTube) ─────────────────────

@Serializable
data class CatalogMovie(
    val id: Int,
    val title: String,
    val year: Int? = null,
    @SerialName("runtime_seconds")
    val runtimeSeconds: Int? = null,
    @SerialName("content_rating")
    val contentRating: String? = null,
    val rating: Double? = null,
    val genres: List<String> = emptyList(),
    @SerialName("added_at")
    val addedAt: String? = null,
    @SerialName("has_poster")
    val hasPoster: Boolean = false,
    @SerialName("has_backdrop")
    val hasBackdrop: Boolean = false,
    val studio: String? = null,
    @SerialName("tmdb_id")
    val tmdbId: Int? = null,
    @SerialName("collection_id")
    val collectionId: Int? = null,
    val collection: String? = null,
    /** the library its files sit in (a title in no library folder is in the main one) */
    @SerialName("library_id")
    val libraryId: Int? = null,
    /** where this profile is in it (core/player/watched_overlay.with_place): 0 unless part watched */
    @SerialName("position_seconds")
    val positionSeconds: Double = 0.0,
    @SerialName("duration_seconds")
    val durationSeconds: Int? = null,
    val watched: Boolean = false,
) {
    /** the card's bar, like a youtube video's */
    val progress: Float? get() = ytProgress(positionSeconds, durationSeconds, watched)

    /**
     * Two rows are the same title in the same state. Written out, and without
     * walking the genre list: the interface compares whole catalogs (a
     * `remember` keyed on the movie list, a state being set) and the
     * generated equals walked every field of every film including its genres,
     * allocating an iterator for each. On a library of thousands of films
     * that was about a third of all CPU time while moving around a TV page.
     */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CatalogMovie) return false
        return id == other.id && year == other.year && runtimeSeconds == other.runtimeSeconds &&
            hasPoster == other.hasPoster && hasBackdrop == other.hasBackdrop &&
            tmdbId == other.tmdbId && collectionId == other.collectionId && libraryId == other.libraryId &&
            rating == other.rating && genres.size == other.genres.size &&
            title == other.title && addedAt == other.addedAt && contentRating == other.contentRating &&
            studio == other.studio
    }

    override fun hashCode(): Int = id
}

@Serializable
data class CatalogShow(
    val id: Int,
    val title: String,
    val year: Int? = null,
    val network: String? = null,
    @SerialName("content_rating")
    val contentRating: String? = null,
    val rating: Double? = null,
    val genres: List<String> = emptyList(),
    @SerialName("added_at")
    val addedAt: String? = null,
    @SerialName("has_poster")
    val hasPoster: Boolean = false,
    @SerialName("has_backdrop")
    val hasBackdrop: Boolean = false,
    @SerialName("episode_count")
    val episodeCount: Int = 0,
    @SerialName("tmdb_id")
    val tmdbId: Int? = null,
    val episodes: List<kotlinx.serialization.json.JsonArray> = emptyList(),
    @SerialName("library_id")
    val libraryId: Int? = null,
) {
    /** the same title in the same state, without walking its genres or its episode sample (see CatalogMovie.equals) */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CatalogShow) return false
        return id == other.id && year == other.year && episodeCount == other.episodeCount &&
            hasPoster == other.hasPoster && hasBackdrop == other.hasBackdrop &&
            tmdbId == other.tmdbId && libraryId == other.libraryId && rating == other.rating &&
            genres.size == other.genres.size && episodes.size == other.episodes.size &&
            title == other.title && addedAt == other.addedAt && contentRating == other.contentRating &&
            network == other.network
    }

    override fun hashCode(): Int = id
}

data class CatalogShowEpisode(
    val id: Int,
    val season: Int,
    val episode: Int,
    val seconds: Int,
    val title: String?,
    /** it has its own still (newer servers, #2819) */
    val hasStill: Boolean = false,
)

@Serializable
data class CatalogRecentEpisode(
    val id: Int,
    /** on a show's newest row: how many of its episodes landed (the list carries ten at most) */
    @SerialName("new_in_show")
    val newInShow: Int? = null,
    @SerialName("show_id")
    val showId: Int,
    @SerialName("show_title")
    val showTitle: String = "",
    @SerialName("season_number")
    val seasonNumber: Int = 1,
    @SerialName("episode_number")
    val episodeNumber: Int = 1,
    val title: String? = null,
    @SerialName("has_still")
    val hasStill: Boolean = false,
    @SerialName("added_at")
    val addedAt: String? = null,
    @SerialName("runtime_seconds")
    val runtimeSeconds: Int? = null,
    @SerialName("season_id")
    val seasonId: Int? = null,
    @SerialName("has_season_poster")
    val hasSeasonPoster: Boolean = false,
    @SerialName("air_date")
    val airDate: String? = null,
    val overview: String? = null,
    /** where this profile is in it (core/player/watched_overlay.with_place): 0 unless part watched */
    @SerialName("position_seconds")
    val positionSeconds: Double = 0.0,
    @SerialName("duration_seconds")
    val durationSeconds: Int? = null,
    val watched: Boolean = false,
    /** the server's pick by card shape (#2819): the show's banner (its logo on a clean backdrop), else the still; season, else show poster */
    @SerialName("landscape_url")
    val landscapeUrl: String? = null,
    @SerialName("poster_url")
    val posterUrl: String? = null,
) {
    /** the card's bar, like a youtube video's */
    val progress: Float? get() = ytProgress(positionSeconds, durationSeconds, watched)
}

/** a home video the guide may schedule (only home libraries switched into the guide, guide=1) */
@Serializable
data class CatalogHome(
    val id: String,
    val title: String = "",
    @SerialName("duration_s")
    val durationS: Double = 0.0,
    @SerialName("thumb_url")
    val thumbUrl: String? = null,
    val album: String = "",
    @SerialName("filmed_at")
    val filmedAt: String? = null,
)

@Serializable
data class CatalogYoutube(
    val id: String,
    @SerialName("youtube_id")
    val youtubeId: String = id,
    val title: String = "",
    @SerialName("duration_seconds")
    val durationSeconds: Int? = null,
    @SerialName("published_at")
    val publishedAt: String? = null,
    @SerialName("thumbnail_url")
    val thumbnailUrl: String? = null,
    @SerialName("channel_id")
    val channelId: String? = null,
    @SerialName("channel_title")
    val channelTitle: String? = null,
    @SerialName("channel_avatar")
    val channelAvatar: String? = null,
    @SerialName("season_poster")
    val seasonPoster: String? = null,
    @SerialName("view_count")
    val viewCount: Long? = null,
    val quality: String? = null,
    @SerialName("added_at")
    val addedAt: String? = null,
    /** where this profile is in it, 0 when not started or finished (core/player/youtube.with_progress) */
    @SerialName("position_seconds")
    val positionSeconds: Double = 0.0,
    val watched: Boolean = false,
) {
    /** the card's bar, like a movie's */
    val progress: Float? get() = ytProgress(positionSeconds, durationSeconds, watched)
}

/** a youtube card's bar: part watched only. a finished one gets the check
 *  instead, and no length means no bar rather than a wrong one */
fun ytProgress(positionSeconds: Double, durationSeconds: Int?, watched: Boolean): Float? {
    if (watched || positionSeconds <= 0.0) return null
    val dur = durationSeconds?.takeIf { it > 0 } ?: return null
    return (positionSeconds / dur).toFloat().coerceIn(0f, 1f)
}

@Serializable
data class VideoCatalogKinds(
    val movies: Boolean = true,
    val shows: Boolean = true,
    val youtube: Boolean = true,
)

/**
 * a video library as the player lists it (SoulSync core/player/libraries.py).
 * one with [ownPage] has its own entry in the sidebar and its own page; the
 * rest are part of Movies / TV Shows. a library an admin hid from this
 * profile is never sent.
 */
@Serializable
data class PlayerLibrary(
    val id: Int,
    /** "movie" | "show" | "home" */
    val kind: String = "movie",
    val name: String = "",
    @SerialName("own_page")
    val ownPage: Boolean = false,
    val main: Boolean = false,
    /** the live guide plays its titles (home videos default to no) */
    @SerialName("in_guide")
    val inGuide: Boolean = kind != "home",
    /** a 4K library, as the server sees it (its name or a folder says so); null from an older server */
    val uhd: Boolean? = null,
) {
    /** a home videos library always has a page of its own: it isn't part of Movies or TV Shows */
    val hasOwnPage: Boolean get() = ownPage || kind == "home"
}

@Serializable
internal data class PlayerLibrariesResponse(val libraries: List<PlayerLibrary> = emptyList())

@Serializable
data class VideoCatalog(
    val movies: List<CatalogMovie> = emptyList(),
    val shows: List<CatalogShow> = emptyList(),
    @SerialName("recent_episodes")
    val recentEpisodes: List<CatalogRecentEpisode> = emptyList(),
    val youtube: List<CatalogYoutube> = emptyList(),
    val kinds: VideoCatalogKinds = VideoCatalogKinds(),
    val libraries: List<PlayerLibrary> = emptyList(),
    /** home videos in the guide's pool (guide=1 only) */
    val home: List<CatalogHome> = emptyList(),
    /** what this profile has watched, for the cards' check (core/player/watched_overlay.py) */
    val watched: CatalogWatched = CatalogWatched(),
) {
    /** the ids of the libraries that have a page of their own */
    val ownPageLibraryIds: Set<Int> get() = libraries.filter { it.hasOwnPage }.map { it.id }.toSet()
}

/** the watched titles among the catalog's: every movie, the recent episodes, the youtube downloads */
@Serializable
data class CatalogWatched(
    val movie: List<String> = emptyList(),
    val episode: List<String> = emptyList(),
    val youtube: List<String> = emptyList(),
) {
    @kotlinx.serialization.Transient
    val movies: Set<String> = movie.toSet()

    @kotlinx.serialization.Transient
    val episodes: Set<String> = episode.toSet()

    @kotlinx.serialization.Transient
    val youtubeIds: Set<String> = youtube.toSet()
}

@Serializable
data class HomeDiskSnapshot(
    val baseUrl: String,
    val continueItems: List<ProgressRow> = emptyList(),
    val catalog: VideoCatalog = VideoCatalog(),
    val studioCollections: List<StudioCollection> = emptyList(),
    val homeLayout: HomeLayout = HomeLayout(),
    val layoutShared: Boolean = true,
    /** Recently Added Music, so a cold start shows the last one at once */
    val albums: List<LibAlbum> = emptyList(),
) {
    companion object {
        private val codec = kotlinx.serialization.json.Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
        }

        private val ahead = java.util.concurrent.atomic.AtomicReference<java.util.concurrent.FutureTask<HomeDiskSnapshot?>?>()

        private fun decode(cacheDir: java.io.File): HomeDiskSnapshot? = runCatching {
            val file = java.io.File(cacheDir, "home_snapshot_v1.json")
            if (file.exists()) codec.decodeFromString(serializer(), file.readText()) else null
        }.getOrNull()

        /** start reading while the logo is up: a big library's took long enough to leave an empty page after it */
        fun readAhead(cacheDir: java.io.File) {
            val job = java.util.concurrent.FutureTask { decode(cacheDir) }
            if (ahead.compareAndSet(null, job)) kotlin.concurrent.thread(name = "home-ahead", isDaemon = true) { job.run() }
        }

        fun read(cacheDir: java.io.File, baseUrl: String): HomeDiskSnapshot? = runCatching {
            val snap = ahead.getAndSet(null)?.get() ?: decode(cacheDir) ?: return null
            if (snap.baseUrl == baseUrl && (snap.catalog.movies.isNotEmpty() || snap.catalog.shows.isNotEmpty())) snap else null
        }.getOrNull()

        /** another profile: its home isn't this one's */
        fun clear(cacheDir: java.io.File) {
            ahead.set(null)
            runCatching { java.io.File(cacheDir, "home_snapshot_v1.json").delete() }
        }

        fun write(cacheDir: java.io.File, snap: HomeDiskSnapshot) {
            ahead.set(null)
            runCatching {
                val tmp = java.io.File(cacheDir, "home_snapshot_v1.json.tmp")
                val target = java.io.File(cacheDir, "home_snapshot_v1.json")
                tmp.writeText(codec.encodeToString(serializer(), snap))
                tmp.renameTo(target)
            }
        }
    }
}

// ── Movie & TV Detail ────────────────────────────────────────────────────────

@Serializable
data class CastMember(
    val name: String,
    val character: String? = null,
    val photo: String? = null,
    @SerialName("tmdb_id")
    val tmdbId: Int? = null,
)

@Serializable
data class CrewMember(
    val name: String,
    val job: String = "",
    @SerialName("tmdb_id")
    val tmdbId: Int? = null,
    val photo: String? = null,
)

@Serializable
data class MovieDetail(
    val id: Int,
    val title: String,
    /** the name Settings picks to show (#2367); the client swaps it into title */
    @SerialName("display_title") val displayTitle: String? = null,
    /** the title's wordmark art, when the library has one: drawn in place of the title text */
    val logo: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val tagline: String? = null,
    @SerialName("content_rating")
    val contentRating: String? = null,
    val rating: Double? = null,
    val genres: List<String> = emptyList(),
    @SerialName("runtime_minutes")
    @Serializable(with = LenientIntSerializer::class)
    val runtimeMinutes: Int? = null,
    @SerialName("has_poster")
    val hasPoster: Boolean = false,
    @SerialName("has_backdrop")
    val hasBackdrop: Boolean = false,
    val studio: String? = null,
    val cast: List<CastMember> = emptyList(),
    val crew: List<CrewMember> = emptyList(),
    val watched: Boolean? = null,
    /** outside scores the server keeps (omdb): shown beside tmdb's on the detail page */
    @SerialName("imdb_rating")
    val imdbRating: Double? = null,
    @SerialName("rt_rating")
    @Serializable(with = LenientIntSerializer::class)
    val rtRating: Int? = null,
    @Serializable(with = LenientIntSerializer::class)
    val metacritic: Int? = null,
    /** every copy of the film, best first: the detail page's quality chips and file info */
    val files: List<DetailMediaFile> = emptyList(),
    @SerialName("subtitle_langs")
    val subtitleLangs: List<String> = emptyList(),
)

/** one file of a movie (database/video_database.py movie_detail "files") */
@Serializable
data class DetailMediaFile(
    @Serializable(with = LenientStringSerializer::class)
    val resolution: String? = null,
    @SerialName("video_codec")
    val videoCodec: String? = null,
    @SerialName("audio_codec")
    val audioCodec: String? = null,
    @SerialName("audio_channels")
    @Serializable(with = LenientIntSerializer::class)
    val audioChannels: Int? = null,
    @SerialName("dynamic_range")
    val dynamicRange: String? = null,
    @Serializable(with = LenientIntSerializer::class)
    val atmos: Int? = null,
    @SerialName("audio_languages")
    val audioLanguages: String? = null,
    @SerialName("size_bytes")
    @Serializable(with = LenientLongSerializer::class)
    val sizeBytes: Long? = null,
)

@Serializable
data class DetailEpisode(
    val id: Int,
    @SerialName("episode_number")
    val episodeNumber: Int,
    val title: String? = null,
    val overview: String? = null,
    @SerialName("air_date")
    val airDate: String? = null,
    @SerialName("runtime_minutes")
    @Serializable(with = LenientIntSerializer::class)
    val runtimeMinutes: Int? = null,
    @SerialName("has_still")
    val hasStill: Boolean = false,
    val owned: Boolean = true,
    /** a missing episode already asked for: its wishlist status, or "requested" */
    val wanted: String? = null,
    val rating: Double? = null,
    val watched: Boolean? = null,
    val resolution: String? = null,
    /** the card's watched bar (a youtube video's place); not from the server */
    @kotlinx.serialization.Transient
    val progress: Float? = null,
    /** this profile's place, from the show page (api/video/detail._episode_places):
     *  a part-watched episode's bar, like Home's recently added ones */
    @SerialName("position_seconds")
    val positionSeconds: Double = 0.0,
    @SerialName("duration_seconds")
    val durationSeconds: Double? = null,
) {
    /** the bar to draw: a youtube episode's own, else its place on the server */
    val bar: Float? get() = progress ?: ytProgress(positionSeconds, durationSeconds?.toInt(), watched == true)
}

@Serializable
data class DetailSeason(
    val id: Int = 0,
    @SerialName("season_number")
    val seasonNumber: Int,
    val title: String? = null,
    @SerialName("has_poster")
    val hasPoster: Boolean = false,
    @SerialName("episode_total")
    val episodeTotal: Int = 0,
    @SerialName("episode_owned")
    val episodeOwned: Int = 0,
    val episodes: List<DetailEpisode> = emptyList(),
)

@Serializable
data class ShowDetail(
    val id: Int,
    val title: String,
    /** the name Settings picks to show (#2367); the client swaps it into title */
    @SerialName("display_title") val displayTitle: String? = null,
    /** the title's wordmark art, when the library has one: drawn in place of the title text */
    val logo: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val tagline: String? = null,
    @SerialName("content_rating")
    val contentRating: String? = null,
    val rating: Double? = null,
    val genres: List<String> = emptyList(),
    val network: String? = null,
    @SerialName("has_poster")
    val hasPoster: Boolean = false,
    @SerialName("has_backdrop")
    val hasBackdrop: Boolean = false,
    val cast: List<CastMember> = emptyList(),
    val crew: List<CrewMember> = emptyList(),
    val seasons: List<DetailSeason> = emptyList(),
    /** the server's pick of what to watch next (database/video_database.py show_next_up):
     *  the part-watched one to resume, else the one after the last watched */
    @SerialName("next_up")
    val nextUp: ShowNextUp? = null,
    /** outside scores the server keeps (omdb): shown beside tmdb's on the detail page */
    @SerialName("imdb_rating")
    val imdbRating: Double? = null,
    @SerialName("rt_rating")
    @Serializable(with = LenientIntSerializer::class)
    val rtRating: Int? = null,
    @Serializable(with = LenientIntSerializer::class)
    val metacritic: Int? = null,
)

@Serializable
data class ShowNextUp(
    @SerialName("episode_id")
    val episodeId: Int? = null,
    @SerialName("season_number")
    val seasonNumber: Int,
    @SerialName("episode_number")
    val episodeNumber: Int,
    val resume: Boolean = false,
    @SerialName("view_offset_ms")
    val viewOffsetMs: Long = 0L,
)

// ── Music (Library v2 & Playlists & Lyrics) ──────────────────────────────────

@Serializable
data class LibArtist(
    val id: Int,
    val name: String = "",
    @SerialName("image_url")
    val imageUrl: String? = null,
    @SerialName("remote_image_url")
    val remoteImageUrl: String? = null,
    val genres: List<String> = emptyList(),
    @SerialName("album_count")
    val albumCount: Int = 0,
    @SerialName("track_count")
    val trackCount: Int = 0,
)

@Serializable
data class RecentAlbumsEnvelope(
    val albums: List<LibAlbum> = emptyList(),
)

@Serializable
data class LibAlbum(
    val id: Int,
    val title: String = "",
    @SerialName("album_type")
    val albumType: String? = null,
    val year: Int? = null,
    @SerialName("image_url")
    val imageUrl: String? = null,
    @SerialName("remote_image_url")
    val remoteImageUrl: String? = null,
    @SerialName("artist_id")
    val artistId: Int? = null,
    @SerialName("artist_name")
    val artistName: String? = null,
    @SerialName("track_count")
    val trackCount: Int = 0,
    @SerialName("tracks_present")
    val tracksPresent: Int = 0,
    /** "discography": a release the artist has that nobody added here */
    val origin: String? = null,
) {
    /** something of it is in the library */
    val isHere: Boolean get() = origin != "discography" || tracksPresent > 0
}

@Serializable
data class LibArtistAbout(
    val bio: String? = null,
    val tags: List<String> = emptyList(),
)

@Serializable
data class LibArtistDetail(
    val id: Int,
    val name: String = "",
    @SerialName("image_url")
    val imageUrl: String? = null,
    @SerialName("remote_image_url")
    val remoteImageUrl: String? = null,
    val summary: String? = null,
    val about: LibArtistAbout? = null,
    val genres: List<String> = emptyList(),
    val style: String? = null,
    val mood: String? = null,
    val label: String? = null,
    @SerialName("total_size_bytes")
    val totalSizeBytes: Long = 0L,
    val albums: List<LibAlbum> = emptyList(),
    val eps: List<LibAlbum> = emptyList(),
    val singles: List<LibAlbum> = emptyList(),
    @SerialName("appears_on")
    val appearsOn: List<LibAlbum> = emptyList(),
    /** the releases that aren't in the library, for a profile that plays those (resolve): "pending" while they're looked up */
    val listing: TracklistSync? = null,
) {
    val isListingPending: Boolean get() = listing?.status == "pending"

    /** each shelf with what's in the library first, then what isn't */
    fun inPageOrder(): LibArtistDetail {
        fun List<LibAlbum>.hereFirst() = sortedByDescending { it.isHere }
        return copy(albums = albums.hereFirst(), eps = eps.hereFirst(), singles = singles.hereFirst(), appearsOn = appearsOn.hereFirst())
    }
}

@Serializable
data class LibTrackFile(
    val format: String? = null,
    @Serializable(with = LenientIntSerializer::class)
    val bitrate: Int? = null,
    @SerialName("quality_tier")
    val qualityTier: String? = null,
)

@Serializable
data class LibTrack(
    val id: Int? = null,
    val title: String = "",
    @SerialName("track_number")
    val trackNumber: Int? = null,
    @SerialName("disc_number")
    val discNumber: Int? = null,
    @Serializable(with = LenientLongSerializer::class)
    val duration: Long? = null,
    val explicit: Boolean = false,
    @SerialName("is_missing")
    val isMissing: Boolean = false,
    @SerialName("file_status")
    val fileStatus: String? = null,
    @SerialName("file_count")
    val fileCount: Int = 0,
    @SerialName("server_track_id")
    val serverTrackId: String? = null,
    val file: LibTrackFile? = null,
    val artists: List<LibArtistRef> = emptyList(),
) {
    /** True only when this album track actually has a playable local/server file. */
    val isOwned: Boolean
        get() = id != null &&
            !isMissing &&
            !fileStatus.equals("missing", ignoreCase = true) &&
            (file != null || fileCount > 0 || !serverTrackId.isNullOrBlank())

    /** a real title: not blank and not the literal "null" an old row can carry */
    val hasTitle: Boolean
        get() = title.isNotBlank() && !title.trim().equals("null", ignoreCase = true)

    /** the title to show; an untitled missing track shows "Track N" (its number, else its position) */
    fun displayTitle(position: Int): String = if (hasTitle) title else "Track ${trackNumber ?: position}"

    /** a missing track can be requested only once it has a title, or the request would carry an empty one */
    val isRequestable: Boolean
        get() = !isOwned && hasTitle
}

@Serializable
data class LibArtistRef(
    val id: Int? = null,
    val name: String = "",
)

@Serializable
data class LibAlbumDetail(
    val id: Int,
    val title: String = "",
    @SerialName("album_type")
    val albumType: String? = null,
    val year: Int? = null,
    @SerialName("release_date")
    val releaseDate: String? = null,
    @SerialName("image_url")
    val imageUrl: String? = null,
    val genres: List<String> = emptyList(),
    val label: String? = null,
    val style: String? = null,
    val mood: String? = null,
    @SerialName("total_size_bytes")
    val totalSizeBytes: Long = 0L,
    @SerialName("primary_artist")
    val primaryArtist: LibArtistRef? = null,
    val tracks: List<LibTrack> = emptyList(),
    @SerialName("tracklist_sync")
    val tracklistSync: TracklistSync? = null,
) {
    /** the server is still fetching this release's real tracklist */
    val isTracklistPending: Boolean
        get() = tracklistSync?.status.equals("pending", ignoreCase = true)

    /** a song of it that isn't in the library, as it's looked for. null: it is, or it has no name to look for */
    fun lookedFor(track: LibTrack): MissingSong? {
        val artist = track.artists.map { it.name }.filter { it.isNotBlank() }.joinToString(", ").ifBlank { primaryArtist?.name.orEmpty() }
        return if (track.isOwned || !track.hasTitle || artist.isBlank()) null
        else MissingSong(track.title.trim(), artist, title, track.duration ?: 0L)
    }
}

@Serializable
data class TracklistSync(
    val status: String? = null,
)

@Serializable
data class ArtistTopTrack(
    val id: Int,
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    @SerialName("album_id")
    val albumId: Int? = null,
    @SerialName("duration_ms")
    val durationMs: Long? = null,
    @SerialName("play_count")
    val playCount: Int = 0,
    @SerialName("image_url")
    val imageUrl: String? = null,
)

/**
 * a chapter of a video (GET /api/player/chapters/<type>/<id>): where it
 * starts and ends, its name, and its picture once the server has made one
 */
data class VideoChapter(
    val startMs: Long,
    val endMs: Long?,
    val title: String,
    val thumbUrl: String?,
)

/**
 * a radio from a song (GET /api/player/music/radio/<id>) or from an album,
 * artist or playlist. [kind] is "sonic" (the songs that sound like it),
 * "artist" (the analysis hasn't reached it, so the artist's songs) or "none".
 * [seed] is the song it opens with, never in [tracks]
 */
data class TrackRadio(
    val kind: String,
    val seed: ArtistTopTrack?,
    val tracks: List<ArtistTopTrack>,
)

/** a sonic adventure: the songs from one to another, both ends included.
 *  [reason] says why there are none: "not_analysed" or "not_playable" */
data class SonicAdventure(
    val kind: String,
    val reason: String?,
    val tracks: List<ArtistTopTrack>,
)

@Serializable
data class ArtistListeningMonth(
    val month: String = "",
    val plays: Int = 0,
)

@Serializable
data class ArtistListeningTopTrack(
    val title: String = "",
    val album: String = "",
    @SerialName("play_count")
    val playCount: Int = 0,
    @SerialName("track_id")
    val trackId: Int? = null,
    @SerialName("album_id")
    val albumId: Int? = null,
    @SerialName("thumb_url")
    val thumbUrl: String? = null,
)

@Serializable
data class ArtistListeningStats(
    @SerialName("play_count")
    val playCount: Int = 0,
    @SerialName("plays_30d")
    val plays30d: Int = 0,
    val rank: Int? = null,
    @SerialName("artists_played")
    val artistsPlayed: Int? = null,
    @SerialName("first_played")
    val firstPlayed: String? = null,
    @SerialName("last_played")
    val lastPlayed: String? = null,
    val months: List<ArtistListeningMonth> = emptyList(),
    @SerialName("top_tracks")
    val topTracks: List<ArtistListeningTopTrack> = emptyList(),
)

@Serializable
data class LibSong(
    val id: Int,
    val title: String = "",
    @SerialName("artist_name")
    val artistName: String? = null,
    @SerialName("album_title")
    val albumTitle: String? = null,
    @SerialName("album_id")
    val albumId: Int? = null,
    @Serializable(with = LenientLongSerializer::class)
    val duration: Long? = null,
)

@Serializable
data class PlaylistTrackItem(
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    @SerialName("track_id")
    val trackId: Int? = null,
    @SerialName("album_id")
    val albumId: Int? = null,
    @SerialName("duration_ms")
    val durationMs: Long? = null,
    /** why it has no [trackId]: "missing", or "explicit" when this profile hides those */
    val unplayable: String? = null,
    /** its cover from where the playlist is from, when it isn't in the library */
    @SerialName("image_url")
    val imageUrl: String? = null,
    /** its place in the playlist, from 1. null: an old server */
    val position: Int? = null,
    /** which row it is, for taking it out. null: the server can't tell it from another */
    val key: String? = null,
    @SerialName("added_at")
    val addedAt: String? = null,
) {
    /** looked for and played when its turn comes. never one the profile hides */
    val missing: MissingSong?
        get() = if (trackId != null || unplayable == "explicit" || title.isBlank() || artist.isBlank()) null
        else MissingSong(title, artist, album?.takeIf { it.isNotBlank() }, durationMs ?: 0L)
}

@Serializable
data class PlaylistDetail(
    val id: Int,
    val name: String,
    val description: String? = null,
    val kind: String = "yours",
    val liked: Boolean = false,
    @SerialName("image_url")
    val imageUrl: String? = null,
    @SerialName("songs")
    val tracks: List<PlaylistTrackItem> = emptyList(),
    val smart: Boolean = false,
    /** where a mirrored one comes from: "spotify", "youtube_music" */
    val source: String? = null,
    /** yours, or shared with you: "owner", "editor", "viewer" */
    val role: String = "owner",
    @SerialName("shared_by")
    val sharedBy: String? = null,
    @SerialName("source_problem")
    val sourceProblem: SourceProblem? = null,
    /** what this profile may change in it. null: a server where only the web can */
    val may: PlaylistMay? = null,
)

/** [songs]: put in, taken out and in another order. [playlist]: its name, and deleting it */
@Serializable
data class PlaylistMay(val songs: Boolean = false, val playlist: Boolean = false)

@Serializable
data class SongRefPayload(
    val title: String,
    val artist: String,
    val album: String? = null,
    @SerialName("duration_ms")
    val durationMs: Long? = null,
    @SerialName("lib2_track_id")
    val lib2TrackId: Int? = null,
)

@Serializable
internal data class PlaylistTracksWriteRequest(
    val tracks: List<SongRefPayload>,
)

@Serializable
data class DiscoverPlaylistDetail(
    val key: String = "",
    val name: String = "",
    val blurb: String? = null,
    val songs: List<PlaylistTrackItem> = emptyList(),
)

@Serializable
internal data class DiscoverPlaylistDetailEnvelope(
    val playlist: DiscoverPlaylistDetail? = null,
)

@Serializable
data class CalendarEpisode(
    val id: kotlinx.serialization.json.JsonPrimitive? = null,
    @SerialName("show_id")
    val showId: Int? = null,
    @SerialName("show_title")
    val showTitle: String = "",
    @SerialName("show_tmdb_id")
    val showTmdbId: Int? = null,
    @SerialName("tmdb_id")
    val tmdbId: Int? = null,
    @SerialName("season_number")
    val seasonNumber: Int = 1,
    @SerialName("episode_number")
    val episodeNumber: Int = 1,
    val title: String? = null,
    @SerialName("air_date")
    val airDate: String = "",
    @SerialName("airs_time")
    val airsTime: String? = null,
    val network: String? = null,
    @SerialName("still_url")
    val stillUrl: String? = null,
    @SerialName("backdrop_url")
    val backdropUrl: String? = null,
    @SerialName("poster_url")
    val posterUrl: String? = null,
    @SerialName("has_still")
    val hasStill: kotlinx.serialization.json.JsonPrimitive? = null,
    @SerialName("show_has_backdrop")
    val showHasBackdrop: kotlinx.serialization.json.JsonPrimitive? = null,
    val overview: String? = null,
    @SerialName("runtime_minutes")
    @Serializable(with = LenientIntSerializer::class)
    val runtimeMinutes: Int? = null,
    val rating: Double? = null,
    @SerialName("show_year")
    val showYear: Int? = null,
    @SerialName("show_status")
    val showStatus: String? = null,
    @SerialName("not_in_library")
    val notInLibrary: Boolean = false,
    val acq: String = "upcoming",
    val progress: Double? = null,
) {
    val resolvedTmdbId: Int? get() = showTmdbId ?: tmdbId
    val episodeIdInt: Int? get() = id?.content?.toIntOrNull()
    val hasStillBool: Boolean get() = hasStill?.content?.let { it == "true" || it == "1" } ?: false
    val showHasBackdropBool: Boolean get() = showHasBackdrop?.content?.let { it == "true" || it == "1" } ?: false
}

@Serializable
data class CalendarMovie(
    val id: Int? = null,
    @SerialName("movie_id")
    val movieId: Int? = null,
    @SerialName("tmdb_id")
    val tmdbId: Int = 0,
    val title: String = "",
    val year: Int? = null,
    val date: String? = null,
    val type: String? = null,
    @SerialName("release_date")
    val releaseDate: String? = null,
    @SerialName("event_date")
    val eventDate: String? = null,
    @SerialName("event_kind")
    val eventKind: String? = null,
    @SerialName("poster_url")
    val posterUrl: String? = null,
    @SerialName("library_id")
    val libraryId: Int? = null,
    val acq: String = "upcoming",
    val progress: Double? = null,
) {
    val effectiveDate: String get() = date ?: eventDate ?: releaseDate ?: ""
    val effectiveType: String get() = type ?: eventKind ?: "available"
    val effectiveLibraryId: Int? get() = movieId ?: libraryId
}

@Serializable
data class VideoCalendarResponse(
    val today: String = "",
    val start: String = "",
    val end: String = "",
    val days: Int = 14,
    val episodes: List<CalendarEpisode> = emptyList(),
    val movies: List<CalendarMovie> = emptyList(),
)

@Serializable
data class VideoCalendarFollowedEnvelope(
    val episodes: List<CalendarEpisode> = emptyList(),
)

@Serializable
data class PlayerDownloadRow(
    val id: Int = 0,
    @SerialName("profile_id")
    val profileId: Int = 0,
    @SerialName("profile_name")
    val profileName: String? = null,
    @SerialName("device_id")
    val deviceId: String = "",
    @SerialName("device_name")
    val deviceName: String = "",
    @SerialName("item_type")
    val itemType: String = "",
    @SerialName("item_id")
    val itemId: String = "",
    val title: String = "",
    val subtitle: String? = null,
    val artwork: String? = null,
    val quality: String = "original",
    @SerialName("size_bytes")
    val sizeBytes: Long = 0L,
    val status: String = "downloaded",
    @SerialName("downloaded_at")
    val downloadedAt: String = "",
    @SerialName("removed_at")
    val removedAt: String? = null,
)

@Serializable
data class MyDownloadsResponse(
    val success: Boolean = false,
    @SerialName("allow_downloads")
    val allowDownloads: Boolean = true,
    @SerialName("max_items")
    val maxItems: Int = 0,
    @SerialName("is_admin")
    val isAdmin: Boolean = false,
    val downloads: List<PlayerDownloadRow> = emptyList(),
)

@Serializable
data class AdminUserSummary(
    val id: Int = 0,
    val name: String = "",
    @SerialName("is_admin")
    val isAdmin: Boolean = false,
    @SerialName("avatar_color")
    val avatarColor: String? = null,
    @SerialName("allow_downloads")
    val allowDownloads: Boolean = true,
    @SerialName("max_items")
    val maxItems: Int = 0,
    @SerialName("active_downloads")
    val activeDownloads: Int = 0,
    @SerialName("removed_downloads")
    val removedDownloads: Int = 0,
    @SerialName("active_bytes")
    val activeBytes: Long = 0L,
    @SerialName("active_devices")
    val activeDevices: Int = 0,
    @SerialName("last_download_at")
    val lastDownloadAt: String? = null,
)

@Serializable
data class AdminDownloadTotals(
    @SerialName("active_downloads")
    val activeDownloads: Int = 0,
    @SerialName("removed_downloads")
    val removedDownloads: Int = 0,
    @SerialName("active_bytes")
    val activeBytes: Long = 0L,
)

@Serializable
data class AdminUsersOverview(
    val success: Boolean = false,
    val users: List<AdminUserSummary> = emptyList(),
    val downloads: List<PlayerDownloadRow> = emptyList(),
    val totals: AdminDownloadTotals = AdminDownloadTotals(),
)

@Serializable
data class LyricsResponse(
    val synced: String? = null,
    val plain: String? = null,
    val lyrics: String? = null,
    /** word-by-word lrc: <mm:ss.xx> per word, v1:/v2: duet sides, [bg:...] backing vocals */
    val enhanced: String? = null,
    /** "word" | "line" | "plain" | "none" */
    @SerialName("sync_type")
    val syncType: String? = null,
    val source: String? = null,
) {
    /** the richest text there is: word timings, else line timings, else plain */
    val best: String?
        get() = enhanced?.takeIf { it.isNotBlank() } ?: synced?.takeIf { it.isNotBlank() }
            ?: plain?.takeIf { it.isNotBlank() } ?: lyrics?.takeIf { it.isNotBlank() }
}

/** the lyrics sheet's translate switch: only when the server has an ai set up */
@Serializable
data class LyricsAiStatus(
    val enabled: Boolean = false,
    val configured: Boolean = false,
    @SerialName("target_language")
    val targetLanguage: String? = null,
)

@Serializable
data class LyricsSourcesResponse(
    val ai: LyricsAiStatus = LyricsAiStatus(),
)

/** one line's translation and/or romanisation, by its place in the lines sent */
@Serializable
data class LyricTranslationLine(
    val index: Int,
    val translation: String? = null,
    val romanisation: String? = null,
)

@Serializable
data class LyricsTranslateResponse(
    val success: Boolean = false,
    val lines: List<LyricTranslationLine> = emptyList(),
    val error: String? = null,
)

@Serializable
data class LyricsTranslateRequest(
    val mode: String,
    val lines: List<String>,
)

/** under an album: playlists with its songs, and library albums that sound like it */
@Serializable
data class AlbumMore(
    @SerialName("featured_on")
    val featuredOn: List<AlbumMorePlaylist> = emptyList(),
    @SerialName("similar_albums")
    val similarAlbums: List<AlbumMoreAlbum> = emptyList(),
)

@Serializable
data class AlbumMorePlaylist(
    val id: Int,
    val name: String = "",
    @SerialName("image_url")
    val imageUrl: String? = null,
    @SerialName("track_count")
    val trackCount: Int = 0,
    @SerialName("matched_tracks")
    val matchedTracks: Int = 0,
)

@Serializable
data class AlbumMoreAlbum(
    val id: Int,
    val title: String = "",
    @SerialName("artist_name")
    val artistName: String? = null,
    val year: Int? = null,
    @SerialName("image_url")
    val imageUrl: String? = null,
    @SerialName("remote_image_url")
    val remoteImageUrl: String? = null,
    val reason: String? = null,
)

/** a pasted or shared music link, resolved by the server (core/search/link_resolver.py) */
@Serializable
data class ResolvedLink(
    val available: Boolean = false,
    val error: String? = null,
    /** "track" | "album" | "artist" | "playlist" */
    val kind: String? = null,
    val source: String? = null,
    @SerialName("resolved_via")
    val resolvedVia: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    @SerialName("image_url")
    val imageUrl: String? = null,
    @SerialName("release_date")
    val releaseDate: String? = null,
    @SerialName("total_tracks")
    val totalTracks: Int = 0,
    val library: LinkLibrary = LinkLibrary(),
    val actions: LinkActions = LinkActions(),
)

@Serializable
data class LinkLibrary(
    @SerialName("in_library")
    val inLibrary: Boolean = false,
    val playable: Boolean = false,
    @SerialName("track_id")
    val trackId: Int? = null,
    @SerialName("album_id")
    val albumId: Int? = null,
    @SerialName("artist_id")
    val artistId: Int? = null,
    @SerialName("owned_tracks")
    val ownedTracks: Int = 0,
    @SerialName("total_tracks")
    val totalTracks: Int = 0,
)

@Serializable
data class LinkActions(
    @SerialName("play_now")
    val playNow: Boolean = false,
    @SerialName("open_album")
    val openAlbum: Boolean = false,
    @SerialName("open_artist")
    val openArtist: Boolean = false,
    val wishlist: Boolean = false,
    @SerialName("download_now")
    val downloadNow: Boolean = false,
)

@Serializable
data class LinkResolveRequest(val url: String)

@Serializable
data class LinkActionRequest(val action: String, val url: String)

@Serializable
data class LinkActionResponse(
    val success: Boolean = false,
    val added: Int = 0,
    val updated: Int = 0,
    val total: Int = 0,
    @SerialName("triggered_download")
    val triggeredDownload: Boolean = false,
)

@Serializable
data class LyricsOffsetRequest(
    @SerialName("offset_ms")
    val offsetMs: Int,
)

// ── YouTube, Podcasts & Audiobooks ───────────────────────────────────────────

@Serializable
data class YtChannel(
    val id: String,
    val title: String,
    val handle: String? = null,
    val avatar: String? = null,
    val banner: String? = null,
    val followed: Boolean = false,
    @SerialName("downloaded_count")
    val downloadedCount: Int = 0,
    val description: String? = null,
    @SerialName("video_count")
    val videoCount: Int = 0,
    /** how many of its videos this profile hasn't finished; null from an older server */
    @SerialName("unwatched_count")
    val unwatchedCount: Int? = null,
) {
    /** the corner count on its card, like a show's: nothing once none are left */
    val unwatchedBadge: String? get() = unwatchedCount?.takeIf { it > 0 }?.let { if (it > 999) "999+" else it.toString() }

    /** every video watched: the card gets the check instead of a count */
    val allWatched: Boolean get() = unwatchedCount == 0 && (videoCount > 0 || downloadedCount > 0)
}

/** the words for marking a whole channel or year, from how many are left */
data class YtMarkWords(val markWatched: Boolean, val label: String, val title: String, val body: String)

fun ytMarkWords(what: String, unwatched: Int, total: Int): YtMarkWords {
    val allWatched = total > 0 && unwatched == 0
    return if (allWatched) {
        YtMarkWords(
            markWatched = false,
            label = "Mark $what unwatched",
            title = "Mark $what unwatched?",
            body = "All $total ${if (total == 1) "video goes" else "videos go"} back to unwatched, and where you were in each is forgotten.",
        )
    } else {
        YtMarkWords(
            markWatched = true,
            label = "Mark $what watched",
            title = "Mark $what watched?",
            body = "$unwatched unwatched ${if (unwatched == 1) "video gets" else "videos get"} a check.",
        )
    }
}

@Serializable
data class YtVideo(
    val id: String,
    val title: String,
    @SerialName("channel_id")
    val channelId: String? = null,
    @SerialName("channel_title")
    val channelTitle: String? = null,
    val thumbnail: String? = null,
    @SerialName("duration_seconds")
    val durationSeconds: Int? = null,
    @SerialName("published_at")
    val publishedAt: String? = null,
    val downloaded: Boolean = false,
    val views: Long? = null,
    /** a video not on disk already asked for: "downloading", its wishlist status, or "requested" */
    val wanted: String? = null,
    /** where this profile is in it, 0 when not started or finished (core/player/youtube.with_progress) */
    @SerialName("position_seconds")
    val positionSeconds: Double = 0.0,
    val watched: Boolean = false,
) {
    /** the card's bar, like a movie's */
    val progress: Float? get() = ytProgress(positionSeconds, durationSeconds, watched)
}

@Serializable
data class YtOverviewResponse(
    val channels: List<YtChannel> = emptyList(),
    val downloads: List<YtVideo> = emptyList(),
    val latest: List<YtVideo> = emptyList(),
    @SerialName("videos")
    val legacyVideos: List<YtVideo> = emptyList(),
) {
    val allVideos: List<YtVideo>
        get() = (downloads + latest + legacyVideos).distinctBy { it.id }

    val downloadedVideos: List<YtVideo>
        get() = downloads.ifEmpty { legacyVideos.filter { it.downloaded }.ifEmpty { legacyVideos } }
}

@Serializable
data class YtChannelDetailResponse(
    val channel: YtChannel? = null,
    val videos: List<YtVideo> = emptyList(),
)

@Serializable
data class PodcastSub(
    val id: Int,
    @SerialName("feed_url")
    val feedUrl: String,
    val title: String,
    val author: String? = null,
    @SerialName("artwork_url")
    val artworkUrl: String? = null,
    @SerialName("episode_count")
    val episodeCount: Int? = null,
    val description: String? = null,
)

@Serializable
data class PodcastEpisode(
    val guid: String? = null,
    val title: String,
    @SerialName("enclosure_url")
    val enclosureUrl: String? = null,
    @SerialName("pub_date")
    val pubDate: String? = null,
    @SerialName("duration_seconds")
    val durationSeconds: Int? = null,
    val description: String? = null,
    @SerialName("artwork_url")
    val artworkUrl: String? = null,
    val downloaded: Boolean = false,
)

@Serializable
data class PodcastShow(
    val title: String = "",
    val author: String? = null,
    val description: String? = null,
    @SerialName("artwork_url")
    val artworkUrl: String? = null,
    @SerialName("feed_url")
    val feedUrl: String? = null,
    val episodes: List<PodcastEpisode> = emptyList(),
)

@Serializable
data class OwnedBook(
    val asin: String,
    val title: String,
    val author: String? = null,
    val narrator: String? = null,
    @SerialName("series_title")
    val seriesTitle: String? = null,
    @SerialName("runtime_minutes")
    @Serializable(with = LenientIntSerializer::class)
    val runtimeMinutes: Int? = null,
    @SerialName("cover_url")
    val coverUrl: String? = null,
    /** "6", "6.5": where it sits in its series */
    @SerialName("series_sequence")
    val seriesSequence: String? = null,
    @SerialName("imported_at")
    val importedAt: String? = null,
)

/** GET /api/audiobooks/library/<asin>/about (soulsync 3.7.3) */
@Serializable
data class BookAbout(
    val book: OwnedBook? = null,
    val about: BookStory = BookStory(),
    val series: List<OwnedBook> = emptyList(),
    @SerialName("by_author")
    val byAuthor: List<OwnedBook> = emptyList(),
)

/** the catalogue's side of a book; empty when it isn't matched */
@Serializable
data class BookStory(
    val summary: String? = null,
    val subtitle: String? = null,
    val publisher: String? = null,
    @SerialName("release_date")
    val releaseDate: String? = null,
    val language: String? = null,
    val genres: List<String> = emptyList(),
    val rating: BookListenerRating? = null,
)

@Serializable
data class BookListenerRating(
    @Serializable(with = LenientDoubleSerializer::class)
    val average: Double? = null,
    val count: Int = 0,
)

// ── Watchlist, Presence (Who's Watching), Guide & Settings ───────────────────

@Serializable
data class WatchlistItem(
    @SerialName("item_type")
    val itemType: String,
    @SerialName("item_id")
    val itemId: String,
    val meta: ProgressMeta? = null,
    @SerialName("added_at")
    val addedAt: Double? = null,
)

@Serializable
data class SocialProfileRef(
    val name: String = "Someone",
    @SerialName("avatar_color")
    val avatarColor: String? = null,
    @SerialName("avatar_url")
    val avatarUrl: String? = null,
    /** came by a listening party's link: a browser and a name, no account */
    val guest: Boolean = false,
    @SerialName("guest_id")
    val guestId: Int? = null,
)

@Serializable
data class PresenceChannelRef(
    val id: String = "",
    val name: String = "",
    val number: Int? = null,
)

@Serializable
data class WatchingSession(
    @SerialName("profile_id")
    val profileId: Int = 0,
    val profile: SocialProfileRef? = null,
    @SerialName("profile_name")
    val profileName: String = "",
    @SerialName("avatar_color")
    val avatarColor: String? = null,
    val you: Boolean = false,
    @SerialName("item_type")
    val itemType: String = "",
    @SerialName("item_id")
    val itemId: String = "",
    val title: String = "",
    val subtitle: String? = null,
    val artwork: String? = null,
    val meta: ProgressMeta? = null,
    val playing: Boolean = true,
    val paused: Boolean = false,
    val live: Boolean = false,
    val channel: PresenceChannelRef? = null,
    val position: Double = 0.0,
    val duration: Double? = null,
    @SerialName("position_seconds")
    val positionSeconds: Double = 0.0,
    @SerialName("duration_seconds")
    val durationSeconds: Double? = null,
) {
    val resolvedName: String get() = profile?.name?.takeIf { it.isNotBlank() } ?: profileName.ifBlank { "Someone" }
    val resolvedTitle: String get() = meta?.title?.takeIf { it.isNotBlank() } ?: title.ifBlank { "Playing" }
    val resolvedSubtitle: String? get() = meta?.subtitle?.takeIf { it.isNotBlank() } ?: subtitle
    val resolvedArtwork: String? get() = meta?.backdrop ?: meta?.artwork ?: artwork
    val resolvedPosition: Double get() = if (position > 0.0) position else positionSeconds
    val resolvedDuration: Double? get() = duration ?: durationSeconds
    val isPlayingNow: Boolean get() = playing && !paused
}

@Serializable
data class PresenceResponse(
    val sessions: List<WatchingSession> = emptyList(),
    val sharing: Boolean = true,
)

@Serializable
data class TogetherPlace(
    @SerialName("item_type")
    val itemType: String = "",
    @SerialName("item_id")
    val itemId: String = "",
    val position: Double = 0.0,
    val duration: Double? = null,
    val finished: Boolean = false,
    val meta: ProgressMeta? = null,
    @SerialName("profile_id")
    val profileId: Int = 0,
    val profile: SocialProfileRef? = null,
)

@Serializable
data class TogetherTitle(
    val key: String = "",
    val mine: TogetherPlace? = null,
    val others: List<TogetherPlace> = emptyList(),
    @SerialName("item_type")
    val itemType: String = "",
    @SerialName("item_id")
    val itemId: String = "",
    val title: String = "",
    val artwork: String? = null,
    val profiles: List<String> = emptyList(),
)

// ── Watch Parties (Watch Together + Theater Waiting Rooms) ───────────────────

@Serializable
data class WatchPartyLobbyTrack(
    @SerialName("track_id")
    val trackId: String,
    val title: String = "Lobby Music",
    val artist: String = "",
    @SerialName("album_id")
    val albumId: Int? = null,
    val artwork: String? = null,
    @SerialName("duration_ms")
    val durationMs: Long? = null,
    @SerialName("live_position")
    val livePosition: Double = 0.0,
)

@Serializable
data class WatchPartyMember(
    @SerialName("profile_id")
    val profileId: Int,
    val profile: SocialProfileRef? = null,
    val status: String = "joined",
    val ready: Boolean = false,
    @SerialName("is_host")
    val isHost: Boolean = false,
    val you: Boolean = false,
)

@Serializable
data class WatchPartyMessage(
    val id: Int = 0,
    @SerialName("profile_id")
    val profileId: Int = 0,
    val profile: SocialProfileRef? = null,
    val kind: String = "chat", // "chat" | "reaction" | "system"
    val body: String = "",
    @SerialName("created_at")
    val createdAt: Double = 0.0,
    val you: Boolean = false,
)

@Serializable
data class WatchPartyPeeBreak(
    @SerialName("profile_id")
    val profileId: Int = 0,
    val profile: SocialProfileRef? = null,
    @SerialName("started_at")
    val startedAt: Double = 0.0,
    @SerialName("ends_at")
    val endsAt: Double = 0.0,
)

@Serializable
data class WatchParty(
    val id: String,
    @SerialName("host_profile_id")
    val hostProfileId: Int = 0,
    @SerialName("host_profile")
    val hostProfile: SocialProfileRef? = null,
    @SerialName("is_host")
    val isHost: Boolean = false,
    @SerialName("is_member")
    val isMember: Boolean = false,
    @SerialName("can_control")
    val canControl: Boolean = false,
    @SerialName("majority_ready")
    val majorityReady: Boolean = false,
    val title: String = "Watch Party",
    @SerialName("item_type")
    val itemType: String = "movie",
    @SerialName("item_id")
    val itemId: String = "",
    val meta: ProgressMeta? = null,
    @SerialName("pee_break")
    val peeBreak: WatchPartyPeeBreak? = null,
    @SerialName("resume_at")
    val resumeAt: Double? = null,
    @SerialName("pee_cooldown_remaining")
    val peeCooldownRemaining: Int = 0,
    @SerialName("show_id")
    val showId: Int? = null,
    val status: String = "lobby", // "scheduled" | "lobby" | "playing" | "paused" | "ended"
    @SerialName("scheduled_for")
    val scheduledFor: Double? = null,
    @SerialName("control_mode")
    val controlMode: String = "host",
    val position: Double = 0.0,
    @SerialName("live_position")
    val livePosition: Double = 0.0,
    @SerialName("server_now")
    val serverNow: Double = 0.0,
    @SerialName("lobby_track")
    val lobbyTrack: WatchPartyLobbyTrack? = null,
    val members: List<WatchPartyMember> = emptyList(),
    @SerialName("member_count")
    val memberCount: Int = 0,
    @SerialName("ready_count")
    val readyCount: Int = 0,
    val messages: List<WatchPartyMessage> = emptyList(),
)

@Serializable
internal data class WatchPartiesEnvelope(val parties: List<WatchParty> = emptyList())

@Serializable
internal data class WatchPartyEnvelope(val party: WatchParty)

@Serializable
internal data class WatchPartyMessageEnvelope(val message: WatchPartyMessage)

@Serializable
data class GuideChannel(
    val id: String,
    val name: String,
    val number: Int? = null,
    val kind: String = "video",
    val description: String? = null,
    val currentTitle: String? = null,
    val currentItemType: String? = null,
    val currentItemId: String? = null,
    val nextTitle: String? = null,
)

@Serializable
data class ChannelSpecPerson(
    val id: Int,
    val name: String = "",
)

@Serializable
data class GuideChannelSpec(
    val name: String = "",
    val kinds: List<String> = listOf("movies", "tv"),
    val genres: List<String> = emptyList(),
    val decades: List<Int> = emptyList(),
    val studios: List<String> = emptyList(),
    val networks: List<String> = emptyList(),
    @SerialName("youtube_channels")
    val youtubeChannels: List<String> = emptyList(),
    val collection: String? = null,
    @SerialName("min_score")
    val minScore: Double? = null,
    val kids: Boolean = false,
    @SerialName("added_days")
    val addedDays: Int? = null,
    val show: Int? = null,
    val people: List<ChannelSpecPerson> = emptyList(),
    val order: String = "shuffle",
    /** exactly what goes on it, any mix (soulsync 3.7.5); an older server ignores it */
    val picks: List<ChannelPick>? = null,
    /** kept off whatever the rules or picks add */
    val exclude: List<ChannelPick>? = null,
    /** how it airs; null airs by the guide's shared options, as channels always did */
    val air: ChannelAir? = null,
)

/**
 * a hand-picked show, film or youtube channel. [id] is the show or movie id
 * (a number) or the youtube channel id (words), as the server keeps it.
 * [weight]: 1 less, 2 normal, 3 more. [seasons] (shows) keeps it to those
 */
@Serializable
data class ChannelPick(
    val type: String,
    val id: kotlinx.serialization.json.JsonPrimitive,
    val seasons: List<Int>? = null,
    val weight: Int? = null,
) {
    val key: String get() = "$type:${id.content}"

    companion object {
        fun show(id: Int, weight: Int = 2) =
            ChannelPick("show", kotlinx.serialization.json.JsonPrimitive(id), weight = weight)
        fun movie(id: Int, weight: Int = 2) =
            ChannelPick("movie", kotlinx.serialization.json.JsonPrimitive(id), weight = weight)
        fun youtube(channelId: String, weight: Int = 2) =
            ChannelPick("youtube", kotlinx.serialization.json.JsonPrimitive(channelId), weight = weight)
    }
}

/** rotate: everything takes turns; blocks: a show's episodes back to back (1-4); daypart: films only in the evening */
@Serializable
data class ChannelAir(
    val rotate: Boolean = true,
    val blocks: Int = 1,
    val daypart: Boolean = false,
)

/** one program a channel being made would air: start and end in epoch seconds */
data class ChannelPreviewProgram(
    val startSec: Long,
    val endSec: Long,
    val type: String,
    val title: String,
    val subtitle: String?,
    val art: String?,
)

/** POST /api/player/guide/channels/preview: what an unsaved spec would air, the next six hours */
data class ChannelPreview(
    val count: Int,
    val hours: Double,
    val blurb: String,
    val programs: List<ChannelPreviewProgram>,
)

@Serializable
data class SavedGuideChannel(
    val id: String,
    val scope: String = "mine", // "server" | "mine"
    val spec: GuideChannelSpec = GuideChannelSpec(),
    /** this profile may change or delete it: its own, or everyone's for an admin */
    val editable: Boolean = true,
)

@Serializable
data class GuideLineupEntry(
    @SerialName("channel_id")
    val channelId: String,
    val hidden: Boolean = false,
    val name: String? = null,
)

data class MusicChannelTrack(
    val id: Int,
    val title: String,
    val artist: String,
    val seconds: Int,
    val albumId: Int?,
)

@Serializable
data class MusicChannel(
    val id: String,
    val name: String,
    val kind: String = "genre", // "genre" | "vibe"
    val count: Int = 0,
    val description: String? = null,
    @SerialName("track_count")
    val trackCount: Int = 0,
    val tracks: List<Int> = emptyList(),
    @kotlinx.serialization.Transient
    val trackItems: List<MusicChannelTrack> = emptyList(),
)

@Serializable
data class PlayerSettings(
    @SerialName("share_activity")
    val shareActivity: Boolean = true,
    @SerialName("autoplay_next")
    val autoplayNext: Boolean = true,
    /** at an intro, recap or the credits: "ask" (a button), "auto" (skipped, with an undo) or "never" */
    @SerialName("skip_intro") val skipIntro: String = "ask",
    @SerialName("skip_credits") val skipCredits: String = "ask",
    @SerialName("skip_recap") val skipRecap: String = "ask",
    @SerialName("next_at_credits") val nextAtCredits: Boolean = true,
    /**
     * Resume / Start over each time something partway through starts. null is
     * an older server that doesn't have it: reads as off, and isn't sent back
     * (it would refuse a key it doesn't know)
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("ask_resume") val askResume: Boolean? = null,
    /** when the queue runs out, go on with songs like the last ones; null: an older server without it */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("keep_music_going") val keepMusicGoing: Boolean? = null,
    /** a playlist's songs that aren't in the library are found and played; null: an older server without it */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("play_missing_songs") val playMissingSongs: Boolean? = null,
    /** even loudness (SongLevels.kt): off, track, album or smart; null: an older server without it */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("loudness_mode") val loudnessMode: String? = null,
    /** LUFS */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("loudness_target") val loudnessTarget: Float? = null,
    /** dB on top of it */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("loudness_preamp") val loudnessPreamp: Float? = null,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("loudness_prevent_clipping") val loudnessPreventClipping: Boolean? = null,
    /** films as loud as each other (FilmSound.kt); null: an older server without it */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("video_loudness") val videoLoudness: Boolean? = null,
    /**
     * the languages films and shows start in. null: an older server without them.
     * the server fills in the ones you never chose, so they're saved on their own
     * (saveLanguage): sent back with the rest, its guess would become your choice
     */
    @SerialName("audio_language") val audioLanguage: String? = null,
    @SerialName("subtitle_language") val subtitleLanguage: String? = null,
    /** "auto", "always" or "off" */
    val subtitles: String? = null,
    @SerialName("still_watching_after")
    val stillWatchingAfter: Int = 3,
    @SerialName("show_movie_ratings")
    val showMovieRatings: Boolean = false,
    @SerialName("show_tv_episode_count")
    val showTvEpisodeCount: Boolean = true,
    @SerialName("show_year_on_cards")
    val showYearOnCards: Boolean = true,
    /** resolution, runtime and rating on episode cards; off, a card shows only its number */
    @SerialName("show_episode_badges")
    val showEpisodeBadges: Boolean = false,
    /**
     * the channel and the video's title over youtube cards (soulsync 3.7.3).
     * null on an older server: never sent back, so it can't refuse the key;
     * the cards treat null as on
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("show_youtube_titles")
    val showYoutubeTitles: Boolean? = null,
    @SerialName("accent_color")
    val accentColor: String = "emerald",
    /**
     * the player's background (dark, dim, oled, nord, catppuccin, forest).
     * null when the server doesn't know it (before 3.7.2): never sent then,
     * since an older server refuses a whole save with a key it doesn't know
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("canvas_theme")
    val canvasTheme: String? = null,
    @SerialName("commercials_enabled")
    val commercialsEnabled: Boolean = false,
    @SerialName("commercials_era")
    val commercialsEra: String = "auto",
    @SerialName("commercials_mode")
    val commercialsMode: String = "cable",
    /** the sidebar's places in this profile's order ("/player/movies", "lib:5"); see [NavOrder] */
    @SerialName("sidebar_order")
    val sidebarOrder: List<String> = emptyList(),
    /** places left out of the sidebar */
    @SerialName("sidebar_hidden")
    val sidebarHidden: List<String> = emptyList(),
    /** what the admin set for everyone in player setup; filled in from the response, never sent */
    @kotlinx.serialization.Transient
    val server: ServerPrefs = ServerPrefs(),
) {
    val asksToResume: Boolean get() = askResume == true

    /** this profile's own order, else the server's */
    val effectiveSidebarOrder: List<String> get() = sidebarOrder.ifEmpty { server.sidebarOrder }

    /** what the server hides for everyone, plus what this profile hid */
    val effectiveSidebarHidden: Set<String> get() = (server.sidebarHidden + sidebarHidden).toSet()
}

/** the server-wide choices of player setup (SoulSync core/player/setup.py) */
@Serializable
data class ServerPrefs(
    val name: String = "",
    @SerialName("sidebar_order")
    val sidebarOrder: List<String> = emptyList(),
    @SerialName("sidebar_hidden")
    val sidebarHidden: List<String> = emptyList(),
    /** the smaller sizes a song can be streamed in (SongSizes.kt). none: an older server, or it can't */
    @kotlinx.serialization.Transient
    val songKbps: List<Int> = emptyList(),
    /** the languages to choose from. none: an older server */
    @kotlinx.serialization.Transient
    val languages: List<LanguageChoice> = emptyList(),
    /** MetaSync is connected and this profile may have friends: there's a Social page. false: an older server too */
    @kotlinx.serialization.Transient
    val social: Boolean = false,
)

@Serializable
data class LanguageChoice(val code: String, val name: String)

@Serializable
data class CommercialClip(
    val id: String,
    val title: String = "Retro Commercial",
    val era: String = "mix",
    val year: Int? = null,
    @SerialName("duration_seconds")
    val durationSeconds: Int = 30,
    val source: String = "archive",
    @SerialName("stream_path")
    val streamPath: String = "",
)

@Serializable
data class CommercialsConfig(
    val enabled: Boolean = false,
    val era: String = "auto",
    val mode: String = "cable",
    @SerialName("can_edit")
    val canEdit: Boolean = false,
    val clips: List<CommercialClip> = emptyList(),
    val status: CommercialsStatus? = null,
)

@Serializable
data class PlayerIssue(
    val id: Int = 0,
    @SerialName("profile_id")
    val profileId: Int = 0,
    @SerialName("profile_name")
    val profileName: String = "",
    @SerialName("item_type")
    val itemType: String = "",
    @SerialName("item_id")
    val itemId: String = "",
    val title: String = "",
    val subtitle: String = "",
    @SerialName("file_path")
    val filePath: String = "",
    val category: String = "playback",
    val note: String = "",
    @SerialName("position_sec")
    val positionSec: Int = 0,
    val status: String = "open",
    @SerialName("admin_note")
    val adminNote: String = "",
    @SerialName("created_at")
    val createdAt: Long = 0L,
    @SerialName("resolved_at")
    val resolvedAt: Long? = null,
)

@Serializable
data class PlayerIssuesResponse(
    val success: Boolean = false,
    @SerialName("can_manage")
    val canManage: Boolean = false,
    @SerialName("open_count")
    val openCount: Int = 0,
    val issues: List<PlayerIssue> = emptyList(),
)

@Serializable
internal data class PlayerIssueCreateRequest(
    @SerialName("item_type")
    val itemType: String,
    @SerialName("item_id")
    val itemId: String,
    val title: String,
    val subtitle: String = "",
    val category: String = "playback",
    val note: String = "",
    @SerialName("position_sec")
    val positionSec: Int = 0,
    val part: String? = null,
)

@Serializable
internal data class PlayerIssueUpdateRequest(
    val status: String? = null,
    @SerialName("admin_note")
    val adminNote: String? = null,
)

@Serializable
internal data class PlayerIssueEnvelope(
    val success: Boolean = false,
    val issue: PlayerIssue? = null,
)

/**
 * Something new and when it airs on the guide (GET /api/player/guide/premieres).
 * The server gives the slot, the item and the channels it could air on, best
 * first, so every device airs it in the same place.
 */
@Serializable
data class GuidePremiere(
    val key: String = "",
    val kind: String = "episode",
    val id: Int = 0,
    @SerialName("show_id")
    val showId: Int? = null,
    val title: String = "",
    val subtitle: String? = null,
    val seconds: Int = 0,
    /** when it airs, epoch milliseconds */
    val at: Long = 0L,
    val homes: List<String> = emptyList(),
    @SerialName("has_poster")
    val hasPoster: Boolean = false,
)

/**
 * the guide scheduled on the server (GET /api/player/guide/schedule,
 * core/player/guide): the web guide's own schedule, so every screen airs the
 * same thing at the same minute. a row is [start, end, type, id, detail_id,
 * title, subtitle, art, premiere], start and end in seconds after [baseS].
 * [building]: the day's first schedule is still being made (a 202): ask again.
 */
@Serializable
data class GuideScheduleAnswer(
    val success: Boolean = false,
    val building: Boolean = false,
    @SerialName("base_s") val baseS: String? = null,
    val total: Int = 0,
    val offset: Int = 0,
    val channels: List<GuideScheduleChannel> = emptyList(),
)

@Serializable
data class GuideScheduleChannel(
    val id: String = "",
    val number: Int = 0,
    val name: String = "",
    val kind: String = "",
    val blurb: String = "",
    val music: Boolean = false,
    val ordered: Boolean = false,
    val art: List<String> = emptyList(),
    val programs: List<JsonArray> = emptyList(),
    /** GET /api/player/guide/favorites/now only: the index in [programs] of what's airing, -1 none */
    val now: Int = -1,
)

@Serializable
internal data class GuidePremieresEnvelope(
    val success: Boolean = false,
    val premieres: List<GuidePremiere> = emptyList(),
)

@Serializable
data class CommercialsStatus(
    val ready: Boolean = false,
    @SerialName("total_count")
    val totalCount: Int = 0,
    @SerialName("cached_count")
    val cachedCount: Int = 0,
    @SerialName("local_count")
    val localCount: Int = 0,
    @SerialName("cache_mb")
    val cacheMb: Double = 0.0,
    @SerialName("max_cache_mb")
    val maxCacheMb: Int = 500,
    val warming: Boolean = false,
    val error: String? = null,
    // the fetch button's answer: false = nothing to fetch, the cache is full
    val started: Boolean? = null,
)

@Serializable
internal data class CommercialBreakEnvelope(
    val clips: List<CommercialClip> = emptyList(),
)

@Serializable
data class CommercialScheduleItem(
    val id: String,
    val title: String = "",
    val year: Int? = null,
    @SerialName("duration_seconds")
    val durationSeconds: Int = 1800,
)

@Serializable
internal data class CommercialScheduleRequest(
    val items: List<CommercialScheduleItem>,
    val era: String? = null,
    val mode: String? = null,
    @SerialName("channel_id")
    val channelId: String? = null,
    @SerialName("channel_name")
    val channelName: String? = null,
    @SerialName("min_gap_seconds")
    val minGapSeconds: Int = 300,
)

@Serializable
internal data class CommercialScheduleEnvelope(
    val breaks: Map<String, List<CommercialClip>> = emptyMap(),
)

data class DeviceProfileInfo(
    val id: Int,
    val name: String,
    val avatarColor: String? = null,
    val avatarUrl: String? = null,
    val isAdmin: Boolean = false,
    val needs: String? = null, // "pin" | "password" | null
    val active: Boolean = false,
    /** the built-in Guest: watches and listens, keeps nothing */
    val guest: Boolean = false,
)

data class CastTokenResponse(
    val token: String,
    val streamPath: String,
    val streamUrl: String? = null,
    val artworkBaseUrl: String? = null,
    /** what the server's connect port serves: "public", "local", or null (older servers) */
    val connectTls: String? = null,
    val contentType: String,
    val durationMs: Long = 0L,
    val transcoded: Boolean = false,
    val hls: Boolean = false,
    val expiresIn: Int = 21600,
)

@Serializable
data class SubtitleCandidate(
    @SerialName("candidate_id")
    val candidateId: String = "",
    val provider: String = "",
    val title: String = "",
    val score: Double = 0.0,
    @SerialName("hash_match")
    val hashMatch: Boolean = false,
    @SerialName("download_count")
    val downloadCount: Int = 0,
    val language: String = "en",
    val hi: Boolean = false,
    val forced: Boolean = false,
)

@Serializable
internal data class SubtitleSearchEnvelope(
    val candidates: List<SubtitleCandidate> = emptyList(),
)

@Serializable
internal data class SubtitleDownloadRequest(
    val kind: String,
    @SerialName("item_id")
    val itemId: Int,
    val lang: String,
    @SerialName("candidate_id")
    val candidateId: String,
)

data class VideoRequestModes(
    val movie: String = "none", // "download" | "ask" | "none"
    val show: String = "none",
    /** one youtube video, from a channel page */
    val youtube: String = "none",
    /** the server can leave new episodes out of what's asked for (#3082) */
    val follow: Boolean = false,
)

sealed class VideoRequestResult {
    data object Got : VideoRequestResult()
    data class Asked(val already: Boolean) : VideoRequestResult()
    data object OnTheWay : VideoRequestResult()
    data object Owned : VideoRequestResult()
    data class Error(val message: String) : VideoRequestResult()
}

sealed class MusicTrackRequestResult {
    data object Wishlist : MusicTrackRequestResult()
    data object Requested : MusicTrackRequestResult()
    data object Owned : MusicTrackRequestResult()
    data class Error(val message: String) : MusicTrackRequestResult()
}

@Serializable
internal data class VideoRequestPayload(
    val kind: String,
    @SerialName("tmdb_id")
    val tmdbId: Int,
    val title: String,
    val year: String? = null,
    @SerialName("poster_url")
    val posterUrl: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val get: Boolean = false,
    /** a show's [ShowSeasons], the server's default without it */
    val monitor: String? = null,
    val follow: Boolean? = null,
)

@Serializable
internal data class MusicTrackRequestPayload(
    val title: String,
    val artist: String,
    val album: String? = null,
    @SerialName("album_id")
    val albumId: Int? = null,
    @SerialName("artist_id")
    val artistId: Int? = null,
    @SerialName("track_id")
    val trackId: Int? = null,
    @SerialName("track_number")
    val trackNumber: Int? = null,
    @SerialName("disc_number")
    val discNumber: Int? = null,
    @SerialName("duration_ms")
    val durationMs: Long? = null,
    val year: Int? = null,
    @SerialName("image_url")
    val imageUrl: String? = null,
)

// ── Customizable Home Layout (1:1 with core/player/home_layout.py) ───────────

@Serializable
data class LayoutRow(
    val id: String,
    val style: String = "standard", // "standard" | "large" | "wide" | "ranked"
    val on: Boolean = true,
)

@Serializable
data class HomeLayout(
    val version: Int = 1,
    val billboard: Boolean = true,
    val rows: List<LayoutRow> = defaultRows(),
) {
    companion object {
        /** core/player/home_layout.py's default, row for row: what a profile sees before it arranges anything */
        fun defaultRows(): List<LayoutRow> = listOf(
            LayoutRow("continue", "wide", true),
            LayoutRow("recent-movies", "standard", true),
            LayoutRow("new-episodes", "wide", true),
            LayoutRow("recent-music", "standard", true),
            LayoutRow("youtube", "wide", true),
            LayoutRow("live-guide", "wide", true),
            LayoutRow("favorite-channels", "wide", true),
            LayoutRow("premieres", "wide", true),
            LayoutRow("discovery-playlists", "standard", true),
            LayoutRow("top-movies", "ranked", true),
            LayoutRow("top-shows", "ranked", true),
            LayoutRow("collections", "standard", true),
            LayoutRow("because", "standard", true),
            LayoutRow("seasonal", "standard", true),
            LayoutRow("audiobooks", "standard", true),
            LayoutRow("podcasts", "standard", true),
        )
    }
}

@Serializable
data class RowDef(
    val id: String,
    val label: String,
    val hint: String = "",
    val styles: List<String> = listOf("standard", "large", "wide", "ranked"),
    val style: String = "standard",
    val on: Boolean = true,
)

@Serializable
data class LayoutCatalog(
    val version: Int = 1,
    val rows: List<RowDef> = emptyList(),
)

@Serializable
data class HomeLayoutResponse(
    val layout: HomeLayout = HomeLayout(),
    val catalog: LayoutCatalog = LayoutCatalog(),
    /** "device" (this screen's own), "all" (every screen's), or null (the default) */
    val scope: String? = null,
) {
    /** this screen follows the profile's shared rows, not its own */
    val shared: Boolean get() = scope != "device"
}

// ── Extras, Person, Notes & Discover Playlists ───────────────────────────────

@Serializable
data class TitleVideo(
    val key: String,
    val name: String? = null,
    val type: String? = null,
)

@Serializable
data class TitleReview(
    val author: String = "Anonymous",
    val content: String = "",
    @Serializable(with = LenientDoubleSerializer::class)
    val rating: Double? = null,
    val created: String? = null,
    val avatar: String? = null,
)

@Serializable
data class TrailerInfo(
    val key: String,
    val name: String? = null,
)

@Serializable
data class ExtraTitle(
    val title: String,
    @SerialName("tmdb_id")
    val tmdbId: Int = 0,
    val kind: String = "movie",
    val poster: String? = null,
    val year: JsonPrimitive? = null,
    @SerialName("library_id")
    val libraryId: Int? = null,
) {
    val yearText: String?
        get() = year?.content?.takeIf { it.isNotBlank() && it != "null" }
}

/**
 * a title that isn't in the library, from tmdb (/api/video/tmdb/<kind>/<id>):
 * the page you request it from, like plex's. [redirect] is set when it is in
 * the library after all, and names the library title to open instead.
 */
@Serializable
data class TmdbTitle(
    val kind: String = "movie",
    @SerialName("tmdb_id") val tmdbId: Int = 0,
    val title: String = "",
    val overview: String? = null,
    val tagline: String? = null,
    val year: String? = null,
    val rating: Double? = null,
    @SerialName("content_rating") val contentRating: String? = null,
    @SerialName("poster_url") val posterUrl: String? = null,
    @SerialName("backdrop_url") val backdropUrl: String? = null,
    val logo: String? = null,
    val genres: List<String> = emptyList(),
    @SerialName("runtime_minutes") val runtimeMinutes: Int? = null,
    val status: String? = null,
    val network: String? = null,
    val studio: String? = null,
    val cast: List<CastMember> = emptyList(),
    val crew: List<CrewMember> = emptyList(),
    val seasons: List<TmdbSeason> = emptyList(),
    val redirect: TmdbRedirect? = null,
)

/** one copy of a title: the row it plays through and its file */
@Serializable
data class TitleVersion(
    @SerialName("item_id") val itemId: Int,
    @SerialName("file_id") val fileId: Int,
    val height: Int? = null,
    val resolution: String? = null,
    @SerialName("video_codec") val videoCodec: String? = null,
    @SerialName("audio_codec") val audioCodec: String? = null,
    @SerialName("dynamic_range") val dynamicRange: String? = null,
    @SerialName("audio_channels") val audioChannels: Double? = null,
    val atmos: Boolean = false,
    val edition: String? = null,
    @SerialName("size_bytes") val sizeBytes: Long? = null,
    val library: String? = null,
    @SerialName("file_name") val fileName: String? = null,
)

@Serializable
data class TitleVersionsEnvelope(val versions: List<TitleVersion> = emptyList())

/** where a library episode sits (/api/player/episode/<id>/context) */
@Serializable
data class EpisodeContext(
    @SerialName("show_id") val showId: Int,
    @SerialName("season_number") val seasonNumber: Int? = null,
    @SerialName("episode_number") val episodeNumber: Int? = null,
)

@Serializable
data class TmdbRedirect(
    val source: String = "library",
    val kind: String = "movie",
    val id: Int = 0,
)

@Serializable
data class TmdbSeason(
    @SerialName("season_number") val seasonNumber: Int,
    val title: String? = null,
    @SerialName("poster_url") val posterUrl: String? = null,
    @SerialName("episode_total") val episodeTotal: Int = 0,
)

/** one season of a title not in the library (/api/video/tmdb/show/<id>/season/<n>) */
@Serializable
data class TmdbSeasonDetail(
    @SerialName("season_number") val seasonNumber: Int = 0,
    val overview: String? = null,
    @SerialName("poster_url") val posterUrl: String? = null,
    val episodes: List<TmdbEpisode> = emptyList(),
)

@Serializable
data class TmdbEpisode(
    @SerialName("episode_number") val episodeNumber: Int,
    val title: String? = null,
    val overview: String? = null,
    @SerialName("air_date") val airDate: String? = null,
    @SerialName("runtime_minutes") val runtimeMinutes: Int? = null,
    val rating: Double? = null,
    @SerialName("still_url") val stillUrl: String? = null,
)

/** "more like <a title you own>": one rail of tmdb's picks */
@Serializable
data class ExtraRail(
    val title: String = "",
    val items: List<ExtraTitle> = emptyList(),
)

@Serializable
internal data class ExtraItemsResponse(val items: List<ExtraTitle> = emptyList())

/** /api/video/search: tmdb's movies, shows and people, each title stamped with its library row when owned */
@Serializable
internal data class VideoSearchResponse(val results: List<ExtraTitle> = emptyList())

@Serializable
internal data class ExtraRailsResponse(val rails: List<ExtraRail> = emptyList())

@Serializable
data class FranchiseCollection(
    val id: Int = 0,
    val name: String? = null,
    val poster: String? = null,
    val items: List<ExtraTitle> = emptyList(),
)

@Serializable
data class TitleExtras(
    val trailer: TrailerInfo? = null,
    /** every tmdb video, trailers first: the detail page's Trailers & Extras row */
    val videos: List<TitleVideo> = emptyList(),
    /** tmdb reviews, newest first; [review] is the older single-review field */
    val reviews: List<TitleReview> = emptyList(),
    val review: TitleReview? = null,
    val keywords: List<String> = emptyList(),
    val recommendations: List<ExtraTitle> = emptyList(),
    val similar: List<ExtraTitle> = emptyList(),
    val collection: FranchiseCollection? = null,
)

@Serializable
data class StudioCollection(
    val id: Int,
    val name: String,
    @SerialName("media_type")
    val mediaType: String = "movie",
    val summary: String? = null,
    val poster: String? = null,
    @SerialName("member_posters")
    val memberPosters: List<String> = emptyList(),
    val pinned: Boolean = false,
    val members: List<Int> = emptyList(),
    /** franchise, chart, studio, network, theme, list, other or people. older servers leave it out */
    val group: String? = null,
    /** its own row on home (an admin's switch, or the default for its kind). null on an older server */
    val home: Boolean? = null,
    /** a live channel in the guide. null on an older server */
    val guide: Boolean? = null,
    /** the home row's title: the name, with movies / shows added when two share it */
    @SerialName("home_title")
    val homeTitle: String? = null,
)

@Serializable
internal data class StudioCollectionsEnvelope(
    val collections: List<StudioCollection> = emptyList(),
)

@Serializable
data class EpisodeExtra(
    @SerialName("guest_stars")
    val guestStars: List<CastMember> = emptyList(),
    val crew: List<CrewMember> = emptyList(),
    @SerialName("still_url")
    val stillUrl: String? = null,
    val rating: Double? = null,
    val overview: String? = null,
    @SerialName("runtime_minutes")
    @Serializable(with = LenientIntSerializer::class)
    val runtimeMinutes: Int? = null,
    @SerialName("air_date")
    val airDate: String? = null,
)

@Serializable
internal data class VideoIssueCreateRequest(
    @SerialName("entity_type")
    val entityType: String,
    @SerialName("entity_id")
    val entityId: Int,
    val category: String,
    val title: String,
    val description: String? = null,
)

@Serializable
internal data class VideoIssueResponse(
    val success: Boolean = false,
    val error: String? = null,
)

/** this profile's place in a title of theirs you own */
@Serializable
data class PersonWatch(
    /** watched | started | new */
    val state: String = "new",
    /** 0..1: how far into a movie, or the share of a show's episodes watched */
    val progress: Float = 0f,
    val playable: Boolean = false,
    val episodes: Int? = null,
    @SerialName("episodes_watched")
    val episodesWatched: Int? = null,
)

@Serializable
data class PersonJob(
    val department: String = "",
    val role: String? = null,
)

@Serializable
data class PersonCredit(
    val kind: String = "movie",
    @SerialName("tmdb_id")
    val tmdbId: Int = 0,
    val title: String = "",
    val role: String? = null,
    val department: String? = null,
    /** every job on this title: an actor who also produced it has both */
    val jobs: List<PersonJob> = emptyList(),
    val year: JsonPrimitive? = null,
    /** release or first air date, yyyy-mm-dd */
    val date: String? = null,
    val poster: String? = null,
    val popularity: Double = 0.0,
    /** tmdb's audience score 0..10, and the votes it stands on */
    val rating: Double? = null,
    val votes: Int = 0,
    /** dated after today */
    val upcoming: Boolean = false,
    @SerialName("library_id")
    val libraryId: Int? = null,
    val watch: PersonWatch? = null,
) {
    val yearText: String?
        get() = year?.content?.takeIf { it.isNotBlank() && it != "null" }
}

/** a photo of them, or a scene they're in (a still knows its title) */
@Serializable
data class PersonImage(
    val thumb: String,
    val full: String,
    val title: String? = null,
)

@Serializable
data class PersonLink(
    val site: String,
    val label: String,
    val url: String,
)

/** a title of theirs in your library, from the library's own credits */
@Serializable
data class PersonTitle(
    val kind: String = "movie",
    @SerialName("library_id")
    val libraryId: Int = 0,
    val title: String = "",
    val year: JsonPrimitive? = null,
    val rating: Double? = null,
    val poster: String? = null,
    val roles: List<String> = emptyList(),
    val watch: PersonWatch? = null,
) {
    val yearText: String?
        get() = year?.content?.takeIf { it.isNotBlank() && it != "null" }
}

@Serializable
data class PersonDetail(
    val name: String,
    val biography: String? = null,
    val birthday: String? = null,
    val deathday: String? = null,
    @SerialName("place_of_birth")
    val placeOfBirth: String? = null,
    @SerialName("known_for")
    val knownFor: String? = null,
    val photo: String? = null,
    val photos: List<PersonImage> = emptyList(),
    val stills: List<PersonImage> = emptyList(),
    val links: List<PersonLink> = emptyList(),
    @SerialName("also_known_as")
    val alsoKnownAs: List<String> = emptyList(),
    val credits: List<PersonCredit> = emptyList(),
    /** their owned titles this profile hasn't finished, started ones first */
    @SerialName("up_next")
    val upNext: List<PersonTitle> = emptyList(),
)

@Serializable
data class PersonCollaborator(
    @SerialName("tmdb_id")
    val tmdbId: Int,
    val name: String,
    val photo: String? = null,
    /** titles in your library they're both on */
    val shared: Int = 0,
    val job: String = "",
)

/** the person page's local half: no tmdb call, so it's there first */
@Serializable
data class PersonLibrary(
    val name: String? = null,
    val photo: String? = null,
    val titles: List<PersonTitle> = emptyList(),
    @SerialName("up_next")
    val upNext: List<PersonTitle> = emptyList(),
    val collaborators: List<PersonCollaborator> = emptyList(),
    val following: Boolean = false,
    @SerialName("can_follow")
    val canFollow: Boolean = false,
)

@Serializable
data class PlayerNote(
    val id: Int,
    val body: String,
    /** a mark's moment in seconds; null for a comment on the whole title */
    val at: Double? = null,
    val shared: Boolean = true,
    val profile: NoteAuthor? = null,
    /** epoch seconds (the server stores a REAL) */
    @SerialName("created_at")
    val createdAt: Double? = null,
    @SerialName("profile_id") val profileId: Int? = null,
    val mine: Boolean = false,
    /** a reply: the comment it answers */
    @SerialName("parent_id") val parentId: Int? = null,
    /** a comment's reactions, {reaction id: count}, and the viewer's own */
    val reactions: Map<String, Int> = emptyMap(),
    @SerialName("my_reactions") val myReactions: List<String> = emptyList(),
)

@Serializable
data class DiscoverPlaylistSummary(
    val key: String,
    val title: String,
    val subtitle: String? = null,
    @SerialName("track_count")
    val trackCount: Int = 0,
    @SerialName("cover_url")
    val coverUrl: String? = null,
    @SerialName("cover_tiles")
    val coverTiles: List<String> = emptyList(),
    val sectionLabel: String = "",
    /** the shelf's name for the app: "made", "fresh", "listenbrainz" ... */
    val section: String = "",
)

@Serializable
internal data class NotesEnvelope(val notes: List<PlayerNote> = emptyList())

@Serializable
internal data class NoteCreateRequest(
    val body: String,
    val at: Double? = null,
    val shared: Boolean? = null,
    @SerialName("parent_id") val parentId: Int? = null,
)

/** who left a note */
@Serializable
data class NoteAuthor(val name: String = "Someone")

@Serializable
internal data class GuideFavoritesPutRequest(val channels: List<String>)

@Serializable
internal data class HomeLayoutPutRequest(
    val layout: HomeLayout,
    /** this screen's id, or "*" for every screen of the profile */
    val device: String,
    /** saving for every screen drops this screen's own layout */
    @SerialName("from_device")
    val fromDevice: String? = null,
)

@Serializable
internal data class DiscoverPlaylistsEnvelope(
    val playlists: List<DiscoverPlaylistSummary> = emptyList(),
)

// ── Internal Envelopes ───────────────────────────────────────────────────────

@Serializable
internal data class ArtistsEnvelope(
    val artists: List<LibArtist> = emptyList(),
    val pagination: LibPagination? = null,
)

/** the server pages first and hides rows after (hidden, explicit), so a short page can still have a next one */
@Serializable
internal data class LibPagination(
    @SerialName("has_next") val hasNext: Boolean? = null,
    @SerialName("total_count") val total: Int? = null,
    /** it stopped counting there: more than that, not that many */
    @SerialName("total_capped") val capped: Boolean = false,
    @SerialName("total_pages") val totalPages: Int = 0,
) {
    val known: Int? get() = total.takeIf { !capped }
}

/** one page of a library list, and whether the server has another */
data class LibPage<T>(val items: List<T>, val hasNext: Boolean, val total: Int? = null)

@Serializable
internal data class ArtistDetailEnvelope(val artist: LibArtistDetail? = null)

@Serializable
internal data class AlbumsEnvelope(
    val albums: List<LibAlbum> = emptyList(),
    val pagination: LibPagination? = null,
)

@Serializable
internal data class AlbumDetailEnvelope(val album: LibAlbumDetail? = null)

@Serializable
internal data class SongsEnvelope(
    val songs: List<LibSong> = emptyList(),
    val pagination: LibPagination? = null,
)

@Serializable
internal data class PlaylistDetailEnvelope(val playlist: PlaylistDetail? = null)

@Serializable
internal data class PodcastsWatchlistEnvelope(val podcasts: List<PodcastSub> = emptyList())

@Serializable
internal data class AudiobooksLibraryEnvelope(val books: List<OwnedBook> = emptyList())

/** /api/podcasts/show answers {success, show}: the show is inside it */
@Serializable
internal data class PodcastShowEnvelope(val show: PodcastShow? = null, val error: String? = null)

@Serializable
internal data class WatchlistEnvelope(val items: List<WatchlistItem> = emptyList())

@Serializable
internal data class TogetherEnvelope(val titles: List<TogetherTitle> = emptyList())

@Serializable
internal data class GuideFavoritesEnvelope(val channels: List<String> = emptyList())

@Serializable
internal data class MusicChannelsEnvelope(val channels: List<MusicChannel> = emptyList())

@Serializable
internal data class PlayerSettingsEnvelope(
    val server: ServerPrefs = ServerPrefs(),
    val settings: PlayerSettings = PlayerSettings(),
    @SerialName("song_kbps") val songKbps: List<Int> = emptyList(),
    val languages: List<LanguageChoice> = emptyList(),
    val social: Boolean = false,
)

/**
 * What an admin told this screen, carried back on the presence heartbeat's
 * answer: stop the stream (with their words), or a message without stopping.
 * Server Activity on SoulSync sends these, the way Plex shows a stopped stream.
 */
data class ServerOrder(
    val stop: Boolean,
    val header: String,
    val text: String,
)

object ServerOrders {
    private val _current = kotlinx.coroutines.flow.MutableStateFlow<ServerOrder?>(null)
    val current: kotlinx.coroutines.flow.StateFlow<ServerOrder?> = _current

    fun post(order: ServerOrder) { _current.value = order }
    fun dismiss() { _current.value = null }

    /** the beat's answer: {stop: {message}} or {message: {header, text}}; anything else is nothing */
    fun parse(body: String): ServerOrder? = runCatching {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(body)
            as? kotlinx.serialization.json.JsonObject ?: return null
        fun str(o: kotlinx.serialization.json.JsonObject?, key: String): String =
            (o?.get(key) as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        val stop = root["stop"] as? kotlinx.serialization.json.JsonObject
        if (stop != null) {
            return ServerOrder(
                stop = true,
                header = "Stream stopped",
                text = str(stop, "message").ifBlank { "The server administrator ended this stream." },
            )
        }
        val msg = root["message"] as? kotlinx.serialization.json.JsonObject ?: return null
        val text = str(msg, "text")
        if (text.isBlank()) return null
        ServerOrder(stop = false, header = str(msg, "header").ifBlank { "A message from the server" }, text = text)
    }.getOrNull()
}

@Serializable
internal data class PresenceHeartbeatRequest(
    val session: String,
    @SerialName("item_type")
    val itemType: String,
    @SerialName("item_id")
    val itemId: String,
    val position: Double,
    val duration: Double? = null,
    val playing: Boolean = true,
    val live: Boolean = false,
    val channel: PresenceChannelRef? = null,
    val meta: ProgressMeta? = null,
    /** a real stall since the last beat: heavy background work steps aside */
    val buffering: Boolean = false,
    /** where a song was started from, as the play log has it: a playlist that doesn't count
     *  plays isn't shown to last.fm as playing either */
    val context: JsonObject? = null,
)

@Serializable
internal data class WatchlistPutRequest(
    @SerialName("item_type")
    val itemType: String,
    @SerialName("item_id")
    val itemId: String,
    val meta: ProgressMeta? = null,
)

/**
 * Helper to decode SoulSync's compact `GET /api/player/video-catalog` wire format
 * (1:1 port of `webui/src/routes/player/-lib/catalog.ts` — handles both positional
 * array-table rows indexed by `fields.movie`/`fields.show` + `genres` dictionary
 * AND standard JSON object lists).
 */
internal object VideoCatalogDecoder {
    fun decode(root: JsonObject): VideoCatalog {
        val fieldsObj = root["fields"] as? JsonObject
        val movieFields = (fieldsObj?.get("movie") as? JsonArray)
            ?.mapIndexedNotNull { idx, el -> el.strOrNull()?.let { it to idx } }
            ?.toMap()
            ?: emptyMap()
        val showFields = (fieldsObj?.get("show") as? JsonArray)
            ?.mapIndexedNotNull { idx, el -> el.strOrNull()?.let { it to idx } }
            ?.toMap()
            ?: emptyMap()
        val genreMap = (root["genres"] as? JsonObject)
            ?.mapNotNull { (k, v) -> v.strOrNull()?.let { k to it } }
            ?.toMap()
            ?: emptyMap()

        val movies = withMoviePlaces(parseMovies(root["movies"], movieFields, genreMap), root["progress"])
        val shows = parseShows(root["shows"], showFields, genreMap)
        val recent = parseRecentEpisodes(root["recent_episodes"])
        val youtube = parseYoutube(root["youtube"])
        val kindsObj = root["kinds"] as? JsonObject
        val kinds = VideoCatalogKinds(
            movies = kindsObj?.get("movies")?.boolOrNull() ?: movies.isNotEmpty(),
            shows = kindsObj?.get("shows")?.boolOrNull() ?: shows.isNotEmpty(),
            youtube = kindsObj?.get("youtube")?.boolOrNull() ?: youtube.isNotEmpty(),
        )
        val libraries = (root["libraries"] as? JsonArray)?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o["id"].intOrNullSafe() ?: return@mapNotNull null
            PlayerLibrary(
                id = id,
                kind = o["kind"].strOrNull() ?: "movie",
                name = o["name"].strOrNull() ?: "",
                ownPage = o["own_page"].boolOrNull() ?: false,
                main = o["main"].boolOrNull() ?: false,
                inGuide = o["in_guide"].boolOrNull() ?: (o["kind"].strOrNull() != "home"),
                uhd = o["uhd"].boolOrNull(),
            )
        } ?: emptyList()
        val home = (root["home"] as? JsonArray)?.mapNotNull { el ->
            HomeVideoParser.video(el)?.let { v ->
                CatalogHome(id = v.id, title = v.title, durationS = v.durationS, thumbUrl = v.thumbUrl, album = v.album, filmedAt = v.filmedAt)
            }
        } ?: emptyList()
        return VideoCatalog(movies, shows, recent, youtube, kinds, libraries, home, watched = parseWatched(root["watched"]))
    }

    private fun JsonElement?.strOrNull(): String? {
        val p = this as? kotlinx.serialization.json.JsonPrimitive ?: return null
        if (p is kotlinx.serialization.json.JsonNull) return null
        return p.content.takeIf { it.isNotEmpty() }
    }

    private fun JsonElement?.intOrNullSafe(): Int? {
        val p = this as? kotlinx.serialization.json.JsonPrimitive ?: return null
        if (p is kotlinx.serialization.json.JsonNull) return null
        return p.intOrNull ?: p.doubleOrNull?.toInt()
    }

    private fun JsonElement?.doubleOrNullSafe(): Double? {
        val p = this as? kotlinx.serialization.json.JsonPrimitive ?: return null
        if (p is kotlinx.serialization.json.JsonNull) return null
        return p.doubleOrNull
    }

    private fun JsonElement?.boolOrNull(): Boolean? {
        val p = this as? kotlinx.serialization.json.JsonPrimitive ?: return null
        if (p is kotlinx.serialization.json.JsonNull) return null
        return p.content.toBooleanStrictOrNull() ?: (p.intOrNull?.let { it != 0 })
    }

    private fun parseGenreIds(el: JsonElement?, genreMap: Map<String, String>): List<String> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { g ->
            val key = g.strOrNull() ?: return@mapNotNull null
            genreMap[key] ?: key.takeIf { it.toIntOrNull() == null }
        }
    }

    private fun parseMovies(
        el: JsonElement?,
        fields: Map<String, Int>,
        genreMap: Map<String, String>,
    ): List<CatalogMovie> {
        val arr = el as? JsonArray ?: return emptyList()
        fun JsonArray.col(name: String): JsonElement? = fields[name]?.let { getOrNull(it) }
        return arr.mapNotNull { item ->
            when (item) {
                is JsonArray -> CatalogMovie(
                    id = item.col("id").intOrNullSafe() ?: return@mapNotNull null,
                    title = item.col("title").strOrNull() ?: return@mapNotNull null,
                    year = item.col("year").intOrNullSafe(),
                    runtimeSeconds = item.col("runtime_seconds").intOrNullSafe(),
                    contentRating = item.col("content_rating").strOrNull(),
                    rating = item.col("rating").doubleOrNullSafe(),
                    genres = parseGenreIds(item.col("genre_ids") ?: item.col("genres"), genreMap),
                    addedAt = item.col("added_at").strOrNull(),
                    hasPoster = item.col("has_poster").boolOrNull() ?: true,
                    hasBackdrop = item.col("has_backdrop").boolOrNull() ?: false,
                    studio = item.col("studio").strOrNull(),
                    tmdbId = item.col("tmdb_id").intOrNullSafe(),
                    libraryId = item.col("library_id").intOrNullSafe(),
                    collectionId = item.col("collection_id").intOrNullSafe(),
                    collection = item.col("collection").strOrNull(),
                )
                is JsonObject -> CatalogMovie(
                    id = item["id"].intOrNullSafe() ?: return@mapNotNull null,
                    title = item["title"].strOrNull() ?: return@mapNotNull null,
                    year = item["year"].intOrNullSafe(),
                    runtimeSeconds = item["runtime_seconds"].intOrNullSafe(),
                    contentRating = item["content_rating"].strOrNull(),
                    rating = item["rating"].doubleOrNullSafe(),
                    genres = parseGenreIds(item["genres"] ?: item["genre_ids"], genreMap),
                    addedAt = item["added_at"].strOrNull(),
                    hasPoster = item["has_poster"].boolOrNull() ?: true,
                    hasBackdrop = item["has_backdrop"].boolOrNull() ?: false,
                    studio = item["studio"].strOrNull(),
                    tmdbId = item["tmdb_id"].intOrNullSafe(),
                    collectionId = item["collection_id"].intOrNullSafe(),
                    collection = item["collection"].strOrNull(),
                )
                else -> null
            }
        }
    }

    private fun parseShows(
        el: JsonElement?,
        fields: Map<String, Int>,
        genreMap: Map<String, String>,
    ): List<CatalogShow> {
        val arr = el as? JsonArray ?: return emptyList()
        fun JsonArray.col(name: String): JsonElement? = fields[name]?.let { getOrNull(it) }
        return arr.mapNotNull { item ->
            when (item) {
                is JsonArray -> {
                    val rawEps = (item.col("episodes") as? JsonArray)
                        ?.mapNotNull { it as? JsonArray }
                        .orEmpty()
                    val epsCount = item.col("episode_count").intOrNullSafe()
                        ?: rawEps.size
                    CatalogShow(
                        id = item.col("id").intOrNullSafe() ?: return@mapNotNull null,
                        title = item.col("title").strOrNull() ?: return@mapNotNull null,
                        year = item.col("year").intOrNullSafe(),
                        network = item.col("network").strOrNull(),
                        contentRating = item.col("content_rating").strOrNull(),
                        rating = item.col("rating").doubleOrNullSafe(),
                        genres = parseGenreIds(item.col("genre_ids") ?: item.col("genres"), genreMap),
                        addedAt = item.col("added_at").strOrNull(),
                        hasPoster = item.col("has_poster").boolOrNull() ?: true,
                        hasBackdrop = item.col("has_backdrop").boolOrNull() ?: false,
                        episodeCount = epsCount,
                        tmdbId = item.col("tmdb_id").intOrNullSafe(),
                        libraryId = item.col("library_id").intOrNullSafe(),
                        episodes = rawEps,
                    )
                }
                is JsonObject -> {
                    val rawEps = (item["episodes"] as? JsonArray)
                        ?.mapNotNull { it as? JsonArray }
                        .orEmpty()
                    CatalogShow(
                        id = item["id"].intOrNullSafe() ?: return@mapNotNull null,
                        title = item["title"].strOrNull() ?: return@mapNotNull null,
                        year = item["year"].intOrNullSafe(),
                        network = item["network"].strOrNull(),
                        contentRating = item["content_rating"].strOrNull(),
                        rating = item["rating"].doubleOrNullSafe(),
                        genres = parseGenreIds(item["genres"] ?: item["genre_ids"], genreMap),
                        addedAt = item["added_at"].strOrNull(),
                        hasPoster = item["has_poster"].boolOrNull() ?: true,
                        hasBackdrop = item["has_backdrop"].boolOrNull() ?: false,
                        episodeCount = item["episode_count"].intOrNullSafe() ?: rawEps.size,
                        tmdbId = item["tmdb_id"].intOrNullSafe(),
                        episodes = rawEps,
                    )
                }
                else -> null
            }
        }
    }

    private fun parseRecentEpisodes(el: JsonElement?): List<CatalogRecentEpisode> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            CatalogRecentEpisode(
                id = obj["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null,
                showId = obj["show_id"]?.jsonPrimitive?.intOrNull ?: 0,
                showTitle = obj["show_title"].strOrNull() ?: "",
                seasonNumber = obj["season_number"]?.jsonPrimitive?.intOrNull ?: 1,
                episodeNumber = obj["episode_number"]?.jsonPrimitive?.intOrNull ?: 1,
                title = obj["title"].strOrNull(),
                hasStill = obj["has_still"].boolOrNull() ?: false,
                addedAt = obj["added_at"].strOrNull(),
                runtimeSeconds = obj["runtime_seconds"]?.jsonPrimitive?.intOrNull,
                seasonId = obj["season_id"]?.jsonPrimitive?.intOrNull,
                hasSeasonPoster = obj["has_season_poster"].boolOrNull() ?: false,
                airDate = obj["air_date"].strOrNull(),
                overview = obj["overview"].strOrNull(),
                // this profile's place (core/player/watched_overlay.with_place):
                // the decoder listed its fields and skipped these, so the home
                // rows' episode cards never got a bar (Dec 4)
                positionSeconds = obj["position_seconds"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                durationSeconds = obj["duration_seconds"]?.jsonPrimitive?.doubleOrNull?.toInt(),
                watched = obj["watched"].boolOrNull() ?: false,
                landscapeUrl = obj["landscape_url"].strOrNull(),
                posterUrl = obj["poster_url"].strOrNull(),
            )
        }
    }

    /** the profile's watched ids per kind: the cards' check */
    private fun parseWatched(el: JsonElement?): CatalogWatched {
        val obj = el as? JsonObject ?: return CatalogWatched()
        fun ids(key: String) = (obj[key] as? JsonArray)?.mapNotNull { it.strOrNull() } ?: emptyList()
        return CatalogWatched(movie = ids("movie"), episode = ids("episode"), youtube = ids("youtube"))
    }

    /** a movie's place rides beside the compact movie rows, keyed by id */
    private fun withMoviePlaces(movies: List<CatalogMovie>, el: JsonElement?): List<CatalogMovie> {
        val places = ((el as? JsonObject)?.get("movie") as? JsonObject) ?: return movies
        if (places.isEmpty()) return movies
        return movies.map { m ->
            val place = places[m.id.toString()] as? JsonObject ?: return@map m
            m.copy(
                positionSeconds = place["position_seconds"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                durationSeconds = place["duration_seconds"]?.jsonPrimitive?.doubleOrNull?.toInt(),
                watched = place["watched"].boolOrNull() ?: false,
            )
        }
    }

    private fun parseYoutube(el: JsonElement?): List<CatalogYoutube> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val id = obj["id"].strOrNull() ?: obj["youtube_id"].strOrNull() ?: return@mapNotNull null
            CatalogYoutube(
                id = id,
                youtubeId = obj["youtube_id"].strOrNull() ?: id,
                title = obj["title"].strOrNull() ?: "",
                durationSeconds = obj["duration_seconds"]?.jsonPrimitive?.intOrNull,
                publishedAt = obj["published_at"].strOrNull(),
                thumbnailUrl = obj["thumbnail_url"].strOrNull(),
                channelId = obj["channel_id"].strOrNull(),
                channelTitle = obj["channel_title"].strOrNull(),
                channelAvatar = obj["channel_avatar"].strOrNull(),
                seasonPoster = obj["season_poster"].strOrNull(),
                viewCount = obj["view_count"].strOrNull()?.toLongOrNull(),
                quality = obj["quality"].strOrNull(),
                addedAt = obj["added_at"].strOrNull(),
                positionSeconds = obj["position_seconds"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                watched = obj["watched"].boolOrNull() ?: false,
            )
        }
    }
}

// ── Real Listening History & Stats (/api/stats/cached, /api/stats/recent, etc.) ──

@Serializable
data class StatsTopArtist(
    val id: Int? = null,
    val name: String = "",
    @SerialName("play_count")
    val playCount: Int = 0,
    @SerialName("image_url")
    val imageUrl: String? = null,
)

@Serializable
data class StatsTopAlbum(
    val id: Int? = null,
    val name: String = "",
    val artist: String = "",
    @SerialName("artist_id")
    val artistId: Int? = null,
    @SerialName("play_count")
    val playCount: Int = 0,
    @SerialName("image_url")
    val imageUrl: String? = null,
)

@Serializable
data class StatsTopTrack(
    val id: Int? = null,
    val name: String = "",
    val artist: String = "",
    val album: String? = null,
    @SerialName("artist_id")
    val artistId: Int? = null,
    @SerialName("play_count")
    val playCount: Int = 0,
    @SerialName("image_url")
    val imageUrl: String? = null,
    @SerialName("album_id")
    val albumId: Int? = null,
)

@Serializable
data class StatsRecentTrack(
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    @SerialName("played_at")
    val playedAt: String? = null,
    @SerialName("image_url")
    val imageUrl: String? = null,
    @SerialName("artist_db_id")
    val artistDbId: Int? = null,
)

@Serializable
data class StatsGenreCount(
    val genre: String = "",
    val count: Int = 0,
)

@Serializable
data class ListeningStatsSnapshot(
    val topArtists: List<StatsTopArtist> = emptyList(),
    val topAlbums: List<StatsTopAlbum> = emptyList(),
    val topTracks: List<StatsTopTrack> = emptyList(),
    val recent: List<StatsRecentTrack> = emptyList(),
    val genres: List<StatsGenreCount> = emptyList(),
)

@Serializable
data class ResolvedTrackInfo(
    val id: Int,
    val title: String = "",
    @SerialName("artist_name")
    val artistName: String? = null,
    @SerialName("album_title")
    val albumTitle: String? = null,
    @SerialName("image_url")
    val imageUrl: String? = null,
    @SerialName("artist_id")
    val artistId: Int? = null,
    @SerialName("album_id")
    val albumId: Int? = null,
)

/** where a converted stream really starts (a copied picture begins on a keyframe) */
data class TranscodeStart(val start: Double, val seek: Double)

// ── Up Next & Video Playlists ────────────────────────────────────────────────

@Serializable
data class VideoPlaylistEntry(
    val id: Int? = null,
    val position: Int? = null,
    @SerialName("item_type")
    val itemType: String,
    @SerialName("item_id")
    val itemId: String,
    val title: String = "",
    val subtitle: String = "",
    val artwork: String? = null,
    @SerialName("duration_s")
    val durationS: Double = 0.0,
    @SerialName("parent_id")
    val parentId: String? = null,
)

@Serializable
data class UpNextResponse(
    val success: Boolean = false,
    val reason: String = "none",
    val label: String? = null,
    val items: List<VideoPlaylistEntry> = emptyList(),
)

@Serializable
data class VideoPlaylistSummary(
    val id: Int,
    val name: String,
    val description: String = "",
    @SerialName("item_count")
    val itemCount: Int = 0,
    @SerialName("total_duration_s")
    val totalDurationS: Double = 0.0,
    @SerialName("cover_artwork")
    val coverArtwork: String? = null,
    @SerialName("updated_at")
    val updatedAt: Double = 0.0,
)

@Serializable
data class VideoPlaylistDetail(
    val id: Int,
    val name: String,
    val description: String = "",
    @SerialName("item_count")
    val itemCount: Int = 0,
    @SerialName("total_duration_s")
    val totalDurationS: Double = 0.0,
    @SerialName("cover_artwork")
    val coverArtwork: String? = null,
    @SerialName("updated_at")
    val updatedAt: Double = 0.0,
    val items: List<VideoPlaylistEntry> = emptyList(),
)

@Serializable
internal data class VideoPlaylistsEnvelope(
    val success: Boolean = false,
    val playlists: List<VideoPlaylistSummary> = emptyList(),
)

@Serializable
internal data class VideoPlaylistEnvelope(
    val success: Boolean = false,
    val playlist: VideoPlaylistDetail? = null,
)

@Serializable
internal data class CreateVideoPlaylistRequest(
    val name: String,
    val description: String = "",
    val items: List<VideoPlaylistEntry> = emptyList(),
)

// ── HLS VOD Transcoding & Quality Switching ──────────────────────────────────

@Serializable
data class HlsQualityOption(
    val id: String,
    val label: String,
    @SerialName("max_height")
    val maxHeight: Int? = null,
)

@Serializable
data class HlsCapabilities(
    val qualities: List<HlsQualityOption> = emptyList(),
    @SerialName("active_sessions")
    val activeSessions: Int = 0,
    @SerialName("hdr_tonemap")
    val hdrTonemap: Boolean = false,
)

@Serializable
data class HlsVodSession(
    @SerialName("session_id")
    val sessionId: String,
    val quality: String = "original",
    @SerialName("start_s")
    val startS: Double = 0.0,
    @SerialName("playlist_url")
    val playlistUrl: String,
    @SerialName("copy_video")
    val copyVideo: Boolean = false,
    @SerialName("copy_audio")
    val copyAudio: Boolean = false,
    val tonemap: Boolean = false,
)

@Serializable
internal data class HlsStartRequest(
    val kind: String,
    val id: Int,
    val quality: String = "original",
    @SerialName("start_s")
    val startS: Double = 0.0,
    val audio: Int = 0,
    @SerialName("replace_session_id")
    val replaceSessionId: String? = null,
    @SerialName("hdr_supported")
    val hdrSupported: Boolean = false,
)

@Serializable
internal data class HlsStartEnvelope(
    val success: Boolean = false,
    val session: HlsVodSession? = null,
    val error: String? = null,
)

// ── Video Trickplay Seek Thumbnails ──────────────────────────────────────────

@Serializable
data class TrickplayManifest(
    @SerialName("tile_width")
    val tileWidth: Int = 320,
    @SerialName("tile_height")
    val tileHeight: Int = 180,
    val cols: Int = 10,
    val rows: Int = 10,
    @SerialName("interval_s")
    val intervalS: Int = 10,
    @SerialName("sprite_count")
    val spriteCount: Int = 0,
    @SerialName("sprite_url_template")
    val spriteUrlTemplate: String = "",
)

@Serializable
internal data class TrickplayEnvelope(
    val success: Boolean = false,
    val available: Boolean = false,
    val manifest: TrickplayManifest? = null,
)

// ── Real Live TV (HDHomeRun / IPTV / M3U) ────────────────────────────────────

@Serializable
data class LiveTvChannel(
    val id: String,
    @SerialName("guide_number")
    val guideNumber: String? = null,
    val name: String,
    @SerialName("logo_url")
    val logoUrl: String? = null,
    /** the station logo the server picked: an admin's own, the playlist's, then the guide's (#2691) */
    val logo: String? = null,
    /** the lineup groups it's in (the playlist's group-title, split on ';') */
    val groups: List<String> = emptyList(),
    @SerialName("group_title")
    val groupTitle: String? = null,
    @SerialName("source_name")
    val sourceName: String? = null,
    @SerialName("source_kind")
    val sourceKind: String? = null,
    val enabled: Boolean = true,
)

@Serializable
data class LiveTvProgram(
    val title: String = "",
    val subtitle: String? = null,
    val description: String? = null,
    @SerialName("start_ts")
    val startTs: Double = 0.0,
    @SerialName("end_ts")
    val endTs: Double = 0.0,
    /** the feed's marks (#2693), 0 or 1 as the server sends them */
    @SerialName("is_live") val isLive: Int = 0,
    @SerialName("is_new") val isNew: Int = 0,
    @SerialName("is_repeat") val isRepeat: Int = 0,
    @SerialName("is_premiere") val isPremiere: Int = 0,
    /** SD, HD or UHD, or unknown */
    @SerialName("video_quality") val videoQuality: String? = null,
    val rating: String? = null,
    val category: String? = null,
    /** every category the feed gives, in its order (#2694) */
    val categories: List<String> = emptyList(),
    /** a 1-hour block for a channel with no guide data: no marks, no category */
    val placeholder: Boolean = false,
    /** the airing's own picture, when the feed has one */
    @SerialName("icon_url") val iconUrl: String? = null,
)

/** the station logo to show: the server's pick, else the playlist's (older servers) */
val LiveTvChannel.stationLogo: String? get() = logo?.takeIf { it.isNotBlank() } ?: logoUrl

@Serializable
data class LiveTvTuneSession(
    @SerialName("channel_id")
    val channelId: String = "",
    @SerialName("channel_name")
    val channelName: String = "",
    @SerialName("playlist_url")
    val playlistUrl: String = "",
    val viewers: Int = 1,
    @SerialName("timeshift_seconds")
    val timeshiftSeconds: Int = 0,
)

@Serializable
internal data class LiveTvChannelsEnvelope(
    val success: Boolean = false,
    val channels: List<LiveTvChannel> = emptyList(),
)

@Serializable
internal data class LiveTvProgramsEnvelope(
    val success: Boolean = false,
    val programs: Map<String, List<LiveTvProgram>> = emptyMap(),
)

@Serializable
internal data class LiveTvTuneEnvelope(
    val success: Boolean = false,
    val session: LiveTvTuneSession? = null,
    val error: String? = null,
    val message: String? = null,
)

/** /api/library/v2/quick-search: the search box's music answer */
@Serializable
data class MusicQuickSearch(
    val artists: List<LibArtist> = emptyList(),
    val albums: List<LibAlbum> = emptyList(),
    val songs: List<LibSong> = emptyList(),
)


/** a span the server found in a video: an intro, a recap, the credits */
@Serializable
data class VideoMarker(
    val kind: String = "",
    val start: Double = 0.0,
    val end: Double = 0.0,
    val source: String = "",
    val label: String? = null,
    @SerialName("post_credits") val postCredits: MarkerSpan? = null,
)

@Serializable
data class MarkerSpan(val start: Double = 0.0, val end: Double = 0.0)

@Serializable
internal data class MarkersEnvelope(val markers: List<VideoMarker> = emptyList())
