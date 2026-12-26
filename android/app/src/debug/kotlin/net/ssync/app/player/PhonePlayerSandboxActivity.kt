package net.ssync.app.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        PlayerDevicePrefs.init(this)
        PlayerDevicePrefs.update {
            it.copy(
                skin = intent.getStringExtra("skin") ?: it.skin,
                musicVisual = intent.getStringExtra("visual") ?: MusicVisual.COVER,
                ownSkins = if (intent.getBooleanExtra("forget", false)) "" else it.ownSkins,
            )
        }
        val first = intent.getIntExtra("song", 0).coerceIn(songs.indices)
        val playing = intent.getBooleanExtra("playing", true)
        val at = intent.getIntExtra("at", 96)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            val answer = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("sandbox")
            when {
                path.startsWith("/art/") -> answer.code(200).body(cover(songs[path.substringAfterLast('/').substringBefore('.').toInt()]).toResponseBody("image/png".toMediaType())).build()
                "/analysis/track/" in path -> answer.code(200).body("""{"success":true,"analysis":{"waveform":${levels()}}}""".toResponseBody("application/json".toMediaType())).build()
                "/lyrics/track/" in path -> answer.code(200).body(org.json.JSONObject(mapOf("success" to true, "synced" to words)).toString().toResponseBody("application/json".toMediaType())).build()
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
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalIsTv provides false, LocalSoulSyncImageLoader provides remember { coil.ImageLoader.Builder(this).okHttpClient(http).build() }) {
                    LaunchedEffect(Unit) { coordinator.showAudioSheet = true }
                    Box(Modifier.fillMaxSize()) {
                        AudioNowPlayingSheet(coordinator, api, castConnected = false, onOpenCast = {}, onDismiss = { finish() })
                    }
                }
            }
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

    private fun levels() = (0 until 200).joinToString(",", "[", "]") { i ->
        val part = if (i in 70..92) 0.35 else if (i > 178) 0.5 - (i - 178) * 0.02 else 0.72
        (255 * (part + 0.22 * sin(i * 0.9) * sin(i * 0.31))).toInt().coerceIn(6, 255).toString()
    }

    private fun cover(song: Song): ByteArray {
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
