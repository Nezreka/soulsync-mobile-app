package net.ssync.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** what a read of GET /api/sides came back as */
sealed interface SidesRead {
    /** the server said which sides are off */
    data class Known(val off: Set<String>) : SidesRead

    /** the server answered but can't say: an older server (no /api/sides), a refusal, a page */
    data object Unknown : SidesRead

    /** the server couldn't be reached */
    data object Unreachable : SidesRead
}

/**
 * the sides of soulsync a server can turn off for everyone (soulsync #2783),
 * music too since #3051. unknown always means on: a side is only hidden when
 * the server said so.
 */
object ServerSides {
    const val VIDEO = "video"
    const val AUDIOBOOKS = "audiobooks"
    const val PODCASTS = "podcasts"
    const val GAMES = "games"
    const val MUSIC = "music"
    val ALL = setOf(MUSIC, VIDEO, AUDIOBOOKS, PODCASTS, GAMES)

    private val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

    /** the sides an /api/sides answer says are off, or null when it isn't one */
    fun parseOff(body: String): Set<String>? {
        val root = runCatching { lenient.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        if ((root["success"] as? JsonPrimitive)?.booleanOrNull == false) return null
        val sides = root["sides"] as? JsonObject ?: return null
        return sides.entries
            .filter { (side, v) -> side in ALL && ((v as? JsonObject)?.get("on") as? JsonPrimitive)?.booleanOrNull == false }
            .map { it.key }
            .toSet()
    }

    /**
     * what's off after a read. a server that can't say shows everything; one
     * that couldn't be reached keeps the last answer it gave (nothing at first)
     */
    fun next(previous: Set<String>, read: SidesRead): Set<String> = when (read) {
        is SidesRead.Known -> read.off
        SidesRead.Unknown -> emptySet()
        SidesRead.Unreachable -> previous
    }

    /** the player places (the web player's ids) an off side takes away, like the web player's nav */
    fun hiddenPlaces(off: Set<String>): Set<String> = buildSet {
        if (VIDEO in off) {
            addAll(
                listOf(
                    "/player/movies", "/player/tv", "/player/youtube", "/player/video-playlists",
                    "/player/calendar", "/player/watchlist",
                ),
            )
        }
        if (MUSIC in off) {
            add("/player/music")
            add("/player/music/playlists")
        }
        // a channel is made of videos or of music
        if (MUSIC in off && VIDEO in off) add("/player/guide")
        if (PODCASTS in off) add("/player/podcasts")
        if (AUDIOBOOKS in off) add("/player/audiobooks")
        if (GAMES in off) add("/player/games")
    }

    /** a library's own page (movie, show, home videos) stays only while video is on */
    fun showsLibraryKind(kind: String, off: Set<String>): Boolean =
        VIDEO !in off || kind !in setOf("movie", "show", "home")

    /** live games are asked for only while games is on */
    fun pollsGames(off: Set<String>): Boolean = GAMES !in off

    /**
     * home's video catalog is fresh: same server, young enough, and either it
     * has titles or video is off (an off side's empty catalog is the answer,
     * not a load that went wrong)
     */
    fun catalogFresh(sameServer: Boolean, hasTitles: Boolean, videoOff: Boolean, ageMs: Long, maxAgeMs: Long): Boolean =
        sameServer && (hasTitles || videoOff) && ageMs < maxAgeMs
}
