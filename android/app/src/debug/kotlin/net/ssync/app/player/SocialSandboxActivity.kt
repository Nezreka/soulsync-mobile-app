package net.ssync.app.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import kotlinx.coroutines.delay
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerNote
import net.ssync.player.ShareItem
import okhttp3.OkHttpClient

/**
 * debug only. `adb shell am start -n net.ssync.app/.player.SocialSandboxActivity
 * --es mode tray|sheet|link|share|home|comments|pick [--ez tv true]` against
 * scrap/emu/stub_server.py on this computer (10.0.2.2:8765 from the emulator;
 * --es base http://<this computer>:<port> from a TV, for pick).
 */
class SocialSandboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra("mode") ?: "tray"
        val tv = intent.getBooleanExtra("tv", false)
        val api = PlayerApiClient("http://10.0.2.2:8765", OkHttpClient())
        val loader = ImageLoader.Builder(this).okHttpClient(OkHttpClient()).build()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalSoulSyncImageLoader provides loader, LocalIsTv provides tv) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF07070A))) {
                        when (mode) {
                            "sheet" -> ShareSheet(api, ShareItem("movie", "7", "Heat", "1995 · Michael Mann", "/art/heat.jpg"), atSeconds = 3725.0, onDismiss = {})
                            // the one-time link's own window
                            "link" -> ShareLinkSheet(api, net.ssync.player.ShareLinks.season(7, 1), "Planet Earth", "Season 1", null, onDismiss = {})
                            "share" -> ShareDetailScreen(api, 1, onPlay = { _, _ -> }, onNavigate = {}, onBack = {})
                            "home" -> Column(Modifier.padding(top = 60.dp)) { SentToYouRow(api, onOpen = {}) }
                            "comments" -> Comments(api)
                            // pairing's "pick a profile" step, pictures and all
                            "pick" -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                net.ssync.pairing.PairingPickPreview(intent.getStringExtra("base") ?: "http://10.0.2.2:8765")
                            }
                            else -> Player(api)
                        }
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun Comments(api: PlayerApiClient) {
    var notes by remember { mutableStateOf<List<PlayerNote>>(emptyList()) }
    LaunchedEffect(Unit) {
        (api.fetchNotes("movie", "7") as? MusicApiResult.Success)?.let { notes = it.data }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 40.dp)) {
        CommentThread(api, "movie", "7", notes, "", {}, {}, {}, {})
    }
}

/** a fake picture with the player's social parts over it */
@androidx.compose.runtime.Composable
private fun Player(api: PlayerApiClient) {
    val social = rememberSocialPlayback(api, "movie", "7", 6_000_000L)
    var pos by remember { mutableStateOf(590_000L) }
    LaunchedEffect(social?.moments) {
        // run the clock through the busy moment so others' reactions float up
        while (true) {
            delay(250)
            pos += 1000
            social?.tick(pos, true)
            if (pos > 640_000L) pos = 590_000L
        }
    }
    LaunchedEffect(Unit) {
        delay(1500)
        social?.bursts?.fire("fire", mine = true)
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1B2735), Color(0xFF090A0F))))) {
        social?.let { ReactionBurstLayer(it.bursts) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                ReactionTray(onPick = { social?.bursts?.fire(it.id, mine = true) }, modifier = Modifier.align(Alignment.CenterHorizontally))
                Spacer(Modifier.height(24.dp))
                MomentHeatStrip(social?.moments, 6_000_000L, onSeek = {})
                Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.25f)))
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}
