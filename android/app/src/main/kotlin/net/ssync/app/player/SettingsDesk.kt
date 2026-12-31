package net.ssync.app.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.player.MusicApiResult
import net.ssync.storage.PairedServerRecord
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerSettings

/** the settings as every page of them sees them: the profile's, this device's, and the one way to change each */
@Stable
internal class SettingsDesk(
    val record: PairedServerRecord,
    val api: PlayerApiClient,
    val scope: CoroutineScope,
    private val tell: (PlayerSettings) -> Unit,
) {
    var profile by mutableStateOf(PlayerSettings())
        private set
    var loaded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    /** "Saved" shows for a moment after each */
    var savedNow by mutableStateOf(false)
        private set
    private var saves by mutableIntStateOf(0)

    fun saved() {
        saves += 1
    }

    fun save(next: PlayerSettings) {
        profile = next
        tell(next)
        error = null
        scope.launch {
            when (val res = api.saveSettings(next)) {
                is MusicApiResult.Success -> took(res.data)
                else -> error = NOT_SAVED
            }
        }
    }

    fun language(key: String, value: String) {
        error = null
        scope.launch {
            val res = api.saveLanguage(key, value, profile.server)
            if (res is MusicApiResult.Success) took(res.data) else error = NOT_SAVED
        }
    }

    fun device(change: (DeviceDisplayPrefs) -> DeviceDisplayPrefs) {
        PlayerDevicePrefs.update(change)
        saved()
    }

    private fun took(now: PlayerSettings) {
        profile = now
        tell(now)
        saved()
    }

    @Composable
    fun Runs() {
        LaunchedEffect(this) {
            (api.fetchSettings() as? MusicApiResult.Success)?.let { profile = it.data }
            loaded = true
        }
        LaunchedEffect(saves) {
            if (saves == 0) return@LaunchedEffect
            savedNow = true
            delay(1800)
            savedNow = false
        }
    }

    private companion object {
        const val NOT_SAVED = "Couldn't save that change. Try again in a moment."
    }
}

/** this device's own, as they are now */
@Composable
internal fun rememberPrefs(): DeviceDisplayPrefs = PlayerDevicePrefs.state.collectAsState().value

@Composable
internal fun rememberSettingsDesk(record: PairedServerRecord, api: PlayerApiClient, onChange: (PlayerSettings) -> Unit): SettingsDesk {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tell by rememberUpdatedState(onChange)
    val desk = remember(api) {
        PlayerDevicePrefs.init(context)
        SettingsDesk(record, api, scope) { tell(it) }
    }
    desk.Runs()
    return desk
}
