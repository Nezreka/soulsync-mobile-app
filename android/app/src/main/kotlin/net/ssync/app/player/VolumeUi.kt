package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.PlayerVolume
import net.ssync.player.PlayerVolumes
import net.ssync.player.VolumeRules

/**
 * how loud the player is, from muted to 150%. on a tv one row: left and right
 * turn it, OK mutes and brings it back. on a phone a slider and the speaker.
 * [first]: the row takes the focus as its window opens
 */
@Composable
internal fun VolumeControl(volume: PlayerVolume, first: Boolean = false) {
    val percent by volume.percent.collectAsState()
    val sent by volume.encoded.collectAsState()
    val tv = LocalIsTv.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (tv) TvVolumeRow(volume, percent, first) else PhoneVolumeRow(volume, percent)
        Text(
            VolumeRules.note(percent, untouched = sent != null && volume.untouched, tv = tv),
            color = SoulSyncColors.TextSecondary,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun TvVolumeRow(volume: PlayerVolume, percent: Int, first: Boolean) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    // once: in a list the row comes back when it's scrolled to, and the focus is elsewhere then
    var took by rememberSaveable { mutableStateOf(!first) }
    if (!took) {
        // a dialog's window takes a moment to get the focus: ask until it holds
        LaunchedEffect(Unit) {
            repeat(12) {
                if (!focused) runCatching { focus.requestFocus() }
                delay(25L)
            }
            took = true
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(10.dp))
            .semantics {
                contentDescription = "Volume"
                stateDescription = VolumeRules.label(percent)
            }
            .onPreviewKeyEvent { ev ->
                val up = when (ev.nativeKeyEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> false
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> true
                    else -> return@onPreviewKeyEvent false
                }
                // the key's end is eaten too, so the focus never moves off sideways.
                // a held key comes twenty times a second: every other one counts
                val held = ev.nativeKeyEvent.repeatCount
                if (ev.type == KeyEventType.KeyDown && held % 2 == 0) volume.step(up, held > 0)
                true
            }
            .dpadFocusable(RoundedCornerShape(10.dp))
            .clickable { volume.toggleMute() }
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(speaker(percent), contentDescription = null, tint = if (percent == 0) SoulSyncColors.TextSecondary else Color.White, modifier = Modifier.size(20.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, tint = Color.White.copy(alpha = if (percent > 0) 0.9f else 0.25f), modifier = Modifier.size(20.dp))
        VolumeBar(percent, Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Color.White.copy(alpha = if (percent < VolumeRules.MAX) 0.9f else 0.25f), modifier = Modifier.size(20.dp))
        VolumeLabel(percent)
    }
}

@Composable
private fun PhoneVolumeRow(volume: PlayerVolume, percent: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconButton(onClick = { volume.toggleMute() }) {
            Icon(speaker(percent), contentDescription = if (percent == 0) "Sound on" else "Mute", tint = Color.White)
        }
        Slider(
            value = percent.toFloat(),
            onValueChange = { volume.set(VolumeRules.snap(it)) },
            valueRange = 0f..VolumeRules.MAX.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = if (percent > VolumeRules.FULL) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.75f),
                inactiveTrackColor = Color.White.copy(alpha = 0.16f),
            ),
            modifier = Modifier.weight(1f).semantics { contentDescription = "Volume" },
        )
        VolumeLabel(percent)
    }
}

@Composable
private fun VolumeLabel(percent: Int) {
    Text(
        VolumeRules.label(percent),
        color = if (percent == VolumeRules.FULL) Color.White else SoulSyncColors.AccentLight,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.End,
        maxLines = 1,
        modifier = Modifier.width(52.dp),
    )
}

/** from 0 to 150 with a notch where the original is */
@Composable
private fun VolumeBar(percent: Int, modifier: Modifier) {
    val accent = SoulSyncColors.AccentLight
    Box(
        modifier.height(14.dp).drawBehind {
            val h = 5.dp.toPx()
            val y = (size.height - h) / 2
            val round = CornerRadius(h / 2)
            val full = size.width * VolumeRules.FULL / VolumeRules.MAX
            val now = size.width * percent / VolumeRules.MAX
            drawRoundRect(Color.White.copy(alpha = 0.16f), Offset(0f, y), Size(size.width, h), round)
            if (now > full) drawRoundRect(accent, Offset(0f, y), Size(now, h), round)
            if (now > 0f) drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(0f, y), Size(now.coerceAtMost(full), h), round)
            drawRect(Color.White.copy(alpha = 0.6f), Offset(full - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
        },
    )
}

private fun speaker(percent: Int): ImageVector = when {
    percent == 0 -> Icons.AutoMirrored.Filled.VolumeOff
    percent < 50 -> Icons.AutoMirrored.Filled.VolumeDown
    else -> Icons.AutoMirrored.Filled.VolumeUp
}

/** the music's volume in a small window of its own (the tv's More) */
@Composable
internal fun MusicVolumeSheet(onDismiss: () -> Unit) {
    val volume = PlayerVolumes.music(LocalContext.current)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }
        Box(Modifier.fillMaxSize().padding(end = 48.dp, bottom = 120.dp), contentAlignment = Alignment.BottomEnd) {
            Column(
                modifier = Modifier
                    .width(400.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(SoulSyncColors.Surface.copy(alpha = 0.96f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                    .padding(18.dp),
            ) {
                Text("Volume", color = SoulSyncColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                VolumeControl(volume, first = true)
            }
        }
    }
}

/** a small player's second line: with the sound off, that's why nothing is heard */
@Composable
internal fun mutedLine(video: Boolean, line: String): String {
    val context = LocalContext.current
    val percent by (if (video) PlayerVolumes.video(context) else PlayerVolumes.music(context)).percent.collectAsState()
    if (percent != 0) return line
    return if (line.isBlank()) "Muted" else "Muted  ·  $line"
}

/** what a volume other than 100 is called over the picture, null at 100 */
@Composable
internal fun videoVolumeChip(): String? {
    val percent by PlayerVolumes.video(LocalContext.current).percent.collectAsState()
    return VolumeRules.chip(percent)
}
