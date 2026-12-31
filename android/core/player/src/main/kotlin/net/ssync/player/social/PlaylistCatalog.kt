package net.ssync.player.social

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * playlists other soulsync servers published to MetaSync, and the ones this
 * profile keeps from them (api/playlist_catalog.py, api/playlist_follows.py)
 */

@Serializable
data class CatalogSong(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    @SerialName("duration_ms") val durationMs: Long = 0,
)

@Serializable
data class CatalogFollow(val id: Int = 0, val mode: String = "mirror", @SerialName("playlist_id") val playlistId: Int? = null)

@Serializable
data class CatalogEntry(
    /** this server's own name for it: opens it whole */
    val key: String = "",
    /** what MetaSync calls it, for a report. empty from an older server */
    @SerialName("catalog_id") val catalogId: String = "",
    val name: String = "",
    val description: String = "",
    @SerialName("owner_name") val owner: String = "",
    @SerialName("server_name") val server: String = "",
    /** mirror: a copy here that stays in step. stream: it plays from their server */
    val mode: String = "mirror",
    val genres: List<String> = emptyList(),
    @SerialName("user_tags") val tags: List<String> = emptyList(),
    @SerialName("track_count") val songCount: Int = 0,
    /** the first few. [CatalogWhole] has them all */
    val tracks: List<CatalogSong> = emptyList(),
    val cover: String? = null,
    val artists: Int = 0,
    @SerialName("artists_here") val artistsHere: Int = 0,
    @SerialName("share_url") val link: String = "",
    @SerialName("updated_at") val updatedAt: Double? = null,
    @SerialName("already_followed") val followed: Boolean = false,
    val follow: CatalogFollow? = null,
    /** published from this very server */
    @SerialName("from_here") val fromHere: Boolean = false,
    /** your own playlist behind it */
    @SerialName("playlist_id") val playlistId: Int? = null,
) {
    val mirrors: Boolean get() = mode != "stream"

    /** how much of it is your kind of music, 0 to 1 */
    val fit: Double get() = if (artists > 0) artistsHere.toDouble() / artists else 0.0

    /** what it is to you already, in a word */
    val yours: String?
        get() = when {
            playlistId != null -> "Yours"
            follow != null || followed -> if ((follow?.mode ?: mode) == "mirror") "Mirrored" else "Following"
            fromHere -> "From this server"
            else -> null
        }

    /** your playlist of it: your own, or the copy that stays in step */
    val here: Int? get() = playlistId ?: follow?.takeIf { it.mode == "mirror" }?.playlistId

    /** the follow that plays from their server */
    val streamed: Int? get() = follow?.takeIf { it.mode == "stream" }?.id
}

/** one with all its songs. [have]: which are in the library, null when that couldn't be looked up */
@Serializable
data class CatalogWhole(val entry: CatalogEntry = CatalogEntry(), val have: List<Boolean>? = null)

@Serializable
data class CatalogPage(
    val configured: Boolean = true,
    val results: List<CatalogEntry> = emptyList(),
    /** the search failed, the catalog isn't empty. no_catalog: this metasync is from before it */
    val error: String? = null,
    val more: Boolean = false,
)

/** one filter at a time: a genre, or one of a maker's own tags */
data class CatalogFilter(val value: String, val tag: Boolean = false) {
    /** one server's Rock is another's rock, and the catalog matches both */
    fun same(other: CatalogFilter?): Boolean = other != null && tag == other.tag && value.equals(other.value, ignoreCase = true)

    companion object {
        /** the most common first. the active one stays when what's under it no longer carries it */
        fun row(entries: List<CatalogEntry>, active: CatalogFilter?): List<CatalogFilter> {
            val seen = LinkedHashMap<String, Pair<CatalogFilter, Int>>()
            for (e in entries) for (chip in e.genres.map { CatalogFilter(it) } + e.tags.map { CatalogFilter(it, tag = true) }) {
                val key = "${chip.tag}|${chip.value.lowercase()}"
                seen[key] = (seen[key]?.first ?: chip) to (seen[key]?.second ?: 0) + 1
            }
            val row = seen.values.sortedByDescending { it.second }.take(24).map { it.first }
            return if (active == null || row.any { it.same(active) }) row else listOf(active) + row
        }
    }
}

/** a playlist kept from somebody else's server */
@Serializable
data class Followed(
    val id: Int = 0,
    val name: String = "",
    val mode: String = "mirror",
    /** the other server's address */
    val origin: String = "",
    /** a mirror's playlist here */
    @SerialName("playlist_id") val playlistId: Int? = null,
    /** how the last look at it went */
    val state: String = "ok",
    @SerialName("track_count") val songCount: Int = 0,
    val cover: String? = null,
) {
    val mirrors: Boolean get() = mode != "stream"
    val host: String get() = origin.substringAfter("://").trimEnd('/')

    /** what's wrong with it, in a few words */
    val problem: String?
        get() = when (state) {
            "unreachable" -> "Can't reach that server right now"
            "claimed" -> "Another server follows this link now"
            "clock" -> "Your server's clock is off"
            "gone" -> "This link has ended"
            "unreadable" -> "Add this link again"
            else -> null
        }
}

/** what a pasted link leads to */
@Serializable
data class LinkedList(
    val name: String = "",
    val mode: String = "mirror",
    val count: Int = 0,
    val origin: String = "",
    val cover: String? = null,
    /** the follow there already is */
    val following: Int? = null,
    /** may this profile follow it: one that plays from there is for who may play songs from elsewhere */
    val allowed: Boolean = true,
) {
    val mirrors: Boolean get() = mode != "stream"
    val host: String get() = origin.substringAfter("://").trimEnd('/')
}

/** a song of a playlist that plays from the other server */
@Serializable
data class FollowedSong(
    /** what the other server plays it by. null: it can't play it either */
    val id: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    @SerialName("duration_ms") val durationMs: Long = 0,
)

@Serializable
data class FollowedPage(val follow: Followed = Followed(), val description: String = "", val songs: List<FollowedSong> = emptyList())

@Serializable
data class CopiedPlaylist(val id: Int = 0, val name: String = "", @SerialName("track_count") val songs: Int = 0)
