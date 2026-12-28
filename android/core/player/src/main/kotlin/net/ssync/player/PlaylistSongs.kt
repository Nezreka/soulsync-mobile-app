package net.ssync.player

import java.text.Collator
import java.text.Normalizer

/** how a playlist's page lists its songs. what it shows is what its Play plays */
enum class SongSort(val label: String) {
    ORDER("Playlist order"),
    ADDED("Date added"),
    TITLE("Title"),
    ARTIST("Artist"),
    ALBUM("Album"),
    LENGTH("Length"),
    SOUND("By sound"),
}

/** a song and its place in the playlist, from 1 */
data class PlacedSong(val place: Int, val song: PlaylistTrackItem)

/** the songs of a playlist in another order, or fewer of them. pure, so it's tested */
object PlaylistSongs {
    fun placed(songs: List<PlaylistTrackItem>): List<PlacedSong> = songs.mapIndexed { i, s -> PlacedSong(s.position ?: (i + 1), s) }

    /** the ones worth offering. [byServer]: a friend's playlist and a mix have no order by sound to ask for */
    fun sorts(songs: List<PlaylistTrackItem>, byServer: Boolean): List<SongSort> = SongSort.entries.filter {
        when (it) {
            SongSort.ADDED -> songs.any { s -> !s.addedAt.isNullOrBlank() }
            SongSort.SOUND -> byServer && songs.count { s -> s.trackId != null } > 2
            else -> true
        }
    }

    /** [flow]: the server's order by sound; until it's here the playlist's own */
    fun sorted(songs: List<PlacedSong>, sort: SongSort, flow: SoundOrder? = null): List<PlacedSong> {
        if (sort == SongSort.ORDER) return songs
        val text = Collator.getInstance().apply { strength = Collator.PRIMARY }
        fun by(what: (PlaylistTrackItem) -> String) = Comparator<PlacedSong> { a, b -> text.compare(what(a.song), what(b.song)) }
        return when (sort) {
            // newest first, the ones nobody kept a date for last
            SongSort.ADDED -> songs.sortedByDescending { it.song.addedAt.orEmpty() }
            SongSort.TITLE -> songs.sortedWith(by { it.title })
            SongSort.ARTIST -> songs.sortedWith(by { it.artist }.then(by { it.album.orEmpty() }))
            SongSort.ALBUM -> songs.sortedWith(by { it.album.orEmpty() })
            SongSort.LENGTH -> songs.sortedBy { it.song.durationMs ?: 0L }
            else -> {
                val at = flow?.order?.withIndex()?.associate { (i, place) -> place to i }.orEmpty()
                if (at.isEmpty()) songs else songs.sortedBy { at[it.place] ?: Int.MAX_VALUE }
            }
        }
    }

    /** what was typed, in a title, an artist or an album. accents don't matter */
    fun find(songs: List<PlacedSong>, typed: String): List<PlacedSong> {
        val words = plain(typed).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return songs
        return songs.filter { s ->
            val all = plain("${s.song.title} ${s.song.artist} ${s.song.album.orEmpty()}")
            words.all { it in all }
        }
    }

    private val MARKS = Regex("\\p{Mn}+")
    private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase().trim()

    /** what the order by sound went by */
    fun soundLine(flow: SoundOrder?, failed: Boolean): String = when {
        failed -> "Couldn't work out an order. Try again in a moment."
        flow == null -> "Working out an order…"
        flow.tooLong -> "This playlist is too long to order by sound."
        flow.order.isEmpty() || flow.analysed < 3 -> "SoulSync doesn't know the sound of enough of these songs yet."
        flow.analysed >= flow.total -> "Each song leads into the next, by sound, key and tempo."
        else -> "Ordered by the sound of ${flow.analysed} of ${flow.total} songs. The rest aren't in your library, or SoulSync doesn't know their sound yet."
    }

    /** there is an order by sound to play or keep */
    fun hasFlow(flow: SoundOrder?): Boolean = flow != null && !flow.tooLong && flow.order.isNotEmpty() && flow.analysed >= 3
}

/** a playlist being changed on its edit page: nothing is saved until it's asked for */
data class PlaylistDraft(val was: List<PlacedSong>, val now: List<PlacedSong> = was) {
    /** what goes to the server: first the songs that went, then the places of the ones left in their new order */
    data class Plan(val out: List<PlaylistPick>, val order: List<Int>?)

    val changed: Boolean get() = now.map { it.place } != was.map { it.place }

    /** a song without a [PlaylistTrackItem.key] stays: the server couldn't tell which one is meant */
    fun without(place: Int): PlaylistDraft = copy(now = now.filter { it.place != place || it.song.key == null })

    /** the song at [place] right behind the one at [above], or first */
    fun after(place: Int, above: Int?): PlaylistDraft {
        val song = now.firstOrNull { it.place == place } ?: return this
        val rest = now - song
        val at = if (above == null) 0 else rest.indexOfFirst { it.place == above } + 1
        if (above != null && at == 0) return this
        return copy(now = rest.take(at) + song + rest.drop(at))
    }

    fun plan(): Plan {
        val left = now.mapTo(HashSet()) { it.place }
        val out = was.filter { it.place !in left }.mapNotNull { s -> s.song.key?.let { PlaylistPick(s.place, it) } }
        // the server counts from 1 again once they're gone
        val after = was.filter { it.place in left }.withIndex().associate { (i, s) -> s.place to i + 1 }
        val order = now.mapNotNull { after[it.place] }
        return Plan(out, order.takeIf { it != it.sorted() })
    }
}
