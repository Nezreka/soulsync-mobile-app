package net.ssync.app.player

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.ssync.app.player.together.JukeboxBar
import net.ssync.app.player.together.ListenTogether
import net.ssync.app.player.together.ListenTogetherHost
import net.ssync.app.player.together.ListenTogetherSheets
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ShareLinks
import net.ssync.player.SoulSyncPlaybackService
import net.ssync.player.together.ListeningRooms
import net.ssync.player.together.PartyAdds
import net.ssync.player.together.RoomStart
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject

/**
 * debug only: a jukebox on the real player, with a server made up here that
 * keeps its clock. "mode" host: it plays here and Marlow picks something ("pick"
 * seconds after the start). guest: Ana's, on another device. mine: yours, on
 * another device. "own" plays a song of your own meanwhile, "open" the sheet,
 * "player" Now Playing, "code" shows the code to scan, "tv" is a tv
 */
class JukeboxSandboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra("mode") ?: "guest"
        val tv = intent.getBooleanExtra("tv", false)
        val http = OkHttpClient.Builder().addInterceptor(PretendJukebox(mode, intent.getIntExtra("length", 45), intent.getIntExtra("pick", 0))).build()
        val api = PlayerApiClient("http://sandbox.invalid", http)
        var controller: MediaController? = null
        val coordinator = PlaybackCoordinator(api, lifecycleScope, { controller })
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val pictures = remember { coil.ImageLoader.Builder(this).okHttpClient(http).build() }
                CompositionLocalProvider(LocalIsTv provides tv, LocalSoulSyncImageLoader provides pictures) {
                    LaunchedEffect(Unit) {
                        val sounds = withContext(Dispatchers.IO) { (1..6).map { hum(it) } }
                        val token = SessionToken(this@JukeboxSandboxActivity, ComponentName(this@JukeboxSandboxActivity, SoulSyncPlaybackService::class.java))
                        val asked = MediaController.Builder(this@JukeboxSandboxActivity, token).buildAsync()
                        while (!asked.isDone) delay(100)
                        controller = asked.get()
                        ListeningRooms.use(api, "sandbox-device") { sounds.getOrNull(it - 1)?.toURI()?.toString()?.replace("file:/", "file:///") }
                        if (intent.getBooleanExtra("own", false)) {
                            val mine = PretendJukebox.TITLES[5]
                            coordinator.playAudio(ActivePlayable("track", "6", mine.first, mine.second, "http://sandbox.invalid/art/5.png", "file://${sounds[5].path}"))
                            delay(2_000)
                        }
                        if (mode == "host") ListeningRooms.start(RoomStart(listOf(1, 2), 0, 0.0, "Friday kitchen", PartyAdds.EVERYONE, false, emptyList(), jukebox = true))
                        else ListeningRooms.join("demo")
                        if (intent.getBooleanExtra("code", false)) {
                            (api.createShareLink(ShareLinks.party("demo")) as? MusicApiResult.Success)?.let { ListenTogether.link = "demo" to it.data }
                        }
                        ListenTogether.open = intent.getBooleanExtra("open", false)
                        coordinator.showAudioSheet = intent.getBooleanExtra("player", false)
                        while (true) {
                            coordinator.rehydrateFromController()
                            coordinator.syncAudioProgress()
                            delay(500)
                        }
                    }
                    Page(coordinator, api, tv)
                }
            }
        }
    }

    @Composable
    private fun Page(coordinator: PlaybackCoordinator, api: PlayerApiClient, tv: Boolean) = Box(Modifier.fillMaxSize().background(Color(0xFF0B0D16))) {
        Text("SoulSync", color = Color.White.copy(alpha = 0.4f), fontSize = 20.sp, modifier = Modifier.padding(24.dp).padding(top = 40.dp))
        ListenTogetherHost(coordinator, api, casting = false)
        ListenTogetherSheets(api, casting = false)
        if (!tv) Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) {
            JukeboxBar(api)
            coordinator.activeItem?.let { MiniTransportBarHost(coordinator, it) }
        }
        if (coordinator.showAudioSheet && coordinator.activeItem != null) {
            AudioNowPlayingSheet(coordinator, api, castConnected = false, onOpenCast = {}, onDismiss = { coordinator.showAudioSheet = false })
        }
    }

    /** a note of its own for each song */
    private fun hum(song: Int): File {
        val rate = 8000
        val seconds = 60
        val size = seconds * rate * 2
        val out = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(size)
        for (i in 0 until seconds * rate) out.putShort((2500 * sin(2 * PI * (180.0 + 50 * song) * i / rate)).toInt().toShort())
        return File(cacheDir, "jukebox-$song.wav").apply { if (!exists()) writeBytes(out.array()) }
    }
}

/** the server's rules for a jukebox, as far as a picture needs them (core/player/listening.py) */
private class PretendJukebox(private val mode: String, private val length: Int, private val pickAfter: Int) : Interceptor {
    private class Song(val id: Int, val track: Int, val by: Int, val asked: Boolean)

    private val people = listOf("Ana" to "#aa3355", "Marlow" to "#2f7fd6", "Jo" to "#1b998b", "Mia (guest)" to "#d9480f")
    private val me = if (mode == "guest") 1 else 0
    private val songs = (if (mode == "host") listOf(Song(1, 1, 0, false)) else listOf(Song(1, 1, 0, false), Song(2, 2, 2, true), Song(3, 3, 3, true), Song(4, 4, 0, false), Song(5, 5, 0, false))).toMutableList()
    private var on = 0
    private var began = now() - if (mode == "host") 0.0 else 17.0
    private var still: Double? = null
    private var finished = false
    private var rev = 1
    private var plays = mode == "host"
    private var sound = "host"
    private var pickAt = if (pickAfter > 0) now() + pickAfter else Double.MAX_VALUE

    private fun now() = System.currentTimeMillis() / 1000.0

    @Synchronized
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val path = req.url.encodedPath
        if ("/art/" in path) return answer(req, 200, cover(path.substringAfterLast('/').substringBefore('.').toIntOrNull() ?: 0), "image/png")
        // rows of a search: their covers are asked for by album
        if ("/artwork/" in path) return answer(req, 200, cover((path.substringAfterLast('/').toIntOrNull() ?: 0) % 6), "image/png")
        val body = Buffer().also { req.body?.writeTo(it) }.readUtf8().takeIf { it.isNotBlank() }?.let(::JSONObject) ?: JSONObject()
        if (now() > pickAt) {
            pickAt = Double.MAX_VALUE
            add(3, 1)
        }
        turn()
        val out = when {
            path.endsWith("/social/people") -> """{"success":true,"people":[{"id":3,"name":"Jo","avatar_color":"#1b998b"},{"id":5,"name":"Dev","avatar_color":"#8b5cf6"}]}"""
            "/share-links" in path -> RoomSandbox.LINK
            path.endsWith("/quick-search") -> JSONObject().put("artists", JSONArray()).put("albums", JSONArray()).put(
                "songs", JSONArray(TITLES.mapIndexed { i, (t, a) -> JSONObject().put("id", i + 1).put("title", t).put("artist_name", a).put("album_title", "Low Tide").put("album_id", i) }),
            ).toString()
            "/player/parties" !in path -> return answer(req, 404, "{}".toByteArray(), "application/json")
            else -> {
                if (req.method == "POST") when {
                    path.endsWith("/state") -> steer(body)
                    path.endsWith("/songs") -> body.getJSONArray("tracks").let { t -> repeat(t.length()) { add(t.getInt(it), me) } }
                    "/songs/" in path && body.optString("action") == "remove" -> {
                        songs.removeAll { it.id == path.substringAfterLast('/').toInt() }
                        rev++
                    }
                }
                val party = party(req.url.queryParameter("rev")?.toIntOrNull())
                if (path.endsWith("/parties") && req.method == "GET") """{"parties":[$party]}""" else """{"success":true,"added":"queue","party":$party}"""
            }
        }
        return answer(req, 200, out.toByteArray(), "application/json")
    }

    private fun steer(b: JSONObject) {
        when (b.optString("action")) {
            "pause" -> still = b.optDouble("position", now() - began)
            "resume" -> { began = now() + 1 - (still ?: 0.0); still = null }
            "seek" -> began = now() - b.getDouble("position")
            "next" -> if (on + 1 < songs.size) { on++; began = now(); still = null }
            "previous" -> { if (on > 0) on--; began = now(); still = null }
        }
        if (b.has("sound")) sound = b.getString("sound")
        if (b.has("player") || sound == "all") plays = true
    }

    /** behind what was asked for already, before the ones it began with */
    private fun add(track: Int, by: Int) {
        val at = (songs.indexOfLast { it.asked }.takeIf { it > on } ?: on) + 1
        songs.add(at, Song((songs.maxOfOrNull { it.id } ?: 0) + 1, track, by, true))
        rev++
        if (finished) {
            finished = false
            still = null
            on = at
            began = now()
        }
    }

    private fun turn() {
        while (still == null && now() - began >= length) {
            if (on + 1 >= songs.size) {
                still = length.toDouble()
                finished = true
            } else {
                on++
                began += length
            }
        }
    }

    private fun who(i: Int) = """{"name":"${people[i].first}","avatar_color":"${people[i].second}"${if (i == 3) ""","guest":true,"guest_id":12""" else ""}}"""

    private fun song(s: Song) = """{"id":${s.id},"track_id":${s.track},"title":"${TITLES[s.track - 1].first}","artist":"${TITLES[s.track - 1].second}","artwork":"/art/${s.track - 1}.png",
        "duration_ms":${length * 1000},"added_by":${s.by + 1},"asked":${if (s.asked) 1 else 0},"profile":${who(s.by)},"may_play":true}"""

    private fun party(known: Int?): String {
        val t = now()
        val list = if (known == rev) "" else ""","songs":[${songs.joinToString { song(it) }}],"suggestions":[]"""
        return """{"id":"demo","title":"Friday kitchen","item_type":"track","status":"${if (still == null) "playing" else "paused"}","position":${still ?: 0.0},
            "position_at":${if (still == null) began else t},"server_now":$t,"is_host":${me == 0},"guest_link":"off","is_member":true,"control_mode":"host","host_profile":${who(0)},
            "members":[${people.indices.joinToString { """{"profile_id":${it + 1},"is_host":${it == 0},"you":${it == me},"seen_at":${t - 1},"profile":${who(it)}}""" }}],
            "messages":[{"id":1,"kind":"system","body":"started the jukebox","you":${me == 0},"profile":${who(0)}}],
            "music":{"song_id":${songs[on].id},"adds":"everyone","can_add":"yes","finished":$finished,"rev":$rev,"sound":"$sound","plays":$plays,"song":${song(songs[on])}$list}}"""
    }

    private fun answer(req: Request, code: Int, body: ByteArray, type: String) =
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("sandbox").code(code).body(body.toResponseBody(type.toMediaType())).build()

    private fun cover(i: Int): ByteArray {
        val (back, front) = listOf(0xFFE4572E to 0xFFF3C969, 0xFF0F4C5C to 0xFFFB8B24, 0xFFF7F7F4 to 0xFFDADAD4, 0xFF101014 to 0xFF3A3A44, 0xFF1B998B to 0xFFE84855, 0xFF5B2A86 to 0xFF9AC6C5)[i.coerceIn(0, 5)]
        val picture = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        Canvas(picture).apply {
            drawColor(back.toInt())
            drawCircle(150f, 170f, 80f, Paint().apply { color = front.toInt() })
        }
        return ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    companion object {
        val TITLES = listOf(
            "Paper Lanterns" to "The Quiet Harbour", "Everything We Said When the Lights Went Out in September" to "Marlow & the Long Way Home",
            "Weiß" to "Nordlicht", "Ночь" to "Город", "Green Room" to "Ada Fields", "Low Tide" to "The Quiet Harbour",
        )
    }
}
