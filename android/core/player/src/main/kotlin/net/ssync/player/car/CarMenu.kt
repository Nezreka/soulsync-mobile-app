package net.ssync.player.car

import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import net.ssync.player.ArtistTopTrack
import net.ssync.player.GenreShelf
import net.ssync.player.LibAlbum
import net.ssync.player.LibSong
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicListening
import net.ssync.player.MusicPlaylist
import net.ssync.player.MusicQuickSearch
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlaylistOrder
import net.ssync.player.PlaylistTrackItem
import net.ssync.player.RadioSet
import net.ssync.player.orNull
import net.ssync.player.car.CarIds.How

/** the server didn't answer: another of its addresses may */
internal class NoAnswer : Exception()

private fun <T> MusicApiResult<T>.data(): T? = (this as? MusicApiResult.Success)?.data
private fun <T> MusicApiResult<T>.need(): T = data() ?: throw NoAnswer()

/**
 * what the car shows and what a tap plays, over the calls the phone's pages
 * use. short lists and few steps: someone is driving
 */
internal class CarMenu(
    private val api: PlayerApiClient,
    private val scope: CoroutineScope,
    private val random: Random = Random.Default,
    val books: CarBooks = CarBooks(api, scope),
) {
    /** the songs the last search showed: a song on its own comes with its title */
    @Volatile private var found: Map<Int, CarSong> = emptyMap()

    suspend fun rows(id: String): List<CarRow> = when (id) {
        CarIds.LISTEN -> listen()
        CarIds.LIBRARY -> library()
        CarIds.PLAYLISTS -> playlists()
        CarIds.RECENT -> api.fetchRecentAlbums(limit = 40).need().filter { it.id > 0 }.map { it.row(card = true) }
        CarIds.ARTISTS -> artists("")
        CarIds.ALBUMS -> albums("")
        CarIds.BOOKS -> books.books()
        CarIds.PODCASTS -> books.shows()
        else -> CarIds.thing(id)?.let { inside(it) }.orEmpty()
    }.ifEmpty { listOf(note(id, "Nothing here yet")) }

    private suspend fun inside(what: CarIds.Thing): List<CarRow> = when (what.kind) {
        "artists" -> artists(what.key)
        "albums" -> albums(what.key)
        "artist" -> what.number?.let { artist(it) }.orEmpty()
        "podcast" -> what.number?.let { books.episodes(it) }.orEmpty()
        "top" -> songs(what).mapNotNull { it.row(from = "$what") }
        "album", "playlist", "mix" -> {
            val songs = songs(what)
            val acts = if (songs.size < 2) emptyList() else listOfNotNull(
                CarRow(CarIds.play(How.SHUFFLE, "$what"), "Shuffle", icon = CarIcon.SHUFFLE, plays = true),
                CarRow(CarIds.play(How.RADIO, "$what"), "Radio", "Songs that sound like these", icon = CarIcon.RADIO, plays = true)
                    .takeIf { what.kind != "mix" },
            )
            acts + songs.take(MOST_ROWS).map { it.row(from = "$what") }
        }
        else -> emptyList()
    }

    // ── the tabs ──

    /** one tap each. a part the server is slow with is left out, it's there the next time */
    private suspend fun listen(): List<CarRow> {
        val playlists = scope.async { api.fetchPlaylists().data() }
        val heard = scope.async { api.fetchMusicListening().data() }
        val mixes = scope.async { api.fetchDiscoverPlaylists().data() }
        val channels = scope.async { api.fetchMusicChannels().data() }
        val begun = scope.async { books.begun("Go on listening") }
        val until = System.currentTimeMillis() + LONGEST_MS
        suspend fun <T> kotlinx.coroutines.Deferred<T>.inTime(): T? = by(until)

        val liked = playlists.inTime()
        val listening = heard.inTime()
        val made = mixes.inTime()
        val stations = channels.inTime()
        val spoken = begun.inTime()
        if (liked == null && listening == null && made == null && stations == null) throw NoAnswer()
        return buildList {
            add(CarRow(CarIds.SHUFFLE, "Shuffle my library", "Songs from all over it", icon = CarIcon.SHUFFLE, plays = true))
            liked.orEmpty().firstOrNull { it.liked && it.trackCount > 0 }?.let {
                add(CarRow(CarIds.play(How.SHUFFLE, "playlist:${it.idString}"), it.name, count(it.trackCount), icon = CarIcon.HEART, plays = true))
            }
            addAll(spoken.orEmpty())
            listening?.recent.orEmpty().take(6).forEach {
                add(CarRow(CarIds.play(How.PLAY, "album:${it.albumId}"), it.title, it.artist, "album/${it.albumId}", plays = true, group = "Jump back in", card = true))
            }
            made.orEmpty().filter { it.trackCount > 0 }.take(12).forEach {
                add(CarRow(CarIds.play(How.PLAY, "mix:${it.key}"), it.title, it.subtitle, picture(it.coverUrl ?: it.coverTiles.firstOrNull()), plays = true, group = "Made for you", card = true))
            }
            listening?.favourites().orEmpty().take(8).forEach {
                add(CarRow(CarIds.play(How.RADIO, "artist:${it.artistId}"), it.name, "Radio", "artist/${it.artistId}", plays = true, group = "Artist radio", card = true))
            }
            fun stations(group: String, list: List<net.ssync.player.MusicChannel>, most: Int) = list.take(most).forEach {
                add(CarRow(CarIds.play(How.SHUFFLE, "channel:${it.id}"), it.name, count(it.trackItems.size), it.trackItems.firstNotNullOfOrNull { t -> t.albumId }?.let { a -> "album/$a" }, plays = true, group = group, card = true))
            }
            stations("Moods", GenreShelf.moods(stations.orEmpty()), 12)
            stations("Genres", GenreShelf.genres(stations.orEmpty()), 24)
        }
    }

    /** books and podcasts only for who has some, and may have them */
    private suspend fun library(): List<CarRow> {
        val anyBooks = scope.async { books.anyBooks() }
        val anyShows = scope.async { books.anyShows() }
        val until = System.currentTimeMillis() + LONGEST_MS / 2
        return listOfNotNull(
            CarRow(CarIds.RECENT, "Recently added", icon = CarIcon.NEW, cards = true),
            CarRow(CarIds.ARTISTS, "Artists", icon = CarIcon.ARTISTS),
            CarRow(CarIds.ALBUMS, "Albums", icon = CarIcon.ALBUMS, cards = true),
            CarRow(CarIds.BOOKS, "Audiobooks", icon = CarIcon.BOOKS, cards = true).takeIf { anyBooks.by(until) == true },
            CarRow(CarIds.PODCASTS, "Podcasts", icon = CarIcon.PODCASTS, cards = true).takeIf { anyShows.by(until) == true },
        )
    }

    private suspend fun <T> kotlinx.coroutines.Deferred<T>.by(until: Long): T? =
        withTimeoutOrNull((until - System.currentTimeMillis()).coerceAtLeast(1)) { await() }

    private suspend fun playlists(): List<CarRow> =
        PlaylistOrder.shown(api.fetchPlaylists().need()).filter { it.trackCount > 0 }.take(MOST_ROWS).map { p ->
            CarRow("playlist:${p.idString}", p.name, count(p.trackCount), if (p.liked) null else p.picture(), icon = if (p.liked) CarIcon.HEART else null)
        }

    // ── the library ──

    /** a long list opens by its first letter: nobody scrolls past 3,000 names at the wheel */
    private suspend fun artists(letter: String): List<CarRow> {
        val page = api.fetchArtistsPage(limit = MOST_ROWS, letter = letter).need()
        if (letter.isEmpty() && page.hasNext) return letters("artists")
        return page.items.map { CarRow("artist:${it.id}", it.name, art = "artist/${it.id}") }
    }

    private suspend fun albums(letter: String): List<CarRow> {
        val page = api.fetchAlbumsPage(limit = MOST_ROWS, sort = "title", letter = letter).need()
        if (letter.isEmpty() && page.hasNext) return letters("albums")
        return page.items.filter { it.tracksPresent > 0 }.map { it.row(card = true) }
    }

    private fun letters(of: String): List<CarRow> = CarIds.LETTERS.map { CarRow("$of:$it", it, cards = of == "albums") }

    private suspend fun artist(id: Int): List<CarRow> {
        val a = api.fetchArtistDetail(id).need()
        fun List<LibAlbum>.under(group: String) = filter { it.tracksPresent > 0 }.map { it.row(card = true, group = group, about = it.year?.toString()) }
        val albums = a.albums.under("Albums") + a.eps.under("EPs") + a.singles.under("Singles") + a.appearsOn.under("Appears on")
        if (albums.isEmpty()) return emptyList()
        return listOf(
            CarRow(CarIds.play(How.SHUFFLE, "artist:$id"), "Shuffle ${a.name}", icon = CarIcon.SHUFFLE, plays = true),
            CarRow(CarIds.play(How.RADIO, "artist:$id"), "${a.name} radio", "And songs that sound like it", icon = CarIcon.RADIO, plays = true),
            CarRow("top:$id", "Top songs", icon = CarIcon.HEART),
        ) + albums.take(MOST_ROWS)
    }

    // ── what plays ──

    suspend fun play(id: String): CarQueue? {
        if (id == CarIds.SHUFFLE) return shuffle(emptyMap()) ?: CarQueue(api.fetchLibraryShuffle().need().map { it.song() })
        CarIds.picked(id)?.let { (song, from) -> return picked(song, from) }
        val (how, what) = CarIds.playing(id) ?: return null
        books.play(what)?.let { return it }
        if (how == How.RADIO) radio(what)?.let { return it }
        // an artist's songs without an end, a playlist or an album is what it is
        if (how != How.PLAY && what.kind == "artist") what.number?.let { shuffle(mapOf("artist" to "$it")) }?.let { return it }
        val songs = songs(what).ifEmpty { return null }
        return what.queue(if (how == How.PLAY) songs else songs.shuffled(random))
    }

    /** a song from a list brings the rest of it. one on its own (a search) goes on with songs like it */
    private suspend fun picked(id: Int, from: CarIds.Thing?): CarQueue {
        val list = from?.let { songs(it) }.orEmpty()
        val at = list.indexOfFirst { it.id == id }
        if (from != null && at >= 0) return from.queue(list, at)
        val radio = api.next.radio(id).orNull()
        val song = found[id] ?: radio?.seed?.song() ?: CarSong(id, null, null, null)
        return CarQueue(listOf(song) + radio?.tracks.orEmpty().map { it.song() }.filter { it.id != id }, foundFrom = 1)
    }

    private fun CarIds.Thing.queue(songs: List<CarSong>, start: Int = 0) = CarQueue(
        songs, start,
        playlist = number.takeIf { kind == "playlist" },
        mix = key.takeIf { kind == "mix" },
    )

    private suspend fun radio(what: CarIds.Thing): CarQueue? {
        val set = RadioSet.entries.firstOrNull { it.path == what.kind } ?: return null
        val radio = api.next.radio(set, what.number ?: return null).orNull() ?: return null
        val songs = listOfNotNull(radio.seed) + radio.tracks
        return CarQueue(songs.map { it.song() }, foundFrom = 0).takeIf { songs.isNotEmpty() }
    }

    private suspend fun shuffle(view: Map<String, String>): CarQueue? =
        api.next.startShuffle(view).orNull()?.takeIf { it.songs.isNotEmpty() }?.let { b ->
            CarQueue(b.songs.map { it.song() }, spot = b.spot.takeIf { it.after != null })
        }

    private suspend fun songs(what: CarIds.Thing): List<CarSong> = when (what.kind) {
        "album" -> what.number?.let { api.fetchAlbumDetail(it).need() }?.let { al ->
            al.tracks.filter { it.isOwned }.mapIndexed { i, t ->
                CarSong(t.id!!, t.displayTitle(i + 1), t.artists.firstOrNull()?.name?.takeIf { it.isNotBlank() } ?: al.primaryArtist?.name, al.id)
            }
        }
        "playlist" -> what.number?.let { api.fetchPlaylistDetail(it).need() }?.tracks?.songs()
        "mix" -> api.fetchDiscoverPlaylistDetail(what.key).need().songs.songs()
        "artist", "top" -> what.number?.let { api.fetchArtistTopTracks(it, limit = 30).need() }?.map { it.song() }
        "channel" -> api.fetchMusicChannels().need().firstOrNull { it.id == what.key }?.trackItems?.map { CarSong(it.id, it.title, it.artist, it.albumId) }
        else -> null
    }.orEmpty()

    // ── search, typed or said ──

    suspend fun search(query: String): List<CarRow> {
        val spoken = scope.async { runCatching { books.named(query) }.getOrDefault(emptyList()) }
        val hits = look(query)
        return playlistsNamed(query).map { CarRow("playlist:${it.idString}", it.name, count(it.trackCount), it.picture(), group = "Playlists") } +
            hits.artists.take(5).map { CarRow("artist:${it.id}", it.name, art = "artist/${it.id}", group = "Artists") } +
            hits.albums.filter { it.tracksPresent > 0 }.take(8).map { it.row(group = "Albums") } +
            spoken.await() +
            hits.songs.take(20).map { it.song().row(from = null, group = "Songs") }
    }

    private suspend fun look(query: String): MusicQuickSearch {
        val hits = api.quickSearchMusic(query).data() ?: MusicQuickSearch(songs = api.fetchSongs(search = query, limit = 40).need())
        found = hits.songs.associate { it.id to it.song() }
        return hits
    }

    private suspend fun playlistsNamed(query: String): List<MusicPlaylist> = CarSearch.plain(query).let { q ->
        if (q.length < 2) emptyList() else api.fetchPlaylists().data().orEmpty().filter { it.trackCount > 0 && CarSearch.plain(it.name).contains(q) }.take(3)
    }

    /** the one thing somebody asked for by voice */
    suspend fun asked(ask: CarAsk): CarQueue? {
        val (what, by) = CarSearch.split(ask)
        // "the podcast ..." is no song's name
        val said = if (ask.focus == null || ask.focus == CarAsk.Focus.SONG) runCatching { books.said(ask.query) }.getOrNull() else null
        if (said?.sure == true) return play(said.id)
        val hits = look(ask.query)
        // "abbey road by the beatles" is in no title: then by the title alone
        val more = if (by != null && what != ask.query) look(what) else MusicQuickSearch()
        val pick = CarSearch.pick(
            ask,
            MusicQuickSearch(hits.artists + more.artists, hits.albums + more.albums, hits.songs + more.songs),
            api.fetchPlaylists().data().orEmpty(),
            api.fetchMusicChannels().data().orEmpty(),
            spoken = said?.id,
        ) ?: return null
        found = (hits.songs + more.songs).associate { it.id to it.song() }
        return play(pick)
    }

    // ── the pieces ──

    private fun LibAlbum.row(card: Boolean = false, group: String? = null, about: String? = artistName) =
        CarRow("album:$id", title, about, "album/$id", group = group, card = card)

    private fun MusicPlaylist.picture() = picture(imageUrl ?: coverTiles.firstOrNull())
    private fun picture(url: String?): String? = url?.takeIf { it.isNotBlank() }?.let { "cover/$it" }

    private fun CarSong.row(from: String?, group: String? = null) =
        CarRow(CarIds.song(id, from), title.orEmpty(), artist, albumId?.let { "album/$it" }, plays = true, group = group)

    private fun LibSong.song() = CarSong(id, title, artistName, albumId)
    private fun ArtistTopTrack.song() = CarSong(id, title, artist, albumId)
    private fun List<PlaylistTrackItem>.songs() = mapNotNull { t -> t.trackId?.let { CarSong(it, t.title, t.artist, t.albumId) } }
    private fun MusicListening.favourites() = heavyRotation.ifEmpty { allTimeArtists }

    companion object {
        const val MOST_ROWS = 200
        /** a car gives up on a list that takes longer */
        const val LONGEST_MS = 6_000L

        fun note(list: String, text: String, about: String? = null) = CarRow("${CarIds.AGAIN}:$list", text, about)
        fun count(songs: Int) = if (songs == 1) "1 song" else "$songs songs"
    }
}

/** the same for what's downloaded. no server in it: it works in a tunnel */
internal class KeptMenu(private val kept: KeptSongs, private val random: Random = Random.Default) {
    fun any(): Boolean = kept.songs().isNotEmpty() || kept.spoken().isNotEmpty()

    /** null: not something that's kept here */
    fun rows(id: String): List<CarRow>? {
        if (id == CarIds.KEPT) {
            val groups = kept.groups()
            val spoken = kept.spoken().take(CarMenu.MOST_ROWS).map { t ->
                CarRow(
                    "${CarIds.KEPT_SPOKEN}:${t.key}", t.title, t.groupTitle.takeIf { it != t.title }?.ifBlank { null } ?: t.subtitle.ifBlank { null },
                    t.localArtwork.takeIf { it.isNotBlank() }?.let { "file/$it" }, icon = CarIcon.BOOKS, plays = true, group = "Audiobooks and podcasts", card = true,
                )
            }
            if (groups.isEmpty()) return spoken.ifEmpty { null } ?: listOf(CarMenu.note(id, "Nothing downloaded yet", "What you download in the app plays here with no signal"))
            return listOf(CarRow(CarIds.play(How.SHUFFLE, CarIds.KEPT), "Shuffle downloads", CarMenu.count(kept.songs().size), icon = CarIcon.SHUFFLE, plays = true)) +
                groups.take(CarMenu.MOST_ROWS).map { g ->
                    CarRow("kept:${g.key}", g.title, CarMenu.count(g.tasks.size), g.tasks.firstOrNull { it.localArtwork.isNotBlank() }?.let { "file/${it.localArtwork}" }, group = "Music".takeIf { spoken.isNotEmpty() }, card = true)
                } + spoken
        }
        val what = CarIds.thing(id)?.takeIf { it.kind == CarIds.KEPT } ?: return null
        val songs = songs(what)
        val shuffle = CarRow(CarIds.play(How.SHUFFLE, id), "Shuffle", icon = CarIcon.SHUFFLE, plays = true)
        return listOf(shuffle).filter { songs.size > 1 } +
            songs.map { s -> CarRow(CarIds.song(s.id, id), s.title.orEmpty(), s.artist, s.cover?.let { "file/$it" }, plays = true) }
    }

    fun play(id: String): CarQueue? {
        CarIds.picked(id)?.let { (song, from) ->
            val list = from?.takeIf { it.kind == CarIds.KEPT }?.let { songs(it) } ?: return null
            return CarQueue(list, list.indexOfFirst { it.id == song }.coerceAtLeast(0))
        }
        val (how, what) = CarIds.playing(id) ?: return null
        if (what.kind == CarIds.KEPT_SPOKEN) return kept.spoken().firstOrNull { it.key == what.key }?.let { CarQueue(spoken = listOf(it.carSpoken())) }
        if (what.kind != CarIds.KEPT) return null
        val songs = songs(what).ifEmpty { return null }
        return CarQueue(if (how == How.PLAY) songs else songs.shuffled(random))
    }

    /** the server is out of reach: what was picked when that's here too, any of it when not */
    fun instead(id: String?): CarQueue? {
        id?.let(CarIds::playing)?.second?.let { what ->
            val spoken = if (what.kind == "episode") CarIds.episode(what).second else what.key.takeIf { what.kind == "book" }
            kept.spoken().map { it.carSpoken() }.firstOrNull { it.id == spoken }?.let { return CarQueue(spoken = listOf(it)) }
            // music in place of a book is no help
            if (spoken != null || what.kind == "podcast") return null
        }
        val song = id?.let(CarIds::picked)?.first
        val group = kept.groups().firstOrNull { g ->
            if (song != null) g.tasks.any { it.itemId == "$song" } else id != null && CarIds.playing(id)?.second?.toString() == g.key
        } ?: return play(CarIds.play(How.SHUFFLE, CarIds.KEPT))
        return play(if (song != null) CarIds.song(song, "kept:${group.key}") else "kept:${group.key}")
    }

    /** the same for something said: an album or a playlist, an artist, a song, or any of it */
    fun asked(ask: CarAsk): CarQueue? {
        val said = setOf(CarSearch.plain(ask.query), CarSearch.plain(CarSearch.split(ask).first)) - ""
        kept.spoken().firstOrNull { CarSearch.plain(it.title) in said || CarSearch.plain(it.groupTitle) in said }?.let { return CarQueue(spoken = listOf(it.carSpoken())) }
        kept.groups().firstOrNull { CarSearch.plain(it.title) in said }?.let { return play("kept:${it.key}") }
        val theirs = kept.songs().filter { CarSearch.plain(it.carSong().artist) in said }
        if (theirs.isNotEmpty()) return CarQueue(theirs.shuffled(random).map { it.carSong() })
        return instead(kept.songs().firstOrNull { CarSearch.plain(it.title) in said }?.let { CarIds.song(it.itemId.toInt()) })
    }

    fun search(query: String): List<CarRow> {
        val q = CarSearch.plain(query)
        if (q.isEmpty()) return emptyList()
        return kept.songs().filter { q in CarSearch.plain("${it.title} ${it.artist}") }.take(20).map { t ->
            CarRow(CarIds.song(t.itemId.toInt(), kept.groups().firstOrNull { g -> g.tasks.any { it.key == t.key } }?.let { "kept:${it.key}" }), t.title, t.carSong().artist, plays = true)
        }
    }

    private fun songs(what: CarIds.Thing): List<CarSong> =
        (if (what.key.isEmpty()) kept.songs() else kept.groups().firstOrNull { it.key == what.key }?.tasks.orEmpty()).map { it.carSong() }
}
