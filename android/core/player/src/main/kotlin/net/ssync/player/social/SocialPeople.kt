package net.ssync.player.social

import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import net.ssync.player.PlaylistTrackItem

/*
 * people on this server and on others, by MetaSync (soulsync api/social.py).
 * every word in here is somebody else's: shown as text, never followed.
 */

/** what they're playing, as they share it */
@Serializable
data class Presence(
    @SerialName("track_title") val title: String = "",
    @SerialName("artist_name") val artist: String = "",
    @SerialName("album_name") val album: String = "",
    val paused: Boolean = false,
    @SerialName("duration_ms") val durationMs: Long = 0,
    @SerialName("position_ms") val positionMs: Long = 0,
    /** a time as text, or seconds, or milliseconds */
    @SerialName("updated_at") val updatedAt: JsonElement? = null,
    /** your copy of it. only on their page */
    val song: PlayedSong? = null,
) {
    private val saidAt: Long?
        get() {
            val raw = updatedAt as? JsonPrimitive ?: return null
            raw.doubleOrNull?.let { return (if (it < 1e12) it * 1000 else it).toLong() }
            val text = raw.contentOrNull ?: return null
            return runCatching { Instant.parse(text).toEpochMilli() }
                .recoverCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
        }

    /** old news is none, and neither is a time that hasn't been yet: another server's clock can be off */
    fun isOn(now: Long): Boolean = title.isNotBlank() && (saidAt?.let { now - it in -60_000L..FRESH_MS } == true)

    /** where in the song they are [now] */
    fun placeAt(now: Long): Long =
        (positionMs + if (paused) 0 else (now - (saidAt ?: now)).coerceAtLeast(0)).coerceIn(0, durationMs.coerceAtLeast(0))

    companion object {
        const val FRESH_MS = 5 * 60_000L
    }
}

/** somebody, the way a list shows them */
@Serializable
data class Person(
    val handle: String = "",
    @SerialName("display_name") val displayName: String = "",
    val bio: String = "",
    /** a small webp that came along. there's never an address to load */
    @SerialName("avatar_data_url") val avatar: String = "",
    @SerialName("avatar_color") val color: String = "",
    /** how their page is dressed */
    @SerialName("template_id") val template: String? = null,
    val accent: String? = null,
    /** in a search: this one is you */
    val you: Boolean = false,
    val presence: Presence? = null,
    /** 0 to 100 */
    @SerialName("taste_match") val match: Double? = null,
    @SerialName("stats_snapshot") val stats: PlayedMost? = null,
    /** friends with messages on have one. what they're sent is sealed for it, on the server */
    @SerialName("enc_public_key") val messageKey: String? = null,
) {
    val name: String get() = displayName.ifBlank { "@$handle" }
}

/** your own, as far as an app needs it */
@Serializable
data class OwnPage(
    val handle: String = "",
    @SerialName("display_name") val displayName: String = "",
    val bio: String = "",
    @SerialName("avatar_data_url") val avatar: String = "",
    @SerialName("avatar_color") val color: String = "",
    @SerialName("template_id") val template: String? = null,
    val accent: String? = null,
    val enabled: Boolean = false,
    @SerialName("friend_code") val code: String = "",
    /** public, code_only or friends_only */
    val visibility: String = "code_only",
    @SerialName("show_now_playing") val showsPlaying: Boolean = false,
    @SerialName("show_top_plays") val showsMost: Boolean = true,
    @SerialName("show_playlists") val showsPlaylists: Boolean = true,
) {
    val person: Person get() = Person(handle, displayName, bio, avatar, color, template, accent)

    /** as it's sent: no room around the words, a handle without its @ */
    val tidy: OwnPage get() = copy(handle = handle.trim().removePrefix("@").lowercase(), displayName = displayName.trim(), bio = bio.trim())

    /** what the server would say no to, before it's asked */
    val problem: String?
        get() = tidy.run {
            when {
                displayName.isEmpty() -> "Your page needs a name."
                !HANDLE.matches(handle) || ".." in handle || "--" in handle || handle.last() in "._-" ->
                    "An @handle has 3 to 24 lowercase letters or numbers. A dot, dash or underscore can go in between."
                else -> null
            }
        }

    companion object {
        const val NAME_MAX = 64
        const val HANDLE_MAX = 24
        const val BIO_MAX = 280
        private val HANDLE = Regex("[a-z0-9][a-z0-9._-]{2,23}")
    }
}

/** how a save went. kept on your server either way; [sent]: people on other servers see it too */
@Serializable
data class SavedPage(
    val sent: Boolean = false,
    @SerialName("look_waits") val lookWaits: Boolean = false,
    val message: String = "",
    val code: String = "",
    val profile: OwnPage? = null,
)

/** a friendship that isn't one yet, or is blocked */
@Serializable
data class Pending(@SerialName("friendship_id") val id: String = "", val profile: Person = Person())

@Serializable
data class SocialOverview(
    /** null: this profile never made a page */
    val profile: OwnPage? = null,
    val household: List<Person> = emptyList(),
    val friends: List<Person> = emptyList(),
    val incoming: List<Pending> = emptyList(),
    val outgoing: List<Pending> = emptyList(),
    val blocked: List<Pending> = emptyList(),
    val configured: Boolean = false,
    /** whose plays your top plays are: own, household, or shared (then they're never sent) */
    val listening: String = "own",
    /** why friends on other servers can't be shown right now */
    val trouble: String? = null,
) {
    /** they have a page, and others can find it */
    val on: Boolean get() = profile?.enabled == true

    /** who's listening this minute, the ones with something on before the paused ones */
    fun listening(now: Long): List<Person> =
        (friends + household).distinctBy { it.handle }.filter { it.presence?.isOn(now) == true }.sortedBy { it.presence?.paused == true }

    /** what this handle is to you */
    fun knows(handle: String): Tie = when {
        handle == profile?.handle -> Tie.YOU
        household.any { it.handle == handle } -> Tie.HOUSE
        friends.any { it.handle == handle } -> Tie.FRIEND
        blocked.any { it.profile.handle == handle } -> Tie.BLOCKED
        outgoing.any { it.profile.handle == handle } -> Tie.ASKED
        incoming.any { it.profile.handle == handle } -> Tie.ASKS
        else -> Tie.NONE
    }
}

enum class Tie { YOU, HOUSE, FRIEND, BLOCKED, ASKED, ASKS, NONE }

/** an artist they play: your page of them, or the music around them */
@Serializable
data class PlayedArtist(
    val name: String = "",
    @SerialName("play_count") val plays: Int = 0,
    @SerialName("artist_id") val artistId: Int? = null,
    @SerialName("image_url") val imageUrl: String? = null,
)

/** a song they play a lot, with your copy of it when you have one */
@Serializable
data class PlayedSong(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    @SerialName("play_count") val plays: Int = 0,
    @SerialName("track_id") val trackId: Int? = null,
    @SerialName("album_id") val albumId: Int? = null,
    @SerialName("duration_ms") val durationMs: Long = 0,
    @SerialName("image_url") val imageUrl: String? = null,
    val unplayable: String? = null,
) {
    /** the way a playlist has it, so it plays like one */
    val row: PlaylistTrackItem
        get() = PlaylistTrackItem(
            title = title, artist = artist, album = album.ifBlank { null }, trackId = trackId, albumId = albumId,
            durationMs = durationMs.takeIf { it > 0 }, unplayable = unplayable, imageUrl = imageUrl,
        )
}

@Serializable
data class PlayedAlbum(
    val title: String = "",
    val artist: String = "",
    @SerialName("play_count") val plays: Int = 0,
    @SerialName("album_id") val albumId: Int? = null,
    @SerialName("image_url") val imageUrl: String? = null,
)

@Serializable
data class PlayedGenre(val name: String = "", val share: Double = 0.0)

@Serializable
data class PlayedIn(
    val minutes: Double = 0.0,
    @SerialName("play_count") val plays: Int = 0,
    @SerialName("unique_artists") val artistCount: Int = 0,
    @SerialName("top_artists") val artists: List<PlayedArtist> = emptyList(),
    @SerialName("top_tracks") val songs: List<PlayedSong> = emptyList(),
    @SerialName("top_genres") val genres: List<PlayedGenre> = emptyList(),
)

@Serializable
data class PlayedMost(
    @SerialName("period_30d") val month: PlayedIn? = null,
    @SerialName("period_6m") val half: PlayedIn? = null,
    @SerialName("top_albums") val albums: List<PlayedAlbum> = emptyList(),
) {
    /** somebody new, or away for a month, only has the longer one */
    val spans: List<PlayedSpan>
        get() = PlayedSpan.entries.filter { of(it).artists.isNotEmpty() }

    fun of(span: PlayedSpan): PlayedIn = (if (span == PlayedSpan.MONTH) month else half) ?: PlayedIn()
}

enum class PlayedSpan(val label: String) { MONTH("Last 30 days"), HALF("Last 6 months") }

/** an artist you both play, and who plays them how much */
@Serializable
data class SharedArtist(
    val name: String = "",
    val mine: Int = 0,
    val theirs: Int = 0,
    @SerialName("artist_id") val artistId: Int? = null,
    @SerialName("image_url") val imageUrl: String? = null,
)

/** how much of a span you have in common, 0 to 1 */
@Serializable
data class TastePart(@SerialName("artist_overlap") val artists: Double = 0.0, @SerialName("genre_similarity") val genres: Double = 0.0)

@Serializable
data class TasteParts(@SerialName("per_period") val spans: TasteSpans = TasteSpans())

@Serializable
data class TasteSpans(@SerialName("period_30d") val month: TastePart = TastePart(), @SerialName("period_6m") val half: TastePart = TastePart())

/** your own page: how it stands with others */
@Serializable
data class OwnView(
    @SerialName("on_metasync") val onMetaSync: Boolean = false,
    /** metasync doesn't have the look you picked yet */
    @SerialName("look_waits") val lookWaits: Boolean = false,
    val visibility: String = "",
    @SerialName("show_top_plays") val showsPlays: Boolean = false,
)

/** a profile page */
@Serializable
data class PersonPage(
    val profile: Person = Person(),
    @SerialName("taste_match") val match: Double? = null,
    @SerialName("taste_breakdown") val parts: TasteParts? = null,
    val shared: List<SharedArtist> = emptyList(),
    @SerialName("shared_genres") val sharedGenres: List<String> = emptyList(),
    /** artists they play that you don't have */
    @SerialName("in_their_rotation") val rotation: List<PlayedArtist> = emptyList(),
    val playlists: List<CatalogEntry> = emptyList(),
    /** the month they joined, 2026-12 */
    val since: String? = null,
    /** null: somebody else's */
    val own: OwnView? = null,
)

/** a playlist from both your top plays */
@Serializable
data class Blend(
    @SerialName("playlist_id") val playlistId: Int = 0,
    val name: String = "",
    @SerialName("track_count") val songs: Int = 0,
    @SerialName("owned_count") val here: Int = 0,
)
