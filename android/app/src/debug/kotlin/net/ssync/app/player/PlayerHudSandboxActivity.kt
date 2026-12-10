package net.ssync.app.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.lifecycleScope
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * debug only: the video player's controls and the tv music player against a
 * pretend server, with no stream (nothing plays, nothing is heard, nothing is
 * recorded). for checking the hud layout and the lyrics focus with a remote.
 * `adb shell am start -n net.ssync.app/.player.PlayerHudSandboxActivity --es screen video|lyrics --ez tv true`
 */
class PlayerHudSandboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra("screen") ?: "video"
        val tv = intent.getBooleanExtra("tv", true)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(404).message("sandbox")
                .body("{}".toResponseBody("application/json".toMediaType())).build()
        }.build()
        val api = PlayerApiClient("http://sandbox.invalid", http)
        val coordinator = PlaybackCoordinator(api, lifecycleScope, { null })
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalIsTv provides tv, LocalSoulSyncImageLoader provides remember { coil.ImageLoader(this@PlayerHudSandboxActivity) }) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF101418))) {
                        if (screen == "lyrics") LyricsSandbox(coordinator, api) else VideoSandbox(api, http)
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun VideoSandbox(api: PlayerApiClient, http: OkHttpClient) {
        fun ep(id: Int, n: Int) = ActivePlayable(
            itemType = "episode", itemId = id.toString(), title = "Severance", subtitle = "S1 E$n · Episode $n",
            artworkUrl = null, streamUrl = "http://sandbox.invalid/stream/$id", isVideo = true, durationMs = 3_000_000L,
        )
        VideoPlayerOverlay(
            item = ep(12, 2),
            api = api,
            pinnedHttpClient = http,
            nextVideoTitle = "Severance",
            nextVideo = ep(13, 3),
            onSkipNext = {},
            hasPrevious = true,
            onPrevious = {},
            onClose = { _, _ -> finish() },
        )
    }

    @androidx.compose.runtime.Composable
    private fun LyricsSandbox(coordinator: PlaybackCoordinator, api: PlayerApiClient) {
        val lines = remember {
            (0 until 60).map { i -> SyncedLyricLine(timeMs = i * 4_000L, text = "line ${i + 1} of the song, sung along") }
        }
        TvMusicNowPlaying(
            coordinator = coordinator,
            api = api,
            item = ActivePlayable(
                itemType = "track", itemId = "1", title = "Tears in Rain", subtitle = "Vangelis · Blade Runner",
                artworkUrl = null, streamUrl = "http://sandbox.invalid/stream/1",
            ),
            lyrics = lines,
            positionMs = 40_000L,
            durationMs = 240_000L,
            liked = false,
            onToggleLike = {},
            crossfadeSeconds = 0,
            sleepLabel = "",
            sleepActive = false,
            showVisualizer = false,
            visualizerTheme = DesktopVisualizerTheme.entries.first(),
            onCycleTheme = {},
            playPauseFocus = remember { FocusRequester() },
            moreActions = listOf(TvPlayerAction(Icons.Default.Info, "Info") {}),
        )
    }
}
