package net.ssync.app.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.VideoSkip

/** how many videos this run of the app has opened: an intro isn't skipped on its own in the first */
internal object SkipSitting {
    var videosStarted = 0
}

/**
 * "Skip intro", in the corner over the picture while the span plays. in
 * auto it fills up over three seconds and skips itself, then "Watch it"
 * stays a few seconds to go back. on a tv it takes the focus while the
 * controls are hidden, so one press skips; before it leaves it hands the
 * focus back ([onReleaseFocus]).
 */
@Composable
internal fun VideoSkipButton(
    skip: VideoSkip?,
    mode: String,
    hudVisible: Boolean,
    onSkip: (VideoSkip) -> Unit,
    onWatchIt: (VideoSkip) -> Unit,
    onReleaseFocus: () -> Unit,
    modifier: Modifier = Modifier,
    /** the player's Up with the controls hidden reaches these (PopupFocusTarget) */
    skipTarget: PopupFocusTarget? = null,
    undoTarget: PopupFocusTarget? = null,
) {
    val isTv = LocalIsTv.current
    // a span someone chose to watch isn't offered again
    var declined by remember { mutableStateOf(setOf<String>()) }
    var undo by remember { mutableStateOf<VideoSkip?>(null) }
    val key = skip?.let { "${it.kind}:${it.fromSeconds}" }
    val shown = skip?.takeIf { mode != "never" && key !in declined }
    val auto = mode == "auto" && shown != null &&
        !(shown.kind == "intro" && SkipSitting.videosStarted <= 1)
    val fill = remember(key) { Animatable(0f) }
    LaunchedEffect(key, auto) {
        if (auto && shown != null) {
            fill.snapTo(0f)
            fill.animateTo(1f, tween(3_000, easing = LinearEasing))
            onSkip(shown)
            undo = shown
        }
    }
    LaunchedEffect(undo) {
        if (undo != null) {
            delay(5_000L)
            undo = null
        }
    }
    val focus = skipTarget?.focus ?: remember { FocusRequester() }
    val undoFocus = undoTarget?.focus ?: remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val undoInteraction = remember { MutableInteractionSource() }
    val undoFocused by undoInteraction.collectIsFocusedAsState()
    val undoShown = undo != null && shown == null
    SideEffect {
        skipTarget?.shown = shown != null
        undoTarget?.shown = undoShown
    }
    // "watch the intro" is going while it holds the focus: give it back first
    LaunchedEffect(undoShown) {
        if (!undoShown && undoFocused) onReleaseFocus()
    }
    LaunchedEffect(key, hudVisible) {
        if (isTv && shown != null && !hudVisible) {
            delay(60L)
            runCatching { focus.requestFocus() }
        }
    }
    // the button is leaving while it holds the focus: give it back first
    LaunchedEffect(shown == null) {
        if (shown == null && focused) onReleaseFocus()
    }
    Box(modifier) {
        AnimatedVisibility(
            visible = shown != null,
            enter = slideInHorizontally { it / 3 } + fadeIn(),
            exit = slideOutHorizontally { it / 3 } + fadeOut(),
        ) {
            val s = shown ?: return@AnimatedVisibility
            Row(
                modifier = Modifier
                    .focusRequester(focus)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (focused) Color.White else Color.Black.copy(alpha = 0.62f))
                    .border(1.dp, Color.White.copy(alpha = if (focused) 1f else 0.55f), RoundedCornerShape(10.dp))
                    .drawBehind {
                        if (auto) drawRect(Color.White.copy(alpha = 0.22f), size = Size(size.width * fill.value, size.height))
                    }
                    .clickable(interactionSource = interaction, indication = null) {
                        if (focused) onReleaseFocus()
                        onSkip(s)
                        undo = null
                    }
                    .padding(horizontal = if (isTv) 22.dp else 18.dp, vertical = if (isTv) 14.dp else 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    s.label,
                    color = if (focused) Color.Black else Color.White,
                    fontSize = if (isTv) 17.sp else 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Default.SkipNext, contentDescription = null, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(20.dp))
            }
        }
        AnimatedVisibility(visible = undoShown, enter = fadeIn(), exit = fadeOut()) {
            val u = undo ?: return@AnimatedVisibility
            Row(
                modifier = Modifier
                    .focusRequester(undoFocus)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (undoFocused) Color.White else Color.Black.copy(alpha = 0.62f))
                    .border(1.dp, Color.White.copy(alpha = if (undoFocused) 1f else 0.35f), RoundedCornerShape(10.dp))
                    .clickable(interactionSource = undoInteraction, indication = null) {
                        if (undoFocused) onReleaseFocus()
                        declined = declined + "${u.kind}:${u.fromSeconds}"
                        undo = null
                        onWatchIt(u)
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, tint = if (undoFocused) Color.Black else SoulSyncColors.AccentLight, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    when (u.kind) {
                        "intro" -> "Watch the intro"
                        "recap" -> "Watch the recap"
                        else -> "Watch it"
                    },
                    color = if (undoFocused) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * a pop-up over the picture the player's Up reaches while the controls are
 * hidden (skip intro, "watch the intro", up next): its focus and whether it
 * is showing. the player asks them in order, then the resume chip and the stars
 */
@androidx.compose.runtime.Stable
internal class PopupFocusTarget {
    val focus = FocusRequester()
    var shown by mutableStateOf(false)

    fun take(): Boolean = shown && runCatching { focus.requestFocus() }.isSuccess
}
