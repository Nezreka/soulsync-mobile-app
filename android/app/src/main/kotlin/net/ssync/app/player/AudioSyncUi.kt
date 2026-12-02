package net.ssync.app.player

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.AudioDelay
import net.ssync.player.AudioDelayStore
import net.ssync.player.AudioDelaySteps

private const val AUDIO_SYNC_PREFS = "soulsync_audio_sync"

/** this device's audio sync delays, one per file (like the web keeps them in its own storage) */
fun audioDelayStore(context: Context): AudioDelayStore {
    val sp = context.applicationContext.getSharedPreferences(AUDIO_SYNC_PREFS, Context.MODE_PRIVATE)
    return AudioDelayStore(
        read = { sp.getString(it, null) },
        write = { k, v -> sp.edit().apply { if (v == null) remove(k) else putString(k, v) }.apply() },
    )
}

/**
 * audio sync under the audio tracks: the sound earlier or later in 50 ms
 * steps, the stream reopens once you stop pressing. on a tv it's one row,
 * left and right step it. its own function so the player's big lambda
 * doesn't grow (the shield's verifier chokes on that).
 */
@Composable
fun AudioSyncControl(applied: Int, steps: AudioDelaySteps) {
    val pending by steps.pending.collectAsState()
    val ms = pending ?: applied
    val isTv = LocalIsTv.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("AUDIO SYNC", color = SoulSyncColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = AudioDelay.describe(ms),
                color = if (ms == 0) SoulSyncColors.TextSoft else SoulSyncColors.AccentLight,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (isTv) {
            TvSyncRow(ms, steps, applied)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SyncPill("Sound earlier", Modifier.weight(1f)) { steps.step(applied, -AudioDelay.STEP_MS) }
                SyncPill("Sound later", Modifier.weight(1f)) { steps.step(applied, AudioDelay.STEP_MS) }
            }
        }
        // always there, dimmed when in sync: removing it while it has focus
        // would drop the tv's focus somewhere else
        SyncPill(
            "Back in sync",
            Modifier.fillMaxWidth().alpha(if (ms == 0) 0.4f else 1f),
        ) { if (ms != 0) steps.set(0) }
        Text(
            text = if (ms == 0) {
                "Voices after the lips move: sound earlier. Before: sound later."
            } else {
                "Kept for this file. It plays through the server while it's set."
            },
            color = SoulSyncColors.TextSecondary,
            fontSize = 11.sp,
        )
    }
}

/** one focusable row: left is earlier, right is later, focus stays put */
@Composable
private fun TvSyncRow(ms: Int, steps: AudioDelaySteps, applied: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(10.dp))
            .onPreviewKeyEvent { ev ->
                val by = when (ev.nativeKeyEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> -AudioDelay.STEP_MS
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> AudioDelay.STEP_MS
                    else -> return@onPreviewKeyEvent false
                }
                // eat the key up too, so focus never moves sideways off the row
                if (ev.type == KeyEventType.KeyDown) steps.step(applied, by)
                true
            }
            .dpadFocusable(RoundedCornerShape(10.dp))
            .clickable { }
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Sound earlier", tint = Color.White)
        Text(
            text = if (ms == 0) "In sync" else "${if (ms > 0) "+" else ""}$ms ms",
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Sound later", tint = Color.White)
    }
}

@Composable
private fun SyncPill(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, SoulSyncColors.Line, CircleShape)
            .dpadFocusable(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** the file's audio tracks from the server, for a converted stream (it carries just the one picked) */
@Composable
fun ServerAudioRows(tracks: List<net.ssync.player.ServerAudioTrack>, picked: Int, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tracks.forEach { t ->
            val selected = t.index == picked
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) SoulSyncColors.Accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.04f))
                    .border(1.dp, if (selected) SoulSyncColors.Accent.copy(alpha = 0.55f) else SoulSyncColors.Line, RoundedCornerShape(10.dp))
                    .dpadFocusable(RoundedCornerShape(10.dp))
                    .clickable { onPick(t.index) }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = t.label,
                    color = if (selected) Color.White else SoulSyncColors.TextSoft,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                if (t.detail.isNotEmpty()) {
                    Text(t.detail, color = SoulSyncColors.TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}
