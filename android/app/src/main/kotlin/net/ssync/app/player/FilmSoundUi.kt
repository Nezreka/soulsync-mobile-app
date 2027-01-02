package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.Even
import net.ssync.player.FilmRules
import net.ssync.player.FilmSound
import net.ssync.player.PlayerVolumes

private val EVENS = Even.entries.map { it to it.label }
private const val CLEAR_VOICES = "Speech up, music and effects down. Helps most with films in surround."

/** even sound in the film player's sound window */
@Composable
internal fun EvenSoundControl() {
    val context = LocalContext.current
    val film = FilmSound.of(context)
    val volume = PlayerVolumes.video(context)
    val even by film.even.collectAsState()
    val sent by volume.encoded.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SegmentedPillRow(EVENS, even, onSelect = film::pickEven)
        Text(FilmRules.note(even, untouched = sent != null && volume.untouched), color = SoulSyncColors.TextSecondary, fontSize = 11.sp)
    }
}

/** and clear voices under it */
@Composable
internal fun ClearVoicesControl() {
    val film = FilmSound.of(LocalContext.current)
    val voices by film.voices.collectAsState()
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.clip(shape).background(Color.White.copy(alpha = 0.04f)).border(1.dp, SoulSyncColors.Line, shape)) {
        SettingsToggleRow("Clear voices", CLEAR_VOICES, voices, onCheckedChange = film::pickVoices)
    }
}

/** both in Settings: kept on this screen, like its volume */
@Composable
internal fun FilmSoundSetting() {
    val film = FilmSound.of(LocalContext.current)
    val even by film.even.collectAsState()
    val voices by film.voices.collectAsState()
    SettingPick("Even sound", "Holds loud scenes down and brings quiet ones up while you watch. Night does it harder. A receiver gets its sound unpacked then, so no Dolby Atmos.", EVENS, even, onPick = film::pickEven)
    SettingsDivider()
    SettingsToggleRow("Clear voices", CLEAR_VOICES, voices, onCheckedChange = film::pickVoices)
}

/** the profile's own, on the web too. an older server doesn't have it: no row */
@Composable
internal fun FilmLevelSetting(desk: SettingsDesk) {
    val on = desk.profile.videoLoudness ?: return
    SettingsDivider()
    SettingsToggleRow(
        "Level video loudness",
        "Very quiet films and very loud videos play at one level, once they've been measured. Dolby and DTS for a receiver stay as they are.",
        on, desk.loaded,
    ) { desk.save(desk.profile.copy(videoLoudness = it)) }
}
