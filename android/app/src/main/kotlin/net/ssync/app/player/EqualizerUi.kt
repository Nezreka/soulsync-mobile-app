package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import net.ssync.pairing.ui.dpadFocusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.EqCurves
import net.ssync.player.PlayerVolumes
import net.ssync.player.VolumeRules
import kotlin.math.roundToInt

/** "Bass boost", "Custom", or "Off": what the EQ button says */
internal fun eqLabel(p: DeviceDisplayPrefs): String = when {
    !p.eqEnabled -> "EQ"
    p.eqPreset == "custom" -> "EQ · Custom"
    else -> "EQ · " + (EqCurves.preset(p.eqPreset)?.label ?: "Flat")
}

/**
 * the equalizer: on or off, a preset, or a five band curve of your own.
 * a change is heard at once (the playback service follows the prefs); a
 * band moved from a preset turns it into Custom from that preset's curve
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun EqualizerSheet(onDismiss: () -> Unit) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    val gains = EqCurves.gainsFor(prefs.eqPreset, prefs.eqCustom)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SoulSyncColors.PanelSolid,
        contentColor = SoulSyncColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Volume", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            VolumeControl(PlayerVolumes.music(LocalContext.current))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Equalizer", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(
                        "Shapes every song on this device, crossfades included.",
                        fontSize = 12.5.sp, color = SoulSyncColors.TextSecondary,
                    )
                }
                Switch(checked = prefs.eqEnabled, onCheckedChange = { on -> PlayerDevicePrefs.update { it.copy(eqEnabled = on) } })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                (EqCurves.PRESETS.map { it.key to it.label } + ("custom" to "Custom")).forEach { (key, label) ->
                    SmartChip(
                        label = label,
                        selected = prefs.eqEnabled && prefs.eqPreset == key,
                        onClick = { PlayerDevicePrefs.update { it.copy(eqEnabled = true, eqPreset = key) } },
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                EqCurves.BAND_LABELS.forEachIndexed { i, band ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$band Hz", fontSize = 12.sp, color = SoulSyncColors.TextSoft, modifier = Modifier.width(62.dp))
                        Slider(
                            value = gains[i],
                            onValueChange = { v ->
                                val next = gains.toMutableList().also { it[i] = (v * 2).roundToInt() / 2f }
                                PlayerDevicePrefs.update {
                                    it.copy(eqEnabled = true, eqPreset = "custom", eqCustom = EqCurves.formatCustom(next))
                                }
                            },
                            valueRange = -EqCurves.MAX_DB..EqCurves.MAX_DB,
                            enabled = true,
                            // a gain is either side of 0 dB: one neutral track and the
                            // thumb, not a fill from the left that made flat look half up
                            colors = SliderDefaults.colors(
                                thumbColor = if (prefs.eqEnabled) SoulSyncColors.AccentLight else Color.White,
                                activeTrackColor = Color.White.copy(alpha = 0.16f),
                                inactiveTrackColor = Color.White.copy(alpha = 0.16f),
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        val g = gains[i]
                        Text(
                            text = (if (g > 0) "+" else "") + (if (g == g.toInt().toFloat()) g.toInt().toString() else g.toString()) + " dB",
                            fontSize = 12.sp, color = if (prefs.eqEnabled) Color.White else SoulSyncColors.TextSecondary,
                            modifier = Modifier.width(56.dp).padding(start = 8.dp),
                        )
                    }
                }
            }
            if (prefs.eqPreset == "custom") {
                TextButton(onClick = {
                    PlayerDevicePrefs.update { it.copy(eqCustom = EqCurves.formatCustom(List(5) { 0f })) }
                }) { Text("Reset to flat", color = SoulSyncColors.AccentLight) }
            }
        }
    }
}

/** the now playing screen's EQ pill: says the preset when one is on */
@Composable
internal fun EqPill(prefs: DeviceDisplayPrefs, onClick: () -> Unit) {
    val volume = PlayerVolumes.music(LocalContext.current).percent.collectAsState().value
    val on = prefs.eqEnabled || volume != VolumeRules.FULL
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .padding(start = 8.dp)
            .height(34.dp)
            .clip(shape)
            .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.10f))
            .border(1.dp, if (on) SoulSyncColors.Accent.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.16f), shape)
            .dpadFocusable(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        // just "EQ", lit when on: the preset's name is in the sheet, and a
        // long one ("EQ · Electronic") was cut off beside the speed pill.
        // the volume is in the same sheet, so one that isn't 100 shows here
        Text(
            text = if (volume == VolumeRules.FULL) "EQ" else VolumeRules.label(volume),
            color = if (on) SoulSyncColors.AccentLight else Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}
