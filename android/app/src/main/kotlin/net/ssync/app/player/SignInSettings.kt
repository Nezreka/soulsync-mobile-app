package net.ssync.app.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import net.ssync.app.BuildConfig
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.storage.PairedServerRecord

/** "1.0.17 (73)": the number people see, and the one that counts up */
internal val APP_VERSION = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

/**
 * how the app opens on this device: "Who's watching?", or straight in as the
 * last profile. a PIN is still asked for, unless whoever is signed in to that
 * profile switches that off here too.
 */
@Composable
internal fun SignInSettingsCard(record: PairedServerRecord, api: PlayerApiClient, onSaved: () -> Unit) {
    val context = LocalContext.current
    var auto by remember(record.lookupId) { mutableStateOf(PlayerDevicePrefs.autoSignIn(context, record.lookupId)) }
    var noPin by remember(record.lookupId, record.profileId, auto) {
        mutableStateOf(PlayerDevicePrefs.pinSkippedFor(context, record.lookupId) == record.profileId)
    }
    // null until the server says: whether this profile has a PIN or a password to skip
    var needs by remember(record.profileId) { mutableStateOf<String?>(null) }
    LaunchedEffect(api, record.profileId) {
        val all = (api.fetchSwitchProfiles() as? MusicApiResult.Success)?.data ?: return@LaunchedEffect
        val me = all.firstOrNull { it.id.toString() == record.profileId } ?: return@LaunchedEffect
        needs = me.needs
        // one set or taken off since the last sign-in: the next launch knows
        PlayerDevicePrefs.setOpenProfile(context, record.lookupId, if (me.needs == null) record.profileId else null)
    }
    val code = if (needs == "password") "password" else "PIN"
    SettingsCard(
        icon = Icons.Default.Person,
        title = "Opening the app",
        scopeBadge = "THIS SCREEN",
        subtitle = "Who the app opens as on this device.",
    ) {
        SettingsToggleRow(
            label = "Sign in automatically",
            help = "Opens as the last profile used here instead of asking who's watching. A profile with a PIN still asks for it.",
            checked = auto,
            onCheckedChange = { on ->
                PlayerDevicePrefs.setAutoSignIn(context, record.lookupId, on)
                auto = on
                onSaved()
            },
        )
        if (auto && (needs != null || noPin)) {
            SettingsDivider()
            SettingsToggleRow(
                label = "Don't ask for ${record.profileName}'s $code here",
                help = "Anyone who opens the app on this device gets in as ${record.profileName}.",
                checked = noPin,
                onCheckedChange = { on ->
                    PlayerDevicePrefs.setPinSkippedFor(context, record.lookupId, if (on) record.profileId else null)
                    noPin = on
                    onSaved()
                },
            )
        }
    }
}
