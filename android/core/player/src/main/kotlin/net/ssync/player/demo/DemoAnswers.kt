package net.ssync.player.demo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

internal sealed interface DemoAnswer {
    data class Said(val data: JsonObject) : DemoAnswer
    /** a file from the net, handed on: the app trusts only its own server */
    data class Picture(val url: String) : DemoAnswer
    data class Media(val url: String) : DemoAnswer
    data object No : DemoAnswer
}

/**
 * what the server inside "Try the demo" answers. pure: DemoServer has the
 * sockets. what it doesn't know is a 404, as from an older SoulSync, and the
 * app copes or says that it takes a server of your own. what somebody changes while looking round (a place in a film, the
 * watchlist) is kept until the app closes.
 */
internal class DemoAnswers(private val lib: DemoLibrary) {
    private val places = LinkedHashMap<String, JsonObject>()
    private val seen = HashSet<String>()
    private val list = LinkedHashMap<String, JsonObject>()
    private var favorites: List<String> = emptyList()
    private var settings = JsonObject(emptyMap())
    /** which notifications somebody wants */
    private var bell = JsonObject(emptyMap())
    /** the rows of Home and of the pages somebody arranged, by their address */
    private val rows = HashMap<String, JsonObject>()

    @Synchronized
    fun answer(method: String, path: String, query: Map<String, String>, body: String = ""): DemoAnswer {
        if (method != "GET" && method != "HEAD") return told(method, path, query, body)
        when (path) {
            "/api/player/video-catalog" -> return catalog()
            "/api/player/settings" -> return yes(
                "settings" to settings,
                "server" to o("name" to s(NAME), "sidebar_order" to a(), "sidebar_hidden" to JsonArray(HIDDEN.map(::s))),
            )
            "/api/devices/me" -> return yes(
                "device" to o("id" to n(1), "name" to s("Demo")), "profile" to me(), "server" to o("name" to s(NAME)),
            )
            "/api/devices/me/profiles", "/api/devices/me/switch-profiles" ->
                return yes("profiles" to a(JsonObject(me() + mapOf("active" to JsonPrimitive(true)))))
            "/api/sides" -> return yes("sides" to o(
                "music" to on(lib.albums.isNotEmpty()), "video" to on(true), "audiobooks" to on(false), "podcasts" to on(false), "games" to on(false),
            ))
            "/api/player/home-layout" -> return arranged(path) ?: yes(
                "scope" to JsonNull,
                "catalog" to o("version" to n(1), "rows" to a()),
                "layout" to o("version" to n(1), "billboard" to JsonPrimitive(true), "rows" to JsonArray(
                    listOf("continue" to "wide", "recent-movies" to "standard", "recent-music" to "standard", "live-guide" to "wide", "collections" to "standard")
                        .map { (id, style) -> o("id" to s(id), "style" to s(style), "on" to JsonPrimitive(true)) },
                )),
            )
            "/api/player/continue" -> return goingOn(query["item_type"])
            "/api/player/watchlist" -> return yes("items" to JsonArray(list.values.reversed()))
            "/api/player/collections" -> return shelves()
            // nothing happened yet, and that's an answer: without one the pages said they couldn't load
            "/api/player/notifications" -> return yes("notifications" to a(), "unread" to n(0), "latest_id" to n(0))
            "/api/player/notifications/prefs" -> return yes("prefs" to bell)
            "/api/player/commercials/config" -> return yes("enabled" to JsonPrimitive(false), "can_edit" to JsonPrimitive(false), "clips" to a())
            "/api/player/issues" -> return yes("issues" to a())
            "/api/player/guide/schedule" -> return guide(query, query["ids"]?.split(','))
            "/api/player/guide/favorites" -> return yes("channels" to JsonArray(favorites.map(::s)))
            "/api/player/guide/favorites/now" -> return guide(query, favorites)
            "/api/player/music-channels" -> return stations()
            "/api/player/music/dj" -> return yes("queue_max" to n(8), "modes" to JsonArray(DJ.map { (id, name, about) ->
                o("id" to s(id), "name" to s(name), "about" to s(about), "holds" to JsonPrimitive(id in STAYS))
            }))
            "/api/player/playlists" -> return yes("yours" to JsonArray(lib.playlists.map(::playlistRow)), "mirrored" to a(), "may_create" to JsonPrimitive(false))
            "/api/live/channels" -> return yes("channels" to a())
            "/api/live/programs" -> return yes("programs" to a())
            "/api/player/progress" -> return yes("progress" to (places["${query["item_type"]}/${query["item_id"]}"] ?: JsonNull))
        }
        val last = path.substringAfterLast('/').toIntOrNull()
        return when {
            path.startsWith("/api/video/detail/movie/") -> lib.film(last)?.let(::page) ?: DemoAnswer.No
            path.startsWith("/api/video/poster/movie/") -> picture(lib.film(last)?.art)
            // no wide picture is a 404: the app knows best what to show then
            path.startsWith("/api/video/backdrop/movie/") -> picture(lib.film(last)?.let { it.wide.ifEmpty { it.art } })
            path.startsWith("/api/player/playable/movie/") -> lib.film(last)?.let { playable("movie", it.id, it.seconds) } ?: DemoAnswer.No
            path.startsWith("/api/player/playable/track/") -> lib.song(last)?.let { playable("track", it.id, it.seconds) } ?: DemoAnswer.No
            path.startsWith("/api/player/stream/movie/") -> lib.film(last)?.let { DemoAnswer.Media(it.stream) } ?: DemoAnswer.No
            path.startsWith("/api/player/stream/track/") -> lib.song(last)?.let { DemoAnswer.Media(it.stream) } ?: DemoAnswer.No
            path.startsWith("/api/player/collections/") ->
                picture(lib.shelves.firstOrNull { "/${it.id}/" in "$path/" }?.let { lib.film(it.members.first())?.art })
            path.startsWith("/api/player/page-layout/") -> arranged(path) ?: DemoAnswer.No
            path.startsWith("/api/player/offline/") -> kept(path.removePrefix("/api/player/offline/"), query)
            path.startsWith("/api/player/playlists/") -> lib.playlists.firstOrNull { it.id == last }?.let(::playlist) ?: DemoAnswer.No
            path.startsWith("/api/library/v2/") -> music(path.removePrefix("/api/library/v2/"), query)
            path.startsWith("/api/player/music/dj/") -> dj(path.substringAfterLast('/'), query)
            else -> DemoAnswer.No
        }
    }

    private fun me() = o("id" to n(1), "name" to s("Demo"), "guest" to JsonPrimitive(false), "is_admin" to JsonPrimitive(false))

    private fun playable(kind: String, id: Int, seconds: Int) =
        yes("mode" to s("direct"), "url" to s("/api/player/stream/$kind/$id"), "duration" to n(seconds))

    private fun picture(url: String?): DemoAnswer = if (url.isNullOrEmpty()) DemoAnswer.No else DemoAnswer.Picture(url)

    // ------------------------------------------------------------ films

    private fun catalog(): DemoAnswer {
        val places = this.places.filterKeys { it.startsWith("movie/") }.filterValues { !it.done() }
            .entries.associate { (k, v) -> k.substringAfter('/') to o("position_seconds" to v["position_seconds"], "duration_seconds" to v["duration_seconds"], "watched" to JsonPrimitive(false)) }
        return yes(
            "fields" to o("movie" to JsonArray(listOf("id", "title", "year", "runtime_seconds", "genres", "added_at", "has_poster", "has_backdrop", "library_id").map(::s)), "show" to a(s("id"), s("title"))),
            "genres" to o(),
            "movies" to JsonArray(lib.films.map { f ->
                a(
                    n(f.id), s(f.title), n(f.year), n(f.seconds), JsonArray(f.genres.map(::s)),
                    s("2026-12-%02dT12:00:00".format((lib.films.size - f.id + 1).coerceIn(1, 28))),
                    JsonPrimitive(f.art.isNotEmpty()), JsonPrimitive(f.wide.isNotEmpty()), n(1),
                )
            }),
            "shows" to a(), "recent_episodes" to a(), "youtube" to a(),
            "kinds" to o("movies" to JsonPrimitive(true), "shows" to JsonPrimitive(false), "youtube" to JsonPrimitive(false)),
            "libraries" to a(o("id" to n(1), "kind" to s("movie"), "name" to s("Movies"), "main" to JsonPrimitive(true), "own_page" to JsonPrimitive(false), "in_guide" to JsonPrimitive(true))),
            "watched" to o("movie" to JsonArray(lib.films.filter { "movie/${it.id}" in seen }.map { n(it.id) }), "episode" to a(), "youtube" to a()),
            "progress" to o("movie" to JsonObject(places), "episode" to o(), "youtube" to o()),
        )
    }

    private fun page(f: DemoFilm) = yes(
        "id" to n(f.id), "title" to s(f.title), "year" to n(f.year), "overview" to s(f.about), "tagline" to s(f.credit),
        "genres" to JsonArray(f.genres.map(::s)), "runtime_minutes" to n(f.minutes),
        "has_poster" to JsonPrimitive(f.art.isNotEmpty()), "has_backdrop" to JsonPrimitive(f.wide.isNotEmpty()),
        "cast" to JsonArray(f.cast.map { o("name" to s(it)) }),
        "crew" to (if (f.by.isEmpty()) a() else a(o("name" to s(f.by), "job" to s("Director")))),
        "watched" to JsonPrimitive("movie/${f.id}" in seen), "files" to a(), "subtitle_langs" to a(),
    )

    private fun shelves() = yes("collections" to JsonArray(lib.shelves.map { shelf ->
        o(
            "id" to n(shelf.id), "name" to s(shelf.name), "summary" to s(shelf.about), "media_type" to s("movie"),
            "members" to JsonArray(shelf.members.map(::n)),
            "member_posters" to JsonArray(shelf.members.map { s("/api/video/poster/movie/$it") }), "home" to JsonPrimitive(false),
        )
    }))

    // ------------------------------------------------------------ the guide

    /** every shelf and kind of film is a channel that plays it round and round, the same at the same minute for everybody */
    private fun guide(query: Map<String, String>, only: List<String>?): DemoAnswer {
        val now = System.currentTimeMillis() / 1000
        val from = query["from"]?.toLongOrNull()?.div(1000) ?: now
        val till = query["to"]?.toLongOrNull()?.div(1000) ?: (from + 3600 * (query["hours"]?.toLongOrNull() ?: 4))
        val all = channels().mapIndexedNotNull { i, c -> c.takeIf { only == null || it.id in only }?.let { it.drawn(i + 2, from, till) } }
        val offset = query["offset"]?.toIntOrNull() ?: 0
        val limit = query["limit"]?.toIntOrNull()?.takeIf { it > 0 } ?: all.size
        return yes("total" to n(all.size), "offset" to n(offset), "base_s" to s(from.toString()), "channels" to JsonArray(all.drop(offset).take(limit)))
    }

    private class Program(val kind: String, val id: Int, val detail: Int, val title: String, val subtitle: String, val art: String, val seconds: Int)

    private class Channel(val id: String, val name: String, val kind: String, val about: String, val plays: List<Program>)

    private fun channels(): List<Channel> {
        fun DemoFilm.airs() = Program("movie", id, id, title, "$year", "/api/video/${if (wide.isEmpty()) "poster" else "backdrop"}/movie/$id", seconds)
        val kinds = lib.films.flatMap { it.genres }.distinct()
        return (
            listOf(Channel("all", "SoulSync Movies", "collection", "Every film in the demo, one after the other.", lib.films.map { it.airs() })) +
                lib.shelves.map { shelf -> Channel("shelf-${shelf.id}", shelf.name, "collection", shelf.about, shelf.members.mapNotNull { lib.film(it)?.airs() }) } +
                kinds.map { g -> Channel("kind-" + g.lowercase().replace(' ', '-'), g, "genre", "$g films, all day.", lib.films.filter { g in it.genres }.map { it.airs() }) }.filter { it.plays.size > 1 } +
                Channel("music", "Demo Radio", "music", "Chopin and early jazz.", lib.albums.flatMap { al ->
                    al.songs.map { Program("track", it.id, al.id, it.title, al.artist, "/api/library/v2/artwork/album/${al.id}", it.seconds) }
                })
            ).filter { c -> c.plays.sumOf { it.seconds } > 0 }
    }

    private fun Channel.drawn(number: Int, from: Long, till: Long): JsonObject {
        val round = plays.sumOf { it.seconds }.toLong()
        val rows = mutableListOf<JsonArray>()
        var at = from - Math.floorMod(from, round)
        while (at < till) {
            for (p in plays) {
                val ends = at + p.seconds
                if (ends > from && at < till && ends > at) {
                    rows += a(JsonPrimitive(at - from), JsonPrimitive(ends - from), s(p.kind), s(p.id.toString()), n(p.detail), s(p.title), s(p.subtitle), s(p.art), n(0))
                }
                at = ends
            }
        }
        val now = System.currentTimeMillis() / 1000 - from
        return o(
            "id" to s(id), "number" to n(number), "name" to s(name), "kind" to s(kind), "blurb" to s(about),
            "music" to JsonPrimitive(kind == "music"), "ordered" to JsonPrimitive(true),
            "art" to JsonArray(plays.map { it.art }.distinct().take(4).map(::s)), "programs" to JsonArray(rows),
            "now" to n(rows.indexOfFirst { (it[0] as JsonPrimitive).content.toLong() <= now && (it[1] as JsonPrimitive).content.toLong() > now }),
        )
    }

    // ------------------------------------------------------------ what somebody does

    private fun JsonObject.done(): Boolean = (this["finished"] as? JsonPrimitive)?.content == "true"

    /** the newest first */
    private fun goingOn(kinds: String?): DemoAnswer = yes("items" to JsonArray(
        places.values.reversed().filter { p ->
            !p.done() && ((p["position_seconds"] as? JsonPrimitive)?.doubleOrNull ?: 0.0) > 15 &&
                (kinds == null || (p["item_type"] as? JsonPrimitive)?.content in kinds.split(','))
        },
    ))

    private fun arranged(path: String): DemoAnswer? =
        rows[path]?.let { yes("scope" to s("all"), "catalog" to o("version" to n(1), "rows" to a()), "layout" to it) }

    private fun told(method: String, path: String, query: Map<String, String>, body: String): DemoAnswer {
        val said = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        fun word(k: String) = (said?.get(k) as? JsonPrimitive)?.contentOrNull ?: query[k]
        val key = "${word("item_type")}/${word("item_id")}"
        when (path) {
            "/api/player/watchlist" ->
                if (method == "DELETE") list.remove(key)
                else if (said != null) list[key] = JsonObject(said + mapOf("item_id" to s(word("item_id").orEmpty())))
            "/api/player/progress" ->
                if (method == "DELETE") {
                    places.remove(key)
                } else if (said != null) {
                    places.remove(key)
                    places[key] = JsonObject(said + mapOf("item_id" to s(word("item_id").orEmpty())))
                }
            "/api/player/watched" -> if (word("watched") == "false") seen.remove(key) else {
                seen += key
                places.remove(key)
            }
            "/api/player/guide/favorites" ->
                (said?.get("channels") as? JsonArray)?.let { f -> favorites = f.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } }
            "/api/player/settings" -> {
                // the app sends what changed, and reads back all of it
                settings = JsonObject(settings + (said?.get("settings") as? JsonObject ?: said ?: JsonObject(emptyMap())))
                return answer("GET", path, query)
            }
            "/api/player/notifications/read" -> Unit
            "/api/player/notifications/prefs" -> {
                val kinds = JsonObject((bell["kinds"] as? JsonObject).orEmpty() + (said?.get("kinds") as? JsonObject).orEmpty())
                bell = JsonObject(bell + said.orEmpty() + mapOf("kinds" to kinds))
                return answer("GET", path, query)
            }
            "/api/user-playlists/liked", "/api/user-playlists/liked/remove" -> Unit
            "/api/devices/me/switch-profile" -> return yes("profile" to me())
            "/api/player/offline/prepare" -> return ready("${word("item_type")}-${word("item_id")}")
            else -> when {
                path == "/api/player/home-layout" || path.startsWith("/api/player/page-layout/") -> {
                    val layout = said?.get("layout") as? JsonObject
                    if (method == "DELETE") rows.remove(path) else if (layout != null) rows[path] = layout
                    return answer("GET", path, query).takeIf { it is DemoAnswer.Said } ?: yes()
                }
                path.startsWith("/api/player/offline/") -> Unit
                // making a channel, asking for a film, rating: nothing would come of it here
                else -> return DemoAnswer.No
            }
        }
        return yes()
    }

    // ------------------------------------------------------------ kept on the phone

    private class File(val kind: String, val id: Int, val title: String, val under: String, val art: String, val seconds: Int, val bytes: Long, val url: String)

    private fun DemoFilm.file() = File("movie", id, title, "$year", "/api/video/poster/movie/$id", seconds, bytes, stream)
    private fun DemoSong.file(al: DemoAlbum) = File("track", id, title, al.artist, "/api/library/v2/artwork/album/${al.id}", seconds, 0, stream)

    private fun files(kind: String?, id: Int?): List<File> = when (kind) {
        "movie" -> listOfNotNull(lib.film(id)?.file())
        "track" -> lib.albums.flatMap { al -> al.songs.filter { it.id == id }.map { it.file(al) } }
        "album" -> lib.albums.filter { it.id == id }.flatMap { al -> al.songs.map { it.file(al) } }
        "playlist" -> lib.playlists.filter { it.id == id }.flatMap { p -> p.songs.map { (al, song) -> song.file(al) } }
        else -> emptyList()
    }

    /** what the phone keeps is the phone's own business: it has no list here, and nothing to fetch by itself */
    private fun kept(what: String, query: Map<String, String>): DemoAnswer = when {
        what == "devices" -> yes("devices" to a())
        what == "settings" -> yes("allow_downloads" to JsonPrimitive(true), "can_convert" to JsonPrimitive(false))
        what.endsWith("/wanted") -> yes("add" to a(), "remove" to a())
        what == "plan" -> plan(query["type"], query["id"]?.removePrefix("user:")?.toIntOrNull()) // a playlist is "user:1"
        what.startsWith("prepare/") -> ready(what.substringAfter('/'))
        what.startsWith("file/") -> named(what.substringAfter('/'))?.let { DemoAnswer.Media(it.url) } ?: DemoAnswer.No
        else -> DemoAnswer.No
    }

    private fun named(name: String): File? = files(name.substringBefore('-'), name.substringAfter('-').toIntOrNull()).singleOrNull()

    private fun plan(kind: String?, id: Int?): DemoAnswer {
        val all = files(kind, id).ifEmpty { return DemoAnswer.No }
        // a song's size is a guess: about 170 kbit a second
        fun size(f: File) = if (f.bytes > 0) f.bytes else f.seconds * 21_000L
        val name = when (kind) {
            "album" -> lib.albums.first { it.id == id }.title
            "playlist" -> lib.playlists.first { it.id == id }.name
            else -> all.first().title
        }
        return yes(
            "kind" to s(if (kind == "movie") "video" else "audio"), "title" to s(name), "subtitle" to s(all.first().under), "artwork" to s(all.first().art),
            "conversion_off" to JsonPrimitive(true),
            "items" to JsonArray(all.map { f ->
                o(
                    "item_type" to s(f.kind), "item_id" to s("${f.id}"), "title" to s(f.title), "subtitle" to s(f.under), "artwork" to s(f.art),
                    "duration_s" to n(f.seconds), "size_bytes" to JsonPrimitive(size(f)),
                )
            }),
            "qualities" to a(o("id" to s("original"), "label" to s("Original"), "sub" to s("The file as it is"), "total_bytes" to JsonPrimitive(all.sumOf(::size)))),
        )
    }

    /** the files are there as they are: nothing to wait for */
    private fun ready(name: String): DemoAnswer {
        val f = named(name) ?: return DemoAnswer.No
        val end = if (f.kind == "movie") "mp4" else "mp3"
        return yes(
            "id" to s(name), "status" to s("ready"), "progress" to n(1), "url" to s("/api/player/offline/file/$name"),
            "size_bytes" to JsonPrimitive(f.bytes), "filename" to s("${f.title}.$end"),
        )
    }

    // ------------------------------------------------------------ music

    private fun music(path: String, query: Map<String, String>): DemoAnswer {
        val word = (query["q"] ?: query["search"]).orEmpty().trim()
        fun fits(vararg texts: String) = word.isEmpty() || texts.any { it.contains(word, ignoreCase = true) }
        fun rows(kind: String): Pair<String, JsonArray> = kind to JsonArray(
            when (kind) {
                "artists" -> lib.artists.filter { fits(it.name) }.map(::artistRow)
                "albums" -> lib.albums.filter { fits(it.title, it.artist) && (query["genre"] ?: it.genre).equals(it.genre, ignoreCase = true) }.map(::albumRow)
                else -> lib.albums.flatMap { al -> al.songs.filter { fits(it.title, al.artist) }.map { songRow(al, it) } }
            },
        )
        val one = "pagination" to o("has_next" to JsonPrimitive(false), "page" to n(1), "total_pages" to n(1))
        val id = path.substringAfterLast('/').toIntOrNull()
        return when {
            path == "recent-albums" -> yes(rows("albums"), one)
            path == "albums" || path == "artists" || path == "songs" -> if ((query["page"]?.toIntOrNull() ?: 1) > 1) yes(path to a(), one) else yes(rows(path), one)
            path == "folders" -> folder(query["path"].orEmpty(), word)
            path == "folders/songs" -> yes(
                "songs" to JsonArray(under(query["path"].orEmpty()).let { if (query["shuffle"] == "1") it.shuffled() else it }.map { (al, song) -> songRow(al, song) }),
                "next" to JsonNull,
            )
            path == "quick-search" -> yes(rows("artists"), rows("albums"), rows("songs"))
            path.startsWith("artwork/album/") -> picture(lib.albums.firstOrNull { it.id == id }?.art)
            path.startsWith("artwork/artist/") -> picture(lib.artists.firstOrNull { it.id == id }?.art)
            path.startsWith("albums/") -> lib.albums.firstOrNull { it.id == id }?.let { al ->
                yes("album" to JsonObject(albumRow(al) + mapOf(
                    "primary_artist" to o("id" to n(al.artistId), "name" to s(al.artist)),
                    "tracks" to JsonArray(al.songs.map {
                        o(
                            "id" to n(it.id), "title" to s(it.title), "track_number" to n(it.n), "disc_number" to n(1), "duration" to n(it.seconds * 1000),
                            "file_count" to n(1), "file" to o("format" to s("mp3")), "artists" to a(o("name" to s(al.artist))),
                        )
                    }),
                )))
            } ?: DemoAnswer.No
            path.startsWith("artists/") -> lib.artists.firstOrNull { it.id == id }?.let { who ->
                yes("artist" to JsonObject(artistRow(who) + mapOf("albums" to JsonArray(who.albums.map(::albumRow)), "eps" to a(), "singles" to a(), "appears_on" to a())))
            } ?: DemoAnswer.No
            else -> DemoAnswer.No
        }
    }

    /** the genres with enough songs for a station of their own, and a mood */
    private fun stations(): DemoAnswer {
        fun station(id: String, name: String, kind: String, of: List<DemoAlbum>) = o(
            "id" to s(id), "name" to s(name), "kind" to s(kind), "count" to n(of.sumOf { it.songs.size }),
            "tracks" to JsonArray(of.flatMap { al -> al.songs.map { a(n(it.id), s(it.title), s(al.artist), n(it.seconds), n(al.id)) } }),
        )
        return yes("channels" to JsonArray(
            lib.albums.groupBy { it.genre }.map { (genre, of) -> station("genre-" + genre.lowercase(), genre, "genre", of) } +
                lib.albums.filter { it.genre == "Classical" }.let { if (it.isEmpty()) emptyList() else listOf(station("vibe-quiet", "Quiet", "vibe", it)) },
        ))
    }

    private fun playlistRow(p: DemoPlaylist) = o(
        "id" to n(p.id), "name" to s(p.name), "track_count" to n(p.songs.size),
        "cover_tiles" to JsonArray(p.songs.map { (al, _) -> al.id }.distinct().map { s("/api/library/v2/artwork/album/$it") }),
    )

    private fun playlist(p: DemoPlaylist) = yes("playlist" to o(
        "id" to n(p.id), "name" to s(p.name), "description" to s(p.about),
        "songs" to JsonArray(p.songs.mapIndexed { i, (al, song) ->
            o(
                "title" to s(song.title), "artist" to s(al.artist), "album" to s(al.title), "track_id" to n(song.id), "album_id" to n(al.id),
                "duration_ms" to n(song.seconds * 1000), "position" to n(i + 1),
            )
        }),
        "may" to o("songs" to JsonPrimitive(false), "playlist" to JsonPrimitive(false)),
    ))

    /** the files as they'd lie on a disk: a folder for each artist, one for each album in it */
    private fun DemoAlbum.at(path: String) = path.isEmpty() || artist == path || "$artist/$title" == path

    private fun under(path: String) = lib.albums.filter { it.at(path) }.flatMap { al -> al.songs.map { al to it } }

    private fun folder(path: String, word: String): DemoAnswer {
        val here = lib.albums.filter { it.at(path) }
        if (here.isEmpty()) return DemoAnswer.No
        val deep = if (path.isEmpty()) 0 else path.count { it == '/' } + 1
        fun named(name: String, path: String) = o("name" to s(name), "path" to s(path), "songs" to n(under(path).size))
        val top = named("Music", "")
        val folders = when (deep) {
            0 -> here.map { it.artist }.distinct().map { it to it }
            1 -> here.map { it.title to "${it.artist}/${it.title}" }
            else -> emptyList()
        }.filter { word.isEmpty() || it.first.contains(word, ignoreCase = true) }
        val songs = if (deep < 2) emptyList() else under(path)
        return yes(
            "name" to s(if (deep == 0) "Music" else path.substringAfterLast('/')), "path" to s(path),
            "up" to when (deep) {
                0 -> a()
                1 -> a(top)
                else -> a(top, named(here.first().artist, here.first().artist))
            },
            "folders" to JsonArray(folders.map { (name, at) -> named(name, at) }), "folder_count" to n(folders.size),
            "songs" to JsonArray(songs.map { (al, song) -> songRow(al, song) }), "song_count" to n(songs.size),
        )
    }

    private fun albumRow(al: DemoAlbum) = o(
        "id" to n(al.id), "title" to s(al.title), "year" to n(al.year), "album_type" to s("album"), "image_url" to s("/api/library/v2/artwork/album/${al.id}"),
        "artist_id" to n(al.artistId), "artist_name" to s(al.artist), "track_count" to n(al.songs.size), "tracks_present" to n(al.songs.size),
    )

    private fun artistRow(who: DemoArtist) = o(
        "id" to n(who.id), "name" to s(who.name), "image_url" to s("/api/library/v2/artwork/artist/${who.id}"), "genres" to a(),
        "album_count" to n(who.albums.size), "track_count" to n(who.albums.sumOf { it.songs.size }),
    )

    /** the DJ as the server has it, by what the catalog says: nobody listened to these songs */
    private fun dj(way: String, query: Map<String, String>): DemoAnswer {
        if (DJ.none { it.first == way }) return DemoAnswer.No
        fun ids(key: String) = query[key].orEmpty().split(',').mapNotNull(String::toIntOrNull)
        val all = lib.albums.flatMap { al -> al.songs.map { al to it } }
        val queue = ids("queue")
        val out = (queue + ids("exclude") + ids("recent") + ids("start")).toHashSet()
        fun pick(way: String, like: Int): Pair<DemoAlbum, DemoSong>? {
            val from = all.firstOrNull { it.second.id == like }?.first ?: return null
            val left = all.filter { it.second.id !in out }
            val fits = when (way) {
                "artist", "double" -> left.filter { it.first.artist == from.artist }
                "era" -> left.filter { kotlin.math.abs(it.first.year - from.year) <= 10 }
                else -> left.filter { it.first.genre == from.genre && it.first.id != from.id }
            }
            return fits.getOrNull(like * 7 % fits.size.coerceAtLeast(1))?.also { out += it.second.id }
        }
        val stays = way in STAYS
        val last = query["last"] == "1"
        val picks = if (stays) {
            val start = query["start"]?.toIntOrNull() ?: queue.firstOrNull() ?: return DemoAnswer.No
            (1..(query["count"]?.toIntOrNull() ?: 5)).mapNotNull { pick(way, start)?.let { song -> Triple(0, way, song) } }
        } else {
            queue.indices.filter { it < queue.lastIndex || (last && way != "bridge") }.mapNotNull { i ->
                val one = if (way == "surprise") listOf("bridge", "twin", "double")[i % 3] else way
                pick(one, queue[i])?.let { Triple(i, one, it) }
            }
        }
        val planned = if (stays) 1 else if (last && way != "bridge") queue.size else (queue.size - 1).coerceAtLeast(0)
        return yes(
            "mode" to s(way), "holds" to JsonPrimitive(stays), "planned" to n(planned),
            "picks" to JsonArray(picks.map { (at, one, song) ->
                o("at" to n(at), "mode" to s(one), "track" to o(
                    "track_id" to n(song.second.id), "title" to s(song.second.title), "artist" to s(song.first.artist),
                    "album" to s(song.first.title), "album_id" to n(song.first.id), "duration_ms" to n(song.second.seconds * 1000),
                ))
            }),
            "reason" to if (picks.isEmpty()) s("no_more") else JsonNull,
            "message" to if (picks.isEmpty()) s("Nothing else in the demo fits right now.") else JsonNull,
        )
    }

    private fun songRow(al: DemoAlbum, song: DemoSong) = o(
        "id" to n(song.id), "title" to s(song.title), "artist_name" to s(al.artist), "album_title" to s(al.title), "album_id" to n(al.id),
        "duration" to n(song.seconds * 1000), "image_url" to s("/api/library/v2/artwork/album/${al.id}"),
    )

    companion object {
        const val NAME = "SoulSync demo"

        /** id, name and about of the DJ's ways, in the server's words (core/player/dj.py) */
        private val DJ = listOf(
            Triple("bridge", "Bridge", "A song between every two that leads from one to the next."),
            Triple("twin", "Sound-alikes", "After every song, the one that sounds most like it."),
            Triple("double", "Two in a row", "Every artist gets a second song."),
            Triple("mood", "Same mood", "Keeps to how this song feels. Your queue waits."),
            Triple("artist", "Same artist", "Stays with who's playing. Your queue waits."),
            Triple("era", "Same years", "Songs from around the year this one came out. Your queue waits."),
            Triple("surprise", "Surprise me", "Something else after every song."),
        )
        /** these stay with one song */
        private val STAYS = setOf("mood", "artist", "era")

        /** the places the demo has nothing for */
        private val HIDDEN = listOf(
            "/player/tv", "/player/youtube", "/player/video-playlists", "/player/calendar", "/player/watching", "/player/ratings",
            "/player/music/playlists", "/player/podcasts", "/player/audiobooks", "/player/games",
        )

        private fun yes(vararg fields: Pair<String, JsonElement>): DemoAnswer =
            DemoAnswer.Said(JsonObject(mapOf("success" to JsonPrimitive(true)) + fields))

        private fun on(yes: Boolean) = o("on" to JsonPrimitive(yes))
        private fun s(text: String) = JsonPrimitive(text)
        private fun n(number: Int) = JsonPrimitive(number)
        private fun a(vararg of: JsonElement) = JsonArray(of.toList())
        private fun o(vararg of: Pair<String, JsonElement?>) = JsonObject(of.associate { (k, v) -> k to (v ?: JsonNull) })
    }
}
