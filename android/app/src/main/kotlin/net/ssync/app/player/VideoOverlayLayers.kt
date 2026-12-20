package net.ssync.app.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import net.ssync.pairing.ui.LocalIsTv
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.PlayerApiClient

// the video player's layers over the picture, each its own function: the
// player's body was past the shield's compiler limit (dex2oat left the whole
// player interpreted, Dec 16)

/** the spinner while it loads, with how long the drive has been waking */
@Composable
internal fun BoxScope.VideoBufferingStatus(streamUrl: String, usingTranscode: Boolean, isBuffering: Boolean) {
    var bufferSeconds by remember(streamUrl, usingTranscode) { mutableStateOf(0) }
    LaunchedEffect(isBuffering, streamUrl, usingTranscode) {
        bufferSeconds = 0
        while (isBuffering) {
            delay(1_000L)
            bufferSeconds += 1
        }
    }
    val statusHeadline = when {
        bufferSeconds >= 18 -> "Still waking storage drive…"
        bufferSeconds >= 8 -> "Waking storage drive…"
        bufferSeconds >= 3 -> if (usingTranscode) "Preparing transcoded stream…" else "Locating media file on server…"
        else -> if (usingTranscode) "Starting transcode…" else "Loading stream…"
    }
    val statusSubtext = when {
        bufferSeconds >= 8 -> "Sleeping drives can take up to 30 seconds to spin up (${bufferSeconds}s)"
        bufferSeconds >= 3 -> "Hang tight (${bufferSeconds}s)"
        else -> null
    }
    Column(
        modifier = Modifier
            .align(Alignment.Center)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black.copy(alpha = 0.78f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
            .padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CircularProgressIndicator(
            color = SoulSyncColors.AccentLight,
            strokeWidth = 3.dp,
            modifier = Modifier.size(34.dp),
        )
        Text(
            text = statusHeadline,
            color = Color.White,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (statusSubtext != null) {
            Text(
                text = statusSubtext,
                color = SoulSyncColors.TextSoft,
                fontSize = 12.sp,
            )
        }
    }
}

/** it couldn't play: retry, the server's converter (when it isn't on already), close */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun BoxScope.VideoPlaybackErrorCard(
    message: String,
    showTranscode: Boolean,
    onRetry: () -> Unit,
    onTranscode: () -> Unit,
    onClose: () -> Unit,
) {
    // a choice to make: it sits over everything, a tv's focus starts on Retry
    // and can't wander off it, and Back is Close (VideoPlayerOverlay keeps the
    // controls away while it's up)
    val isTv = LocalIsTv.current
    val retryFocus = remember { FocusRequester() }
    if (isTv) {
        LaunchedEffect(message) {
            delay(80L)
            runCatching { retryFocus.requestFocus() }
        }
    }
    BackHandler(onBack = onClose)
    Column(
        modifier = Modifier
            .align(Alignment.Center)
            // the rule first: focusProperties shapes the focus group after it
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .padding(horizontal = 28.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.86f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Playback error",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = message,
            color = SoulSyncColors.TextSoft,
            fontSize = 13.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CinemaPill(icon = Icons.Default.PlayArrow, label = "Retry", onClick = onRetry, focusRequester = retryFocus)
            if (showTranscode) {
                CinemaPill(icon = Icons.Default.Speed, label = "Transcode", onClick = onTranscode)
            }
            CinemaPill(icon = Icons.Default.Close, label = "Close", onClick = onClose)
        }
    }
}

/** the tv's Info sheet and Report dialog, opened from its pills */
@Composable
internal fun TvInfoAndReport(
    api: PlayerApiClient,
    item: ActivePlayable,
    showInfo: Boolean,
    showReport: Boolean,
    positionMs: () -> Long,
    onDismissInfo: () -> Unit,
    onDismissReport: () -> Unit,
) {
    if (showInfo) {
        ItemInfoSheet(
            api = api,
            itemType = item.itemType,
            itemId = item.itemId,
            fallbackTitle = item.title,
            fallbackSubtitle = item.subtitle,
            fallbackArtwork = item.artworkUrl,
            onDismiss = onDismissInfo,
        )
    }
    if (showReport) {
        ReportIssueDialog(
            api = api,
            itemType = item.itemType,
            itemId = item.itemId,
            title = item.title,
            subtitle = item.subtitle,
            positionSec = (positionMs() / 1000L).toInt(),
            onDismiss = onDismissReport,
        )
    }
}

/** skip intro / recap / credits, bottom right over the picture */
@Composable
internal fun VideoSkipLayer(
    markers: List<net.ssync.player.VideoMarker>,
    positionMs: Long,
    durationMs: Long,
    settings: net.ssync.player.PlayerSettings,
    hudVisible: Boolean,
    isTv: Boolean,
    deckPx: Int,
    onSeek: (Long) -> Unit,
    onPoke: () -> Unit,
    onReleaseFocus: () -> Unit,
    skipTarget: PopupFocusTarget,
    undoTarget: PopupFocusTarget,
) {
    val skipNow = net.ssync.player.VideoSkips.at(markers, positionMs / 1000.0, durationMs / 1000.0)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
        VideoSkipButton(
            skip = skipNow,
            mode = skipNow?.let { net.ssync.player.VideoSkips.mode(settings, it.kind) } ?: "ask",
            hudVisible = hudVisible,
            onSkip = { sk ->
                onSeek((sk.toSeconds * 1000).toLong())
                onPoke()
            },
            onWatchIt = { sk -> onSeek((sk.fromSeconds * 1000).toLong()) },
            onReleaseFocus = onReleaseFocus,
            modifier = Modifier
                .navigationBarsPadding()
                .padding(end = if (isTv) 56.dp else 20.dp, bottom = skipBottom(isTv, hudVisible, deckPx)),
            skipTarget = skipTarget,
            undoTarget = undoTarget,
        )
    }
}

/**
 * reactions rising over the picture, and the tray to make one: the phone's
 * capsule, the tv's panel (TvReactionPanel.kt). yours most used first on both
 */
@Composable
internal fun VideoReactionLayer(
    sp: SocialPlayback,
    trayOpen: Boolean,
    isTv: Boolean,
    scope: CoroutineScope,
    positionMs: () -> Long,
    onPicked: () -> Unit,
    onCloseTray: () -> Unit,
) {
    val usage = rememberReactionUsage()
    if (!isTv) ReactionBurstLayer(sp.bursts)
    if (trayOpen) {
        val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
        // composed after the player's own Back, so Back closes the tray first
        BackHandler(onBack = onCloseTray)
        val pick: (SocialEmoji) -> Unit = { e ->
            onPicked()
            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            usage.record(e.id)
            scope.launch { sp.react(e, positionMs()) }
        }
        // the order is fixed while it's open: a pick doesn't reshuffle what's under the remote
        val order = remember(usage.loaded) { usage.order() }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            if (isTv) {
                TvReactionPanel(
                    order = order,
                    positionMs = positionMs,
                    onPick = pick,
                    modifier = Modifier.padding(bottom = 220.dp),
                )
            } else {
                ReactionTray(
                    onPick = pick,
                    order = order,
                    modifier = Modifier.padding(bottom = 176.dp),
                )
            }
        }
    }
    // a tv's own reaction rises over the panel: the sign it went
    if (isTv) ReactionBurstLayer(sp.bursts)
}

/** sending this moment to someone */
@Composable
internal fun VideoShareMoment(api: PlayerApiClient, item: ActivePlayable, atSeconds: Double, onDismiss: () -> Unit) {
    ShareSheet(
        api = api,
        item = net.ssync.player.ShareItem(
            itemType = item.itemType,
            itemId = item.itemId,
            title = item.title,
            subtitle = item.subtitle.ifBlank { null },
            artwork = shareArtwork(api, item.artworkUrl),
            parentId = item.parentId,
        ),
        atSeconds = atSeconds,
        onDismiss = onDismiss,
    )
}
