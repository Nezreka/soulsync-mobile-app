package net.ssync.player

import java.security.MessageDigest

/** what the library says a song is: its artist, its album and that album's id */
data class TrackMeta(
    val artist: String = "",
    val album: String = "",
    val albumId: String = "",
)

/** where to look a downloaded song's details up: its playlist, or its album */
sealed class TrackMetaLookup {
    /** a player playlist key: user:<id>, mirror:<id>, discover:<key> or a bare id */
    data class Playlist(val key: String) : TrackMetaLookup()
    data class Album(val albumId: Int) : TrackMetaLookup()
}

/**
 * a downloaded song keeps its own artist, album and cover, not the
 * playlist's it came in. songs saved before that was kept get them filled in
 * when the server's reachable: only the details and a small cover change,
 * never the audio file
 */
object OfflineTrackMeta {
    const val ALBUM_ART = "/api/library/v2/artwork/album/"

    private val albumArtId = Regex("""/api/library/v2/artwork/album/(\d+)""")

    fun albumArt(albumId: String): String = "$ALBUM_ART$albumId?size=thumb"

    /** the album id in the server's album cover path, null for anything else */
    fun albumIdFromArt(path: String?): String? = path?.let { albumArtId.find(it)?.groupValues?.get(1) }

    /**
     * a song's own cover path. a playlist or artist download once stored the
     * playlist's cover on its songs: that one doesn't count as the song's
     */
    fun ownArtwork(t: DownloadTask): String? {
        val a = t.artwork?.takeIf { it.isNotBlank() }
        val isGroupArt = a != null && a == t.groupArtwork && t.groupType != "album"
        return when {
            a != null && !isGroupArt -> a
            t.albumId.isNotBlank() -> albumArt(t.albumId)
            else -> null
        }
    }

    /** the album a song is on, best known: its own id, its cover, its album group */
    fun albumIdOf(t: DownloadTask): String? = t.albumId.takeIf { it.isNotBlank() }
        ?: albumIdFromArt(ownArtwork(t))
        ?: t.groupId.takeIf { t.groupType == "album" && it.toIntOrNull() != null }
        ?: t.parentId?.takeIf { t.groupType in setOf("", "album", "track") && it.toIntOrNull() != null }

    fun needsMeta(t: DownloadTask): Boolean = t.itemType == "track" && (t.albumId.isBlank() || t.artist.isBlank())

    /** a downloaded song whose saved cover isn't its own (none, or the playlist's) */
    fun needsArt(t: DownloadTask): Boolean {
        if (t.itemType != "track" || t.state != TaskState.DOWNLOADED) return false
        val own = ownArtwork(t)?.takeIf { it.startsWith("/api/") } ?: return false
        return t.localArtwork.isBlank() || t.localArtFor != own
    }

    /** what to ask the server, fewest calls first: one per playlist, then one per album */
    fun lookups(tasks: List<DownloadTask>): List<TrackMetaLookup> {
        val missing = tasks.filter(::needsMeta)
        val playlists = missing.filter { it.groupType == "playlist" && it.groupId.isNotBlank() }
            .map { it.groupId }.distinct().map { TrackMetaLookup.Playlist(it) }
        val albums = missing.filter { it.groupType != "playlist" }
            .mapNotNull { albumIdOf(it)?.toIntOrNull() }.distinct().map { TrackMetaLookup.Album(it) }
        return playlists + albums
    }

    /** the songs that weren't in their playlist's list any more: asked for by album */
    fun albumFallbacks(tasks: List<DownloadTask>, asked: Set<Int>): List<TrackMetaLookup.Album> =
        tasks.filter { needsMeta(it) && it.groupType == "playlist" }
            .mapNotNull { albumIdOf(it)?.toIntOrNull() }.distinct().filter { it !in asked }
            .map { TrackMetaLookup.Album(it) }

    /** "user:12" / "mirror:12" / "12" -> (false, "12"); "discover:abc" -> (true, "abc") */
    fun playlistRef(key: String): Pair<Boolean, String>? {
        val kind = key.substringBefore(':', "")
        val ref = key.substringAfter(':')
        return when {
            kind.isEmpty() && key.toIntOrNull() != null -> false to key
            kind in setOf("user", "mirror") && ref.toIntOrNull() != null -> false to ref
            kind == "discover" && ref.isNotBlank() -> true to ref
            else -> null
        }
    }

    /**
     * fill [found] (by track id) onto the songs missing it. only the details
     * change: state, files, bytes and the queue stay exactly as they were
     */
    fun apply(tasks: List<DownloadTask>, found: Map<String, TrackMeta>): List<DownloadTask> = tasks.map { t ->
        if (!needsMeta(t)) return@map t
        val m = found[t.itemId] ?: return@map t
        val albumId = m.albumId.ifBlank { t.albumId }
        val artist = m.artist.ifBlank { t.artist }
        val album = m.album.ifBlank { t.album }
        val art = t.artwork?.takeIf { it.isNotBlank() }
        val notItsOwn = art == null || (art == t.groupArtwork && t.groupType != "album")
        t.copy(
            artist = artist,
            album = album,
            albumId = albumId,
            artwork = if (notItsOwn) albumId.takeIf { it.isNotBlank() }?.let(::albumArt) ?: t.artwork else t.artwork,
            subtitle = t.subtitle.ifBlank { listOf(artist, album).filter { it.isNotBlank() }.joinToString(" · ") },
        )
    }

    /** covers to fetch: each path once, however many songs share it */
    fun artNeeded(tasks: List<DownloadTask>): List<String> =
        tasks.filter(::needsArt).mapNotNull(::ownArtwork).distinct()

    /** the saved cover for [path] goes on every song that needs it; old copies nobody uses come back to delete */
    fun withArt(tasks: List<DownloadTask>, path: String, file: String): Pair<List<DownloadTask>, List<String>> {
        val replaced = mutableSetOf<String>()
        val next = tasks.map { t ->
            if (needsArt(t) && ownArtwork(t) == path) {
                if (t.localArtwork.isNotBlank() && t.localArtwork != file) replaced += t.localArtwork
                t.copy(localArtwork = file, localArtFor = path)
            } else t
        }
        val stillUsed = next.map { it.localArtwork }.toSet()
        return next to replaced.filter { it !in stillUsed }
    }

    /** one file per cover, so the songs of one album share it */
    fun artFileName(path: String): String {
        val hex = MessageDigest.getInstance("SHA-1").digest(path.toByteArray()).joinToString("") { "%02x".format(it) }
        return "cover-${hex.take(16)}.art"
    }

    /** the row's words under a song: "artist · album", or what the server said */
    fun line(t: DownloadTask): String =
        listOf(t.artist, t.album).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { t.subtitle }
}
