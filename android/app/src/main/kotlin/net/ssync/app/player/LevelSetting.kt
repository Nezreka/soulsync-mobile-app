package net.ssync.app.player

import androidx.compose.runtime.Composable
import net.ssync.player.LevelMode
import net.ssync.player.PlayerSettings
import java.util.Locale
import kotlin.math.abs

/** how loud levelled music plays (LUFS), under the names the web player has */
private val TARGETS = listOf(-14f to "Loud", -16f to "Louder", -18f to "Standard", -20f to "Softer", -23f to "Quiet")

internal fun signedDb(db: Float): String =
    (if (db > 0) "+" else if (db < 0) "\u2212" else "") + String.format(Locale.US, "%.1f dB", abs(db))

/** even loudness: one setting for this profile, on the web too. an older server doesn't have it: no rows */
@Composable
internal fun LevelSettingRows(settings: PlayerSettings, enabled: Boolean, onChange: (PlayerSettings) -> Unit) {
    val mode = LevelMode.read(settings.loudnessMode ?: return)
    val on = mode != LevelMode.OFF
    SettingPick("Volume levelling", mode.help, LevelMode.entries.map { it to it.label }, mode, enabled, pills = true, about = { it.help }) {
        onChange(settings.copy(loudnessMode = it.key))
    }
    SettingsDivider()
    if (!on) return
    val target = settings.loudnessTarget ?: -18f
    SettingPick("Target loudness", "Levelled songs play at ${target.toInt()} LUFS. Standard leaves room for loud moments, Loud matches streaming apps.", TARGETS, target, enabled, pills = true) {
        onChange(settings.copy(loudnessTarget = it))
    }
    SettingsDivider()
    SettingBlock("Pre-amp", "A little more or less on top of levelling.") {
        SettingSteps(settings.loudnessPreamp ?: 0f, -12f..12f, 1f, ::signedDb, "Pre-amp", enabled) { onChange(settings.copy(loudnessPreamp = it)) }
    }
    SettingsDivider()
    SettingsToggleRow(
        label = "Prevent clipping",
        help = "Never turns a song up past the point its loudest moment would distort.",
        checked = settings.loudnessPreventClipping ?: true,
        enabled = enabled,
        onCheckedChange = { onChange(settings.copy(loudnessPreventClipping = it)) },
    )
    SettingsDivider()
}
