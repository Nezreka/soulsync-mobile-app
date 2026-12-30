package net.ssync.player

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.text.DateFormat
import java.util.Date

/** a song Hear found, and when */
@Serializable
data class HeardSong(val at: Long, val song: HearResult)

/** the songs found so far, newest first */
object HeardSongs {
    const val MOST = 60
    private val json = Json { ignoreUnknownKeys = true }
    private val rows = ListSerializer(HeardSong.serializer())

    /** the same song again moves to the top, it isn't there twice */
    fun with(songs: List<HeardSong>, song: HearResult, now: Long): List<HeardSong> =
        (listOf(HeardSong(now, song.copy(micAt = 0L))) + songs.filterNot { same(it.song, song) }).take(MOST)

    /** liked or wished for since: its place and its time stay */
    fun learned(songs: List<HeardSong>, song: HearResult): List<HeardSong> =
        songs.map { if (same(it.song, song)) it.copy(song = song.copy(micAt = 0L)) else it }

    fun same(a: HearResult, b: HearResult): Boolean {
        val x = a.recording ?: return false
        val y = b.recording ?: return false
        if (!x.recordingMbid.isNullOrBlank() && x.recordingMbid == y.recordingMbid) return true
        return x.title.trim().equals(y.title.trim(), ignoreCase = true) && x.artist.trim().equals(y.artist.trim(), ignoreCase = true)
    }

    fun write(songs: List<HeardSong>): String = json.encodeToString(rows, songs)

    /** nothing kept, or nothing that can be read: an empty list */
    fun read(text: String?): List<HeardSong> =
        text?.let { runCatching { json.decodeFromString(rows, it) }.getOrNull() }.orEmpty().filter { it.song.hasRealIdentity }

    fun ago(at: Long, now: Long): String {
        val minutes = (now - at).coerceAtLeast(0) / 60_000
        return when {
            minutes < 1 -> "Just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 24 * 60 -> "${minutes / 60} h ago"
            minutes < 48 * 60 -> "Yesterday"
            minutes < 14 * 24 * 60 -> "${minutes / 1440} days ago"
            else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(at))
        }
    }
}
