package net.ssync.app.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.AudioSpectrumBus
import net.ssync.player.PlayerApiClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * debug only: a phone's Now Playing with songs, covers and levels made up here.
 * nothing is played or heard, no server is asked.
 * `adb shell am start -n net.ssync.app/.player.PhonePlayerSandboxActivity --es skin turntable --ei song 1 --ez playing true --ei at 96`
 */
class PhonePlayerSandboxActivity : ComponentActivity() {
    private companion object {
        /** made up, in the shape of a headphone's */
        val LINES = """
            Preamp: -6.1 dB
            Filter 1: ON LSC Fc 105 Hz Gain 6.4 dB Q 0.70
            Filter 2: ON PK Fc 210 Hz Gain -2.6 dB Q 0.80
            Filter 3: ON PK Fc 1350 Hz Gain -1.4 dB Q 1.60
            Filter 4: ON PK Fc 3200 Hz Gain -4.2 dB Q 2.50
            Filter 5: OFF PK Fc 5900 Hz Gain 3.1 dB Q 4.00
            Filter 6: ON HSC Fc 9500 Hz Gain 4.5 dB Q 0.70
        """.trimIndent()
        const val CURVE = """{"id":"own1","name":"HD 650","preampDb":-6.1,"filters":[{"on":true,"kind":"lowshelf","freq":105,"gain":6.4,"q":0.7},{"on":true,"kind":"peak","freq":210,"gain":-2.6,"q":0.8},{"on":true,"kind":"peak","freq":1350,"gain":-1.4,"q":1.6},{"on":true,"kind":"peak","freq":3200,"gain":-4.2,"q":2.5},{"on":false,"kind":"peak","freq":5900,"gain":3.1,"q":4},{"on":true,"kind":"highshelf","freq":9500,"gain":4.5,"q":0.7}]}"""
        const val HEADPHONES = """{"headphones":[{"id":"a","name":"Sennheiser HD 650","by":"oratory1990"},{"id":"b","name":"Sennheiser HD 650","by":"crinacle"},{"id":"c","name":"Sennheiser HD 650 (worn earpads)","by":"Rtings"},{"id":"d","name":"Massdrop x Sennheiser HD 6XX","by":"oratory1990"}]}"""
    }

    private class Song(val title: String, val artist: String, val album: String, val top: Int, val bottom: Int, val dot: Int)

    private val songs = listOf(
        Song("Paper Lanterns", "The Quiet Harbour", "Low Tide", 0xFFE4572E.toInt(), 0xFF2E1F4F.toInt(), 0xFFF3C969.toInt()),
        Song("Everything We Said When the Lights Went Out in September", "Marlow & the Long Way Home", "Letters, Vol. 2", 0xFF0F4C5C.toInt(), 0xFF5F0F40.toInt(), 0xFFFB8B24.toInt()),
        Song("Weiß", "Nordlicht", "Weiß", 0xFFF7F7F4.toInt(), 0xFFDADAD4.toInt(), 0xFFEFEFEA.toInt()),
        Song("Ночь", "Город", "Окна", 0xFF101014.toInt(), 0xFF1C1C22.toInt(), 0xFF3A3A44.toInt()),
        Song("Green Room", "Ada Fields", "Green Room", 0xFF1B998B.toInt(), 0xFF2D3047.toInt(), 0xFFE84855.toInt()),
    )

    private val words = listOf(
        "Paper lanterns on the water", "drifting where the river bends", "I wrote your name on every one", "and let them go again",
        "Hold the light a little longer", "hold it till the morning comes", "all the things we never said", "are burning out like little suns",
        "Oh, the quiet", "oh, the harbour lights", "carry me over", "carry me home tonight",
    ).mapIndexed { i, line -> "[%02d:%02d.00]%s".format((72 + i * 6) / 60, (72 + i * 6) % 60, line) }.joinToString("\n")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PlayerDevicePrefs.init(this)
        PlayerDevicePrefs.update {
            it.copy(
                skin = intent.getStringExtra("skin") ?: it.skin,
                musicVisual = intent.getStringExtra("visual") ?: MusicVisual.COVER,
                ownSkins = if (intent.getBooleanExtra("forget", false)) "" else it.ownSkins,
                classic = intent.getBooleanExtra("classic", false),
                desktop = intent.getStringExtra("desk").orEmpty(),
                playerBar = intent.getStringExtra("bar"),
                soundLine = true,
            )
        }
        val first = intent.getIntExtra("song", 0).coerceIn(songs.indices)
        val playing = intent.getBooleanExtra("playing", true)
        val at = intent.getIntExtra("at", 96)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            val answer = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("sandbox")
            when {
                "/art/" in path -> answer.code(200).body(cover(path.substringAfterLast('/').substringBefore('.').toInt()).toResponseBody("image/png".toMediaType())).build()
                "/analysis/track/" in path -> answer.code(200).body("""{"success":true,"analysis":{"waveform":${levels()}}}""".toResponseBody("application/json".toMediaType())).build()
                "/lyrics/track/" in path -> answer.code(200).body(org.json.JSONObject(mapOf("success" to true, "synced" to words)).toString().toResponseBody("application/json".toMediaType())).build()
                path.endsWith("/player/year/playlist") -> answer.code(200).body("""{"success":true,"id":9,"name":"Your 2026","track_count":50,"created":true}""".toResponseBody("application/json".toMediaType())).build()
                path.endsWith("/player/year") -> answer.code(200).body((if (chain.request().url.queryParameter("ready") != null) YearSandbox.ready(true) else YearSandbox.answer(intent.getStringExtra("year") ?: "whole")).toResponseBody("application/json".toMediaType())).build()
                path.endsWith("/social/people") -> answer.code(200).body(RoomSandbox.people().toResponseBody("application/json".toMediaType())).build()
                "/share-links" in path -> answer.code(200).body(RoomSandbox.LINK.toResponseBody("application/json".toMediaType())).build()
                path.endsWith("/player/parties") -> answer.code(200).body("""{"parties":[${RoomSandbox.party("guest")}]}""".toResponseBody("application/json".toMediaType())).build()
                "/player/parties/" in path -> answer.code(200).body("""{"party":${RoomSandbox.party(intent.getStringExtra("room") ?: "host")}}""".toResponseBody("application/json".toMediaType())).build()
                "/player/skins" in path -> SkinSandbox.answer(chain.request()).let { (code, body) -> answer.code(code).body(body.toResponseBody("application/json".toMediaType())).build() }
                path.endsWith("/player/eq-curves") -> answer.code(200).body("""{"success":true,"curves":[$CURVE,${CURVE.replace("own1", "own2").replace("HD 650", "Car, evenings")}]}""".toResponseBody("application/json".toMediaType())).build()
                path.endsWith("/player/headphones") -> answer.code(200).body((if (chain.request().url.queryParameter("id") != null) """{"text":"Preamp: -6.1 dB\nFilter 1: ON LSC Fc 105 Hz Gain 6.4 dB Q 0.70\nFilter 2: ON PK Fc 2400 Hz Gain -3 dB Q 1.8\nFilter 3: ON AP Fc 90 Hz Q 1"}""" else HEADPHONES).toResponseBody("application/json".toMediaType())).build()
                "/v2/artwork/" in path -> answer.code(200).body(cover((path.substringAfterLast('/').toIntOrNull() ?: 0) % 4).toResponseBody("image/png".toMediaType())).build()
                // "away": a server that's gone, for what the lists say then
                LibrarySandbox.answer(path) != null && !intent.getBooleanExtra("away", false) -> answer.code(200).body(LibrarySandbox.answer(path)!!.toResponseBody("application/json".toMediaType())).build()
                else -> answer.code(404).body("{}".toResponseBody("application/json".toMediaType())).build()
            }
        }.build()
        val api = PlayerApiClient("http://sandbox.invalid", http)
        val coordinator = PlaybackCoordinator(api, lifecycleScope, { null })
        val items = songs.indices.map { i ->
            ActivePlayable(
                itemType = intent.getStringExtra("kind") ?: "track", itemId = "${i + 1}", title = songs[i].title, subtitle = "${songs[i].artist} · ${songs[i].album}",
                artworkUrl = "http://sandbox.invalid/art/$i.png", streamUrl = "http://sandbox.invalid/stream/$i", durationMs = 252_000L,
            )
        }
        coordinator.playAudio(items[first], items.drop(first + 1) + items.take(first))
        coordinator.isPlaying = playing
        coordinator.durationMs = 252_000L
        coordinator.positionMs = at * 1000L
        lifecycleScope.launch {
            while (true) {
                delay(500)
                if (coordinator.isPlaying) coordinator.positionMs = (coordinator.positionMs + 500) % 252_000L
            }
        }
        lifecycleScope.launch(Dispatchers.Default) { drums(coordinator) }
        val equalizer = intent.getStringExtra("eq")
        if (equalizer != null) seed(equalizer)
        val tv = intent.getBooleanExtra("tv", false)
        // a tv shows only what was asked for, unless it's the player itself
        val nowPlaying = intent.getBooleanExtra("nowplaying", !tv)
        val year = intent.getStringExtra("year")
        val room = intent.getStringExtra("room")
        val speakers = intent.getStringExtra("speakers")
        val ask = intent.getStringExtra("ask")
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(net.ssync.app.player.speakers.LocalSpeaker provides SpeakerSandbox.on(speakers), LocalIsTv provides tv, LocalSoulSyncImageLoader provides remember { coil.ImageLoader.Builder(this).okHttpClient(http).build() }) {
                    LaunchedEffect(Unit) { coordinator.showAudioSheet = true }
                    if (year != null) {
                        if (intent.hasExtra("page")) net.ssync.app.player.year.YearStoryScreen(api, coordinator, intent.getIntExtra("page", 0)) { finish() }
                        else Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) { net.ssync.app.player.year.YearInvite(net.ssync.player.year.YearReady(true, 2026, year != "late"), api, coordinator) }
                        return@CompositionLocalProvider
                    }
                    val hear = intent.getStringExtra("hear")
                    if (hear != null) {
                        HearSandbox.Show(hear, this@PhonePlayerSandboxActivity, api, coordinator)
                        return@CompositionLocalProvider
                    }
                    // a show you don't have: "get", "ask", or "old" for a server without the switch
                    if (ask != null) {
                        AskShowSheet("The Long Way Round", gets = ask == "get", mayFollow = ask != "old", onDismiss = { finish() }) { _, _ -> finish() }
                        return@CompositionLocalProvider
                    }
                    val languages = intent.getStringExtra("languages")
                    if (languages != null) {
                        LanguageSandbox.Show(languages, api) { finish() }
                        return@CompositionLocalProvider
                    }
                    Box(Modifier.fillMaxSize()) {
                        if (nowPlaying && room != "list") AudioNowPlayingSheet(coordinator, api, castConnected = false, onOpenCast = {}, onDismiss = { finish() })
                        if (speakers != null) SpeakerSandbox.Show(speakers, api, coordinator)
                        if (room != null) RoomSandbox.Show(room, this@PhonePlayerSandboxActivity, coordinator, api)
                        if (equalizer != null) net.ssync.app.player.eq.EqualizerSheet(api, casting = equalizer == "casting", finding = equalizer == "find", onDismiss = { finish() })
                    }
                }
            }
        }
    }

    /** the equalizer as somebody left it: off, a preset's key, or "curve" */
    private fun seed(to: String) {
        getSharedPreferences("soulsync_player_device_prefs", MODE_PRIVATE).edit().remove("equalizer").commit()
        val eq = net.ssync.player.eq.MusicEqualizer.of(this)
        when (to) {
            "off", "find" -> Unit
            "effects" -> eq.set { it.copy(effects = net.ssync.player.fx.Effects(bass = 35, punch = 0, air = 60, width = 80, room = 15)) }
            "curve" -> eq.play(net.ssync.player.eq.EqCurve("own1", "HD 650", -6.1, net.ssync.player.eq.EqFile.read(LINES)!!.bands))
            else -> eq.preset(to.takeIf { it != "casting" } ?: "rock")
        }
    }

    /** a beat with a bass and a hat, more of it on the left: the needles have something to do. it goes nowhere but the meters */
    private suspend fun drums(coordinator: PlaybackCoordinator) {
        val rate = 48_000
        val n = 960
        var t = 0L
        AudioSpectrumBus.flush(rate, 2, androidx.media3.common.C.ENCODING_PCM_16BIT)
        while (true) {
            if (coordinator.isPlaying) {
                val b = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until n) {
                    val s = (t + i).toDouble() / rate
                    val beat = s % 0.5
                    val kick = sin(2 * PI * 62 * s) * exp(-beat * 9) * 0.55
                    val pad = sin(2 * PI * 330 * s) * 0.10 + sin(2 * PI * 1240 * s) * 0.05 * (1 + sin(s))
                    b.putShort(((kick + pad) * 26_000).toInt().toShort())
                    b.putShort(((kick * 0.6 + pad * 1.5) * 26_000).toInt().toShort())
                }
                b.flip()
                AudioSpectrumBus.handleBuffer(b)
                t += n
            }
            delay(20)
        }
    }

    /** another color for another cover */
    private fun turned(color: Int, by: Float): Int = FloatArray(3).let { hsv ->
        android.graphics.Color.colorToHSV(color, hsv)
        android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + by) % 360f, hsv[1].coerceAtLeast(0.35f), hsv[2].coerceIn(0.3f, 0.95f)))
    }

    private fun levels() = (0 until 200).joinToString(",", "[", "]") { i ->
        val part = if (i in 70..92) 0.35 else if (i > 178) 0.5 - (i - 178) * 0.02 else 0.72
        (255 * (part + 0.22 * sin(i * 0.9) * sin(i * 0.31))).toInt().coerceIn(6, 255).toString()
    }

    private fun cover(n: Int): ByteArray {
        val song = songs[n % songs.size].let { s -> if (n < songs.size) s else Song("", "", "", turned(s.dot, n * 47f), turned(s.top, n * 31f), turned(s.bottom, n * 70f)) }
        val bitmap = Bitmap.createBitmap(800, 800, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 0f, 500f, 800f, song.top, song.bottom, Shader.TileMode.CLAMP) }
        canvas.drawRect(0f, 0f, 800f, 800f, paint)
        paint.shader = null
        paint.color = song.dot
        canvas.drawCircle(530f, 300f, 170f, paint)
        paint.color = song.bottom
        for (i in 0 until 6) canvas.drawRect(0f, 520f + i * 44f, 800f, 520f + i * 44f + 14f + i * 3f, paint)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
}
