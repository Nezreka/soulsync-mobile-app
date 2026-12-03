package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.pairing.ui.LocalIsTv

/**
 * "are you still watching?", the web player's: a run of videos played on by
 * themselves with nobody touching anything (Settings > Playback says how
 * many) stops before the next one and asks. Keep watching plays it, I'm done
 * closes the player. on a tv Keep watching takes the focus; the prompt only
 * goes when one of its buttons is pressed, so the focus never points at
 * nothing. its own file, one call from the overlay.
 */
@Composable
internal fun StillWatchingPrompt(
    visible: Boolean,
    nextTitle: String?,
    onKeepWatching: () -> Unit,
    onDone: () -> Unit,
) {
    if (!visible) return
    val isTv = LocalIsTv.current
    val keep = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60L)
        runCatching { keep.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            // the picture under it doesn't take taps while it asks
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(24.dp),
        ) {
            Text(
                "Are you still watching?",
                color = Color.White,
                fontSize = if (isTv) 28.sp else 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            if (!nextTitle.isNullOrBlank()) {
                Text(
                    "Next: $nextTitle",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = if (isTv) 16.sp else 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                StillWatchingButton("Keep watching", primary = true, onClick = onKeepWatching, modifier = Modifier.focusRequester(keep))
                StillWatchingButton("I'm done", primary = false, onClick = onDone)
            }
        }
    }
}

@Composable
private fun StillWatchingButton(label: String, primary: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val isTv = LocalIsTv.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(999.dp)
    // a tv: white means focused, so the main choice rests in the accent
    val fill = when {
        focused -> Color.White
        primary && isTv -> TvFocusLook.PrimaryRest
        primary -> Color.White.copy(alpha = 0.9f)
        else -> Color.White.copy(alpha = 0.1f)
    }
    val ring = when {
        focused && isTv -> net.ssync.pairing.theme.SoulSyncColors.AccentLight
        focused -> Color.White
        else -> Color.White.copy(alpha = 0.35f)
    }
    Box(
        modifier
            .clip(shape)
            .background(fill)
            .border(if (focused && isTv) TV_FOCUS_RING else if (focused) 2.dp else 1.dp, ring, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = if (isTv) 26.dp else 20.dp, vertical = if (isTv) 12.dp else 10.dp),
    ) {
        Text(
            label,
            color = if (focused || (primary && !isTv)) Color.Black else Color.White,
            fontSize = if (isTv) 17.sp else 15.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * someone's there: any touch on the player counts, seen before the player's
 * own handlers so nothing is taken from them. (keys report from the
 * overlay's key handler.)
 */
internal fun Modifier.playerActivity(onActivity: (() -> Unit)?): Modifier =
    if (onActivity == null) {
        this
    } else {
        pointerInput(onActivity) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    onActivity()
                }
            }
        }
    }
