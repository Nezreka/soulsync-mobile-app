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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay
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
 * the Sync pill's control, small and over the picture so you can watch the
 * lips while you set it. a card bottom right on a tv (focus starts on the
 * stepper), a light bottom sheet on a phone. no dimming: you need to see it
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioSyncSheet(applied: Int, steps: AudioDelaySteps, onDismiss: () -> Unit) {
    if (LocalIsTv.current) {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            SideEffect { window?.setDimAmount(0f) }
            Box(
                modifier = Modifier.fillMaxSize().padding(end = 48.dp, bottom = 120.dp),
                contentAlignment = Alignment.BottomEnd,
            ) {
                Column(
                    modifier = Modifier
                        .width(340.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(SoulSyncColors.Surface.copy(alpha = 0.96f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                        .padding(18.dp),
                ) {
                    AudioSyncControl(applied, steps)
                }
            }
        }
    } else {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = SoulSyncColors.Surface,
            contentColor = Color.White,
            scrimColor = Color.Black.copy(alpha = 0.15f),
        ) {
            Box(modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
                AudioSyncControl(applied, steps)
            }
        }
    }
}

/**
 * the sound earlier or later in 50 ms steps, the stream reopens once you
 * stop pressing. on a tv it's one row, left and right step it, and it takes
 * the focus when it opens.
 */
@Composable
private fun AudioSyncControl(applied: Int, steps: AudioDelaySteps) {
    val pending by steps.pending.collectAsState()
    val ms = pending ?: applied
    val isTv = LocalIsTv.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Audio sync", color = SoulSyncColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
    // focus lands here when the card opens. the dialog's window takes a
    // moment to get the focus, so ask again until it holds
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        repeat(12) {
            if (focused) return@LaunchedEffect
            runCatching { focus.requestFocus() }
            delay(25L)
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
