package net.ssync.app.player

import android.content.Context
import androidx.compose.runtime.Composable
import net.ssync.player.MusicPrefs
import net.ssync.player.PlayerSettings

/** the music switches of a profile. an older server doesn't have them (and would refuse them): no row */
@Composable
internal fun MusicSettingRows(settings: PlayerSettings, enabled: Boolean, onChange: (PlayerSettings) -> Unit) {
    LevelSettingRows(settings, enabled, onChange)
    settings.keepMusicGoing?.let { on ->
        SettingsToggleRow(
            label = "Keep the music going",
            help = "When your queue runs out, go on with songs like the ones you just heard.",
            checked = on,
            enabled = enabled,
            onCheckedChange = { onChange(settings.copy(keepMusicGoing = it)) },
        )
        SettingsDivider()
    }
    settings.playMissingSongs?.let { on ->
        SettingsToggleRow(
            label = "Play songs you don't have",
            help = "Songs of an album, playlist or mix that aren't in your library are found online and played. Some are only a 30 second clip.",
            checked = on,
            enabled = enabled,
            onCheckedChange = { onChange(settings.copy(playMissingSongs = it)) },
        )
        SettingsDivider()
    }
}

/** whether [MusicSettingRows] has anything to show */
internal fun hasMusicSettings(settings: PlayerSettings): Boolean =
    settings.loudnessMode != null || settings.keepMusicGoing != null || settings.playMissingSongs != null

/** the profile's music switches, for the playback service: it runs without the app's pages */
internal fun tellPlaybackService(context: Context, settings: PlayerSettings) =
    MusicPrefs.write(context.applicationContext.getSharedPreferences(MusicPrefs.FILE, Context.MODE_PRIVATE), settings)
