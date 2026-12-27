package net.ssync.app.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import coil.ImageLoader
import kotlinx.coroutines.MainScope
import net.ssync.app.player.folders.FoldersTab
import net.ssync.app.player.genres.GenresTab
import net.ssync.app.player.genres.ShelfRoute
import net.ssync.app.player.playlists.EditPlaylistScreen
import net.ssync.app.player.playlists.NewPlaylistSheet
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.DiscoverPlaylistSummary
import net.ssync.player.MusicPlaylist
import net.ssync.player.PlayerApiClient
import net.ssync.player.SongRefPayload
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.ByteArrayOutputStream

/**
 * debug only: the playlists hub, a playlist's page, a mix's page and the sonic
 * adventure against canned answers (no server, nothing paired), for screenshots.
 * `adb shell am start -n net.ssync.app.staging/net.ssync.app.player.PlaylistsSandboxActivity
 * --es mode hub|playlist|edit|new|add|mix|adventure|genre|label|genres|mood|folders [--es folder m/...] [--ez tv true]`
 */
class PlaylistsSandboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra("mode") ?: "hub"
        val tv = intent.getBooleanExtra("tv", false)
        val http = OkHttpClient.Builder().addInterceptor(CannedPlaylists).build()
        val api = PlayerApiClient("http://sandbox.local", http).also { it.playlists.mayCreate.value = true }
        val loader = ImageLoader.Builder(this).okHttpClient(http).build()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalSoulSyncImageLoader provides loader, LocalIsTv provides tv) {
                    val coordinator = remember { PlaybackCoordinator(api, MainScope(), { null }) }
                    Box(Modifier.fillMaxSize().background(Color(0xFF07070A)).statusBarsPadding()) {
                        when (mode) {
                            "playlist" -> PlaylistDetailScreen(1, api, coordinator, onDeviceRevoked = {})
                            "mix" -> DiscoverPlaylistDetailScreen("daily_mix_1", "Daily Mix 1", api, coordinator, onDeviceRevoked = {})
                            "edit" -> EditPlaylistScreen(remember { CannedPlaylists.whole() }, api) {}
                            "new" -> NewPlaylistSheet(api, onDismiss = {}) { _, _ -> }
                            "add" -> AddToPlaylistSheet(SongRefPayload("Glass Rivers", "Mara Vale", lib2TrackId = 100), api) {}
                            "genre", "label", "mood" -> ShelfRoute(
                                when (mode) {
                                    "genre" -> PlayerDestination.MusicGenre("Rap/Hip Hop")
                                    "label" -> PlayerDestination.MusicLabel("Harbour Light Recordings")
                                    else -> PlayerDestination.MusicMood("vibe:late-night", "Late Night")
                                },
                                api, coordinator, onNavigate = {}, onDeviceRevoked = {},
                            )
                            "genres" -> GenresTab(api, onNavigate = {}, onDeviceRevoked = {})
                            "folders" -> Folders(intent.getStringExtra("folder"), api, coordinator)
                            "adventure" -> SonicAdventureSheet(100, "Glass Rivers", api, coordinator, onDismiss = {})
                            else -> Hub(api, coordinator)
                        }
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun Hub(api: PlayerApiClient, coordinator: PlaybackCoordinator) {
    // the page's own list scrolls
    PlaylistsHub(CannedPlaylists.yours(), CannedPlaylists.mixes(), api, coordinator, onNavigate = {}, onChanged = {})
}

/** the tab, and the pages opened from it */
@androidx.compose.runtime.Composable
private fun Folders(open: String?, api: PlayerApiClient, coordinator: PlaybackCoordinator) {
    val way = remember { androidx.compose.runtime.mutableStateListOf<PlayerDestination>().apply { if (open != null) add(PlayerDestination.MusicFolder(open, open.substringAfterLast('/'))) } }
    androidx.activity.compose.BackHandler(way.isNotEmpty()) { way.removeAt(way.lastIndex) }
    val here = way.lastOrNull()
    androidx.compose.runtime.key(here) {
        if (here == null) FoldersTab(api, coordinator) { way.add(it) } else ShelfRoute(here, api, coordinator, { way.add(it) }, onDeviceRevoked = {})
    }
}

private object CannedPlaylists : Interceptor {
    private val names = listOf(
        "Glass Rivers", "Paper Lanterns", "North of Nowhere", "Slow Neon", "The Long Way Back to the House by the Sea",
        "Copper Sky", "Static Bloom", "Half Moon Diner", "Velvet Machine", "Cold Coffee, Warm Hands", "Afterglow", "Tidewater",
    )
    private val artists = listOf("Mara Vale", "The Quiet Engines", "Juno & the Harbour Lights", "Okada", "Low Tide Radio")

    private fun covers(from: Int) = (0..3).map { "http://sandbox.local/api/library/v2/artwork/album/${from + it}?size=thumb" }

    fun yours(): List<MusicPlaylist> = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(
        """[
          {"id":1,"name":"Liked Songs","liked":true,"track_count":412,"pinned":true,"position":0,"cover_tiles":${tiles(1)}},
          {"id":2,"name":"Sunday Kitchen","track_count":38,"pinned":true,"position":1,"cover_tiles":${tiles(5)}},
          {"id":3,"name":"Songs for the very long drive up the coast","track_count":126,"pinned":false,"cover_tiles":${tiles(9)}},
          {"id":4,"name":"Added this month","smart":true,"kind":"mirrored","track_count":54,"pinned":false,"cover_tiles":${tiles(13)}},
          {"id":5,"name":"Discover Weekly","kind":"mirrored","track_count":30,"pinned":false,"cover_tiles":${tiles(17)}},
          {"id":6,"name":"Road Trip","kind":"mirrored","track_count":80,"pinned":false,"cover_tiles":${tiles(21)},"source_problem":{"kind":"gone","text":"Couldn't update","detail":"This playlist isn't on its source any more."}},
          {"id":7,"name":"Party","shared_by":"Ada","track_count":65,"pinned":false,"cover_tiles":${tiles(25)}}
        ]""",
    )

    fun whole(): net.ssync.player.PlaylistDetail = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        .decodeFromString(body("/api/player/playlists/1").removePrefix("{\"playlist\":").removeSuffix("}"))

    private fun tiles(from: Int) = covers(from).joinToString(",", "[", "]") { "\"$it\"" }

    fun mixes(): List<DiscoverPlaylistSummary> = listOf(
        mix("daily_mix_1", "Daily Mix 1", "Mara Vale, Okada and more", "Made for you", "made", 30),
        mix("daily_mix_2", "Daily Mix 2", "Low Tide Radio and more", "Made for you", "made", 34),
        mix("daily_mix_3", "Daily Mix 3", "The Quiet Engines and more", "Made for you", "made", 38),
        mix("fresh_tape", "Fresh Tape", "New songs from artists you play", "Fresh", "fresh", 42),
        mix("mood_calm", "Calm", "Easy on the ears", "Moods", "moods", 46),
        mix("listenbrainz_weekly", "Weekly Jams", "From ListenBrainz", "ListenBrainz", "listenbrainz", 50),
    )

    private fun mix(key: String, title: String, under: String, label: String, section: String, from: Int) =
        DiscoverPlaylistSummary(key, title, under, 50, null, covers(from), label, section)

    private fun song(i: Int, at: Int) = """{"title":"${names[i % names.size]}","artist":"${artists[i % artists.size]}","album":"Album ${i % 7}",
        "position":$at,"key":"k$i","added_at":"2026-0${1 + i % 9}-11 10:00:00","duration_ms":${180_000 + i * 7_000}""" +
        if (i % 6 == 4) ""","unplayable":"missing"}""" else ""","track_id":${100 + i},"album_id":${1 + i}}"""

    // changed the way the server would, so the page can be tried
    private var now = (0..23).toList()
    private var before = now
    private var name = "Songs for the very long drive up the coast"
    private val songs: String get() = now.withIndex().joinToString(",", "[", "]") { (at, i) -> song(i, at + 1) }

    private fun fits(page: Int) = (0..5).joinToString(",", """{"success":true,"more":${page == 0},"tracks":[""", "]}") {
        val i = it + page * 6
        """{"track_name":"${names[(i * 5 + 3) % names.size]} ${if (page == 0) "" else "II"}","artist_name":"${artists[(i + 2) % artists.size]}","album_name":"Album $i",
           "image_url":"/api/library/v2/artwork/album/${40 + i}?size=thumb","duration_ms":210000,"in_library":${it % 3 != 2},
           ${if (it % 3 != 2) "\"lib2_track_id\":${300 + i}," else ""}
           "reason":"${if (it % 2 == 0) "Sounds like ${names[i % names.size]}" else "Similar to ${artists[i % artists.size]}"}"}"""
    }

    private fun change(how: String, path: String, sent: String): String? {
        val numbers = Regex("\\d+")
        when {
            how == "PUT" && path.endsWith("/order") -> now = numbers.findAll(sent).map { now[it.value.toInt() - 1] }.toList()
            path.endsWith("/tracks/batch") -> {
                before = now
                val keys = Regex("\"k(\\d+)\"").findAll(sent).map { it.groupValues[1].toInt() }.toSet()
                now = now - keys
                return """{"success":true,"undo":"t"}"""
            }
            path.endsWith("/undo") -> now = before
            how == "PATCH" -> name = Regex("\"name\":\"([^\"]*)\"").find(sent)?.groupValues?.get(1) ?: name
            how == "POST" && path.endsWith("/tracks") -> now = now + (now.max() + 1)
            how == "POST" && path == "/api/user-playlists" -> return """{"success":true,"id":1}"""
            how == "GET" -> return null
        }
        return """{"success":true}"""
    }

    private fun body(path: String): String = when {
        path.startsWith("/api/player/playlists/") ->
            """{"playlist":{"id":1,"name":"$name","description":"Windows down, no hurry.","songs":$songs,"may":{"songs":true,"playlist":true}}}"""
        path == "/api/player/playlists" -> """{"may_create":true,"yours":[{"id":2,"name":"Sunday Kitchen","track_count":38},{"id":3,"name":"Late nights","track_count":12}]}"""
        path.endsWith("/flow-order") -> """{"order":${now.indices.map { it + 1 }.sortedBy { (it * 7) % 24 }},"analysed":${now.size - 4},"total":${now.size}}"""
        path.startsWith("/api/player/discover-playlists/") ->
            """{"playlist":{"key":"daily_mix_1","name":"Daily Mix 1","blurb":"Mara Vale, Okada and more","songs":$songs}}"""
        path == "/api/library/v2/albums" -> (0..27).joinToString(",", """{"success":true,"albums":[""", """],"pagination":{"has_next":false,"total_count":28}}""") {
            """{"id":${60 + it},"title":"${names[(it * 5) % names.size]}","year":${2026 - it},"artist_id":${1 + (it * it) % 5},"artist_name":"${artists[(it * it) % 5]}","track_count":12,"tracks_present":${if (it % 7 == 3) 5 else 12}}"""
        }
        path == "/api/player/music-channels" -> channels()
        path.startsWith("/api/library/v2/quick-search") -> (0..11).joinToString(",", """{"artists":[],"albums":[],"songs":[""", "]}") {
            """{"id":${200 + it},"title":"${names[it]}","artist_name":"${artists[it % artists.size]}","album_title":"Album $it","album_id":${1 + it},"duration":200000}"""
        }
        path.startsWith("/api/player/music/adventure") -> (0..11).joinToString(",", """{"kind":"sonic","tracks":[""", "]}") {
            """{"track_id":${100 + it},"title":"${names[it]}","artist":"${artists[it % artists.size]}","album":"Album $it","album_id":${1 + it},"duration_ms":200000}"""
        }
        else -> "{}"
    }

    private val shelves = listOf("Compilations", "Juno & the Harbour Lights", "Low Tide Radio", "Mara Vale", "Okada", "Soundtracks", "The Quiet Engines", "Zadie Fold") +
        (1..70).map { "Artist ${100 + it}" }

    private fun librarySong(i: Int, album: Int) =
        """{"id":${500 + album * 20 + i},"title":"${names[(i * 5 + album) % names.size]}","artist_name":"${artists[album % artists.size]}","album_title":"Album $album","album_id":${1 + album},"duration":${180_000 + i * 7_000}}"""

    /** the library by folder: m, then artists, then albums with a disc or two */
    private fun folder(path: String, find: String): String {
        val parts = path.ifEmpty { "m" }.split('/')
        val at = parts.joinToString("/")
        val inIt = when (parts.size) {
            1 -> shelves.mapIndexed { i, n -> n to 12 + i * 31 % 400 }
            2 -> listOf("2019 - Low Water", "2021 - Salt Maps (Deluxe Edition with the whole session tapes)", "2024 - Harbour", "Singles").mapIndexed { i, n -> n to 9 + i * 4 }
            3 -> if ("Deluxe" in path) listOf("CD1" to 11, "CD2" to 9) else emptyList()
            else -> emptyList()
        }.filter { find.isEmpty() || it.first.contains(find, ignoreCase = true) }
        val songs = when { parts.size == 1 -> 0; parts.size == 2 -> 3; inIt.isNotEmpty() -> 0; else -> 11 }
            .let { n -> (0 until n).map { librarySong(it, parts.last().length) } }.filter { find.isEmpty() || find.lowercase() in it.lowercase() }
        val up = (1 until parts.size).joinToString(",") { """{"name":"${if (it == 1) "Music" else parts[it - 1]}","path":"${parts.take(it).joinToString("/")}"}""" }
        return """{"success":true,"name":"${if (parts.size == 1) "Music" else parts.last()}","path":"$at","up":[$up],
            "folders":[${inIt.joinToString(",") { (n, c) -> """{"name":"$n","path":"$at/$n","songs":$c}""" }}],"folder_count":${inIt.size},"page":1,"pages":1,
            "songs":[${songs.joinToString(",")}],"song_count":${songs.size}}"""
    }

    private fun track(i: Int) = """[${400 + i},"${names[i % names.size]}","${artists[i % artists.size]}",${180 + i % 90},${1 + i % 50}]"""

    private fun channels(): String {
        val genres = listOf(
            "Rap/Hip Hop", "Electronic", "Indie Rock", "Christmas music", "Jazz", "Singer-Songwriter & Folk", "Pop",
            "Metal", "R&B", "Soundtracks and Scores", "Reggae", "Classical",
        )
        val moods = listOf("Late Night" to "Slow songs for after midnight", "Workout" to "Fast and loud", "Chill" to "", "Focus" to "")
        fun one(id: String, name: String, kind: String, about: String, n: Int) =
            """{"id":"$id","name":"$name","kind":"$kind","count":${n * 137 % 4000 + 20},"description":"$about","tracks":[${(0..23).joinToString(",") { track(n * 9 + it) }}]}"""
        val all = moods.mapIndexed { i, (name, about) -> one("vibe:" + name.lowercase().replace(' ', '-'), name, "vibe", about, i + 1) } +
            genres.mapIndexed { i, name -> one("genre:$i", name, "genre", "", i + 6) }
        return """{"channels":${all.joinToString(",", "[", "]")}}"""
    }

    /** a cover drawn from its number, so every album has its own colours */
    private fun cover(n: Int): ByteArray {
        val size = 200
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val a = android.graphics.Color.HSVToColor(floatArrayOf((n * 47f) % 360f, 0.65f, 0.85f))
        val b = android.graphics.Color.HSVToColor(floatArrayOf((n * 47f + 70f) % 360f, 0.8f, 0.35f))
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), a, b, Shader.TileMode.CLAMP) }
        Canvas(bmp).drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        val art = url.encodedPath.startsWith("/api/library/v2/artwork/")
        val sent = okio.Buffer().also { chain.request().body?.writeTo(it) }.readUtf8()
        val answer = if (url.encodedPath.endsWith("/suggestions")) fits(url.queryParameter("page")?.toIntOrNull() ?: 0)
        else if (url.encodedPath.endsWith("/v2/folders")) folder(url.queryParameter("path").orEmpty(), url.queryParameter("search").orEmpty())
        else if (url.encodedPath.endsWith("/folders/songs")) (0..10).joinToString(",", """{"success":true,"songs":[""", """],"next":null}""") { librarySong(it, 3) }
        else change(chain.request().method, url.encodedPath, sent) ?: body(url.encodedPath)
        val bytes = if (art) cover(url.pathSegments.last().toIntOrNull() ?: 0) else answer.toByteArray()
        return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(bytes.toResponseBody((if (art) "image/png" else "application/json").toMediaType())).build()
    }
}
