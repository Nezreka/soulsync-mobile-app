package net.ssync.app.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import coil.ImageLoader
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.DeviceProfileInfo
import net.ssync.player.PlayerApiClient
import okhttp3.OkHttpClient

/**
 * debug only. `adb shell am start -n net.ssync.app/.player.ProfileRailSandboxActivity`:
 * the phone's profile rail on made-up profiles (avatars fall back to initials).
 */
class ProfileRailSandboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val api = PlayerApiClient("http://10.0.2.2:8765", OkHttpClient())
        val loader = ImageLoader.Builder(this).okHttpClient(OkHttpClient()).build()
        val profiles = listOf(
            DeviceProfileInfo(1, "Boulder", avatarColor = "#6366f1", isAdmin = true),
            DeviceProfileInfo(2, "Maya", avatarColor = "#ec4899", active = true),
            DeviceProfileInfo(3, "Sam", needs = "pin"),
            DeviceProfileInfo(4, "Kids"),
            DeviceProfileInfo(5, "Guest", guest = true),
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalSoulSyncImageLoader provides loader, LocalIsTv provides false) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF07080D)), contentAlignment = Alignment.Center) {
                        PhoneProfileRail(profiles, api, error = null, onChoose = {})
                    }
                }
            }
        }
    }
}
