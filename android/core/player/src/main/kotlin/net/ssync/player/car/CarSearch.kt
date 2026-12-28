package net.ssync.player.car

import java.text.Normalizer
import net.ssync.player.GenreShelf
import net.ssync.player.MusicChannel
import net.ssync.player.MusicPlaylist
import net.ssync.player.MusicQuickSearch
import net.ssync.player.car.CarIds.How

/**
 * what the assistant heard. it often knows which part is which ("play the
 * album ..."): [focus] is what they asked for, the rest its names
 */
internal data class CarAsk(
    val query: String,
    val focus: Focus? = null,
    val artist: String? = null,
    val album: String? = null,
    val title: String? = null,
    val genre: String? = null,
    val playlist: String? = null,
) {
    enum class Focus { ARTIST, ALBUM, SONG, GENRE, PLAYLIST }
}

internal object CarSearch {
    /** what the phone's assistant sends beside the words (MediaStore.EXTRA_MEDIA_FOCUS and its names) */
    fun heard(query: String, extra: (String) -> String?): CarAsk {
        fun name(key: String) = extra("android.intent.extra.$key")?.trim()?.takeIf { it.isNotEmpty() }
        return CarAsk(
            query = query,
            focus = when (extra("android.intent.extra.focus")?.substringAfterLast('/')) {
                "artist" -> CarAsk.Focus.ARTIST
                "album" -> CarAsk.Focus.ALBUM
                "audio" -> CarAsk.Focus.SONG
                "genre" -> CarAsk.Focus.GENRE
                "playlist" -> CarAsk.Focus.PLAYLIST
                else -> null
            },
            artist = name("artist"), album = name("album"), title = name("title"), genre = name("genre"), playlist = name("playlist"),
        )
    }

    private val MARKS = Regex("\\p{Mn}+")
    private val APOSTROPHES = Regex("['’`]")
    private val BETWEEN = Regex("[^\\p{L}\\p{N}]+")

    /** how it sounds, more or less: "Beyoncé" and "beyonce", "The Beatles" and "beatles" */
    fun plain(name: String?): String = Normalizer.normalize(name.orEmpty(), Normalizer.Form.NFD)
        .replace(MARKS, "").replace(APOSTROPHES, "").replace("&", " and ").lowercase().split(BETWEEN).filter { it.isNotEmpty() }
        .let { if (it.size > 1 && it.first() == "the") it.drop(1) else it }.joinToString(" ")

    /** "abbey road by the beatles": the title and who it's by. null: they didn't say */
    fun split(ask: CarAsk): Pair<String, String?> {
        val named = when (ask.focus) {
            CarAsk.Focus.ALBUM -> ask.album
            CarAsk.Focus.SONG -> ask.title
            else -> null
        }
        if (named != null) return named to ask.artist
        val at = ask.query.lastIndexOf(" by ", ignoreCase = true)
        return if (at <= 0) ask.query to ask.artist else ask.query.substring(0, at).trim() to ask.query.substring(at + 4).trim().ifEmpty { null }
    }

    /**
     * the id to play. a name said in full wins, in the order a person means it:
     * an artist, their playlist, an album, a song, a genre, the book or the show
     * of that name ([spoken]). then the server's best song
     */
    fun pick(ask: CarAsk, hits: MusicQuickSearch, playlists: List<MusicPlaylist>, channels: List<MusicChannel>, spoken: String? = null): String? {
        val (what, by) = split(ask)
        val title = plain(what)
        val whole = plain(ask.query)
        val artist = plain(by)
        fun same(name: String?, said: String) = said.isNotEmpty() && plain(name) == said
        // word by word: "me" isn't in "some band"
        fun theirs(name: String?) = artist.isEmpty() || " ${plain(name)} ".let { it.isNotBlank() && (" $artist " in it || it in " $artist ") }

        val albums = hits.albums.filter { it.tracksPresent > 0 }
        fun artistNamed(said: String) = hits.artists.firstOrNull { same(it.name, said) }?.let { CarIds.play(How.SHUFFLE, "artist:${it.id}") }
        fun playlistNamed(said: String) = playlists.filter { it.trackCount > 0 }
            .let { all -> all.firstOrNull { same(it.name, said) } ?: all.firstOrNull { same(it.name, said.removeSuffix(" playlist")) } }
            ?.let { CarIds.play(How.PLAY, "playlist:${it.idString}") }
        fun genreNamed(name: String) = (GenreShelf.genres(channels) + GenreShelf.moods(channels))
            .firstOrNull { GenreShelf.key(it.name) == GenreShelf.key(name) || same(it.name, plain(name).removeSuffix(" music")) }
            ?.let { CarIds.play(How.SHUFFLE, "channel:${it.id}") }
        // all of it first: "stand by me" is a song, and not "stand" by me
        fun albumNamed() = (albums.firstOrNull { same(it.title, whole) } ?: albums.firstOrNull { same(it.title, title) && theirs(it.artistName) })
            ?.let { CarIds.play(How.PLAY, "album:${it.id}") }
        fun songNamed() = (hits.songs.firstOrNull { same(it.title, whole) } ?: hits.songs.firstOrNull { same(it.title, title) && theirs(it.artistName) })
            ?.let { CarIds.song(it.id) }
        // a little of the name: "radiohead's ok computer", "the new taylor swift"
        fun anyAlbum() = albums.firstOrNull { theirs(it.artistName) }?.let { CarIds.play(How.PLAY, "album:${it.id}") }
        fun anySong() = (hits.songs.firstOrNull { theirs(it.artistName) } ?: hits.songs.firstOrNull())?.let { CarIds.song(it.id) }
        fun anyArtist() = hits.artists.firstOrNull()?.let { CarIds.play(How.SHUFFLE, "artist:${it.id}") }

        when (ask.focus) {
            CarAsk.Focus.ARTIST -> (artistNamed(plain(ask.artist ?: ask.query)) ?: anyArtist())?.let { return it }
            CarAsk.Focus.PLAYLIST -> playlistNamed(plain(ask.playlist ?: ask.query))?.let { return it }
            CarAsk.Focus.GENRE -> genreNamed(ask.genre ?: ask.query)?.let { return it }
            CarAsk.Focus.ALBUM -> (albumNamed() ?: anyAlbum())?.let { return it }
            CarAsk.Focus.SONG -> songNamed()?.let { return it }
            null -> Unit
        }
        return artistNamed(whole) ?: playlistNamed(whole) ?: albumNamed() ?: songNamed() ?: genreNamed(ask.query)
            ?: spoken ?: anySong() ?: anyAlbum() ?: anyArtist()
    }
}
