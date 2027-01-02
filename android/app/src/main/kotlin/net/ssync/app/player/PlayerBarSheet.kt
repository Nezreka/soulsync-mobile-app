package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.BarButton
import net.ssync.player.PlayerBar

internal val BarButton.icon: ImageVector
    get() = when (this) {
        BarButton.LYRICS -> Icons.Default.Lyrics
        BarButton.VISUALS -> Icons.Default.GraphicEq
        BarButton.SKINS -> Icons.Default.Album
        BarButton.QUEUE -> Icons.AutoMirrored.Filled.QueueMusic
        BarButton.RADIO -> Icons.Default.Radio
        BarButton.ADVENTURE -> Icons.Default.Explore
        BarButton.DJ -> Icons.Default.Headphones
        BarButton.MIX -> Icons.Default.Tune
        BarButton.EQUALIZER -> Icons.Default.Equalizer
        BarButton.PLAYLIST -> Icons.AutoMirrored.Filled.PlaylistAdd
        BarButton.TOGETHER -> Icons.Default.Groups
        BarButton.SLEEP -> Icons.Default.Bedtime
        BarButton.ALBUM -> Icons.Default.LibraryMusic
        BarButton.ARTIST -> Icons.Default.Person
    }

/** the buttons under the song: up to five, in the order they're tapped */
@Composable
internal fun PlayerBarSheet(onDismiss: () -> Unit) = AdaptiveTvSheet(onDismissRequest = onDismiss) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    val bar = PlayerBar.read(prefs.playerBar)
    var noRoom by remember { mutableStateOf(false) }
    val pick: (BarButton) -> Unit = { button ->
        val next = PlayerBar.tapped(bar, button)
        noRoom = next == null
        if (next != null) PlayerDevicePrefs.update { it.copy(playerBar = PlayerBar.write(next)) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text("Buttons under the song", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(
            if (noRoom) "Five fit. Take one out to make room." else "Up to five, in the order you tap them. More is always there and has the rest.",
            color = if (noRoom) SoulSyncColors.AccentLight else SoulSyncColors.TextSecondary,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        AsItLooks(bar)
    }
    LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 12.dp).padding(top = 10.dp)) {
        items(BarButton.entries, key = { it.id }) { button -> BarRow(button, bar.indexOf(button) + 1) { pick(button) } }
        item(key = "sound") {
            SettingsToggleRow("Sound format beside the time", "FLAC, 24-bit, 96 kHz, and how the songs are mixed.", prefs.soundLine) { on ->
                PlayerDevicePrefs.update { it.copy(soundLine = on) }
            }
        }
        if (bar != PlayerBar.USUAL) item(key = "usual") {
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                QueuePill("Back to the usual five") {
                    noRoom = false
                    PlayerDevicePrefs.update { it.copy(playerBar = null) }
                }
            }
        }
        item(key = "end") { Spacer(Modifier.height(20.dp)) }
    }
}

/** the row as it will stand in the player. a picture only: the list under it is what's tapped */
@Composable
private fun AsItLooks(bar: List<BarButton>) = Row(
    Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(16.dp))
        .background(Color.White.copy(alpha = 0.06f))
        .padding(vertical = 10.dp, horizontal = 6.dp)
        .clearAndSetSemantics { },
    horizontalArrangement = Arrangement.SpaceEvenly,
) {
    for (button in bar) Small(button.icon, button.word)
    Small(Icons.Default.MoreHoriz, "More")
}

@Composable
private fun Small(icon: ImageVector, word: String) = Column(Modifier.widthIn(min = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
    Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
    Text(word, color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
}

@Composable
private fun BarRow(button: BarButton, place: Int, onTap: () -> Unit) = Row(
    Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .toggleable(place > 0, role = Role.Checkbox) { onTap() }
        .semantics { stateDescription = if (place > 0) "Button $place" else "Under More" }
        .padding(horizontal = 8.dp, vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(button.icon, null, tint = if (place > 0) Color.White else SoulSyncColors.TextSecondary, modifier = Modifier.size(22.dp))
    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
        Text(button.word, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(button.what, color = SoulSyncColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val on = place > 0
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(if (on) SoulSyncColors.Accent else Color.Transparent)
            .border(1.5.dp, if (on) SoulSyncColors.Accent else Color.White.copy(alpha = 0.28f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { if (on) Text("$place", color = SoulSyncColors.OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
}

/** how one song goes into the next, without leaving the player for Settings */
@Composable
internal fun BetweenSongsSheet(onDismiss: () -> Unit) = AdaptiveTvSheet(onDismissRequest = onDismiss) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    SettingBlock("Crossfade", "How long two songs overlap.") {
        SettingChoices(PlayerDevicePrefs.CROSSFADE_OPTIONS.map { it to if (it == 0) "Off" else "${it}s" }, prefs.crossfadeSeconds) { s ->
            PlayerDevicePrefs.update { it.copy(crossfadeSeconds = s) }
        }
    }
    AutoMixSetting(prefs.autoMix) { mode -> PlayerDevicePrefs.update { it.copy(autoMix = mode) } }
    Spacer(Modifier.height(20.dp))
}

/** Settings, "Music & home": the way there without a song playing */
@Composable
internal fun PlayerBarSetting() {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    if (open) PlayerBarSheet { open = false }
    val bar = PlayerBar.read(prefs.playerBar)
    SettingDoor("Buttons under the song", if (bar.isEmpty()) "Only More." else bar.joinToString(", ") { it.word } + ", and More.") { open = true }
}
