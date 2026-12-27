package net.ssync.player

import androidx.media3.common.MediaItem
import net.ssync.network.VisitPaths

/** which songs fade into each other */
object CrossfadeRules {
    /** [repeatOne]: the same song comes next, whatever the queue says */
    fun fades(now: SameAlbum.Song, next: SameAlbum.Song, repeatOne: Boolean, smartGapless: Boolean): Boolean = when {
        repeatOne || !now.isSong || !next.isSong -> false
        else -> !(smartGapless && SameAlbum.of(now, next))
    }

    /** the two by their places in the queue: a fade made here needs no more */
    fun rows(now: MediaItem, next: MediaItem): MixPair =
        MixPair(MusicQueue.rowOf(now), MusicQueue.rowOf(next), MixPair.NOBODYS, MixPair.NOBODYS, null)

    /** the two as the server knows them, to ask it for the sound between them. null: it doesn't have both */
    fun pair(now: MediaItem, next: MediaItem): MixPair? = pair(
        MusicQueue.rowOf(now), now.mediaId, now.localConfiguration?.uri?.toString(),
        MusicQueue.rowOf(next), next.mediaId, next.localConfiguration?.uri?.toString(),
    )

    internal fun pair(row: String, id: String, url: String?, nextRow: String, nextId: String, nextUrl: String?): MixPair? {
        // a friend's song has that server's number, a song nobody has yet has none
        fun known(id: String, url: String?) =
            id.toIntOrNull()?.takeIf { url != null && VisitPaths.friendId(url) == null && MissingSong.read(url) == null }
        val from = known(id, url) ?: return null
        val to = known(nextId, nextUrl) ?: return null
        if (from == to || row.isEmpty() || nextRow.isEmpty()) return null
        return MixPair(row, nextRow, from, to, SongPlaysClient.baseOf(url!!) ?: SongPlaysClient.baseOf(nextUrl!!))
    }
}

/**
 * two neighbours from one album run into each other as they do on the record,
 * also in a playlist. a song that isn't in the library has only the album's
 * and its own artist's name
 */
object SameAlbum {
    data class Song(val type: String?, val albumId: String?, val url: String?) {
        val isSong: Boolean get() = (type ?: "track") == "track"
    }

    fun of(a: Song, b: Song): Boolean {
        val one = key(a) ?: return false
        return one == key(b)
    }

    private fun key(s: Song): String? {
        if (!s.isSong) return null
        // an album's number means that album on the server it's from
        s.albumId?.takeIf { it.isNotBlank() }?.let { return "${VisitPaths.friendId(s.url) ?: 0}:$it" }
        val (_, song) = MissingSong.read(s.url) ?: return null
        val album = song.album?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return "$album by ${song.artist.trim().lowercase()}"
    }
}
