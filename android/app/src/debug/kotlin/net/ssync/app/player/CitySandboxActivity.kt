package net.ssync.app.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import net.ssync.app.player.city.CityPacks
import net.ssync.app.player.city.CitySaver
import okhttp3.OkHttpClient

/**
 * debug only: soul city drawn natively against any server holding the pack
 * (a static file server over soulsync-roku's pack is enough), with no pairing.
 * for measuring frame pacing (adb logcat -s SoulCity prints frames per 10 s).
 * `adb shell am start -n net.ssync.app/.player.CitySandboxActivity --es base http://10.0.2.2:8765 --es marquee "Blade Runner" --es t 575` (t: seconds into the journey)
 */
class CitySandboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val base = intent.getStringExtra("base") ?: "http://10.0.2.2:8765"
        val marquee = intent.getStringExtra("marquee").orEmpty()
        val sound = intent.getBooleanExtra("sound", false)
        val startAt = intent.getStringExtra("t")?.toDoubleOrNull() ?: 0.0
        val client = OkHttpClient.Builder()
            .cache(okhttp3.Cache(java.io.File(cacheDir, "screensaver"), 64L * 1024 * 1024))
            .build()
        setContent {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                val pack by produceState<net.ssync.app.player.city.CityPack?>(null, CityPacks.stale.collectAsState().value) { value = CityPacks.load(base, client) }
                var drawn by remember { mutableStateOf(false) }
                pack?.let {
                    CitySaver(base, client, it, marquee, sound, onDrawn = { drawn = true }, onTouch = { finish() }, startAt = startAt)
                }
            }
        }
    }
}
