package net.ssync.app.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ResumeRules
import net.ssync.player.StartIntent

/** goes up after each saved position, so title pages fetch their resume point again */
object ProgressTicks {
    var tick by mutableIntStateOf(0)
}

/**
 * a title page stays open under the player, so it asks the server again once what
 * was played over it is closed and saved: the watched checks, the bars and what's
 * up next. it kept showing the episode you just finished as not watched. a mark
 * made by hand counts too. the saves every few seconds while something plays don't
 */
@Composable
internal fun AfterPlayback(coordinator: PlaybackCoordinator, page: Any, refresh: suspend () -> Unit) {
    val covered = coordinator.showVideoOverlay
    val playing = coordinator.activeItem?.takeIf { it.itemType != "track" }?.itemId
    val now = PlayedState(playing, if (playing == null) ProgressTicks.tick else 0)
    val seen = remember(page) { PlayedSeen(now) }
    val latest by rememberUpdatedState(refresh)
    LaunchedEffect(page, covered, now) {
        if (!seen.returned(covered, now)) return@LaunchedEffect
        // the player closes first and its save lands right behind it: one ask, not two
        delay(AFTER_PLAYBACK_MS)
        latest()
    }
}

internal const val AFTER_PLAYBACK_MS = 400L

/** what's playing over a page, and the last save when nothing is */
internal data class PlayedState(val playing: String?, val saves: Int)

/** what a page last asked the server for. it asks itself when it opens, that's [seen] */
internal class PlayedSeen(private var seen: PlayedState?) {
    /** true when the page is in sight again and something was played or saved since */
    fun returned(covered: Boolean, now: PlayedState): Boolean {
        if (covered) {
            seen = null
            return false
        }
        if (now == seen) return false
        seen = now
        return true
    }
}

/**
 * the saved point a title page offers to resume from, 0 when there isn't one.
 * [fallbackMs] is a position the page already has (plex's offset on next up)
 */
@Composable
internal fun rememberResumePoint(
    api: PlayerApiClient,
    itemType: String,
    itemId: String?,
    fallbackMs: Long = 0L,
    /** the show / season it sits in, as (type, id): marking the whole of it forgets [fallbackMs] too */
    groups: List<Pair<String, String>> = emptyList(),
): Long {
    val tick = ProgressTicks.tick
    // marked watched or unwatched here: the page's old offset (plex's next up) doesn't come back
    val fallback = if (net.ssync.player.WatchedMarks.startsOver(itemType, itemId, groups)) 0L else fallbackMs
    var point by remember(itemType, itemId) { mutableLongStateOf(ResumeRules.resumePointMs(fallback)) }
    LaunchedEffect(api, itemType, itemId, tick, fallback) {
        if (itemId.isNullOrBlank()) {
            point = 0L
            return@LaunchedEffect
        }
        point = when (val r = api.fetchProgress(itemType, itemId)) {
            is MusicApiResult.Success -> r.data?.let { ResumeRules.resumePointMs(it.first, it.second) }
                ?: ResumeRules.resumePointMs(fallback)
            // offline: a download keeps its own place
            else -> OfflineDownloads.task(itemType, itemId)?.takeIf { !it.watched }
                ?.let { ResumeRules.resumePointMs((it.positionS * 1000).toLong()) } ?: 0L
        }
    }
    return point
}

/** the Resume button: the saved point, never asks. no point is a plain Play */
internal fun ActivePlayable.resumeAt(ms: Long): ActivePlayable =
    if (ms > 0L) copy(startIntent = StartIntent.RESUME, resumePositionMs = ms) else this

/** Start over: from 0, never asks, and holds the old spot for a bit (ResumeRules.holdUntilMs) */
internal fun ActivePlayable.startOverFrom(ms: Long): ActivePlayable =
    copy(startIntent = StartIntent.START_OVER, resumePositionMs = ms)

// ── the ask sheet (Settings > Ask to resume or start over) ──────────────────

/**
 * "Resume 42:10" or "Start over" for something partway through. Resume is
 * first, so a tv focuses it. Back cancels: nothing plays, same as the web
 */
@Composable
internal fun ResumeAskHost(coordinator: PlaybackCoordinator) {
    val ask = coordinator.pendingAsk ?: return
    AdaptiveTvSheet(
        onDismissRequest = { coordinator.cancelResumeAsk() },
        containerColor = SoulSyncColors.Panel2,
        panelWidth = 400.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                ask.item.title,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("You're partway through", color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp)
            Spacer(Modifier.height(10.dp))
            ContextMenuRow(
                icon = Icons.Default.PlayArrow,
                label = ResumeRules.resumeLabel(ask.atMs),
                tint = SoulSyncColors.AccentLight,
                onClick = { coordinator.answerResumeAsk(resume = true) },
            )
            ContextMenuRow(
                icon = Icons.Default.Replay,
                label = "Start over",
                onClick = { coordinator.answerResumeAsk(resume = false) },
            )
        }
    }
}

// ── the "Resumed at 42:10 · Start over" chip over the picture ───────────────

/** what the player's key handler needs to know about the chip */
@Stable
internal class ResumeChipState {
    val focus = FocusRequester()
    var focused by mutableStateOf(false)
    var shown by mutableStateOf(false)

    /**
     * the player's own key handler asks first. null: not the chip's key.
     * on a tv Up with the controls hidden goes to the chip (one press), and
     * OK on the chip is the chip's, not "show the controls"
     */
    fun onRootKey(code: Int, hudShown: Boolean): Boolean? {
        if (!shown) return null
        if (focused) {
            return if (code == android.view.KeyEvent.KEYCODE_DPAD_CENTER || code == android.view.KeyEvent.KEYCODE_ENTER) false else null
        }
        if (code == android.view.KeyEvent.KEYCODE_DPAD_UP && !hudShown) {
            return runCatching { focus.requestFocus() }.isSuccess
        }
        return null
    }
}

/**
 * shows for 8 seconds after a video picks up where it was left on its own
 * (never for an explicit Resume, a party or the guide, never under 30 s).
 * never takes the focus itself. focused when its time is up, it stays until
 * the focus leaves; pressed, it gives the focus back before it goes
 */
@Composable
internal fun BoxScope.ResumedChip(
    fromMs: Long,
    started: Boolean,
    hudVisible: Boolean,
    state: ResumeChipState,
    onStartOver: () -> Unit,
    onReleaseFocus: () -> Unit,
) {
    val isTv = LocalIsTv.current
    // bottom left, across from skip intro, above the controls when they're up
    val modifier = Modifier
        .align(Alignment.BottomStart)
        .navigationBarsPadding()
        .padding(
            start = if (isTv) 56.dp else 20.dp,
            bottom = if (hudVisible) (if (isTv) 230.dp else 190.dp) else (if (isTv) 72.dp else 40.dp),
        )
    var expired by remember { mutableStateOf(false) }
    var used by remember { mutableStateOf(false) }
    LaunchedEffect(started) {
        if (started) {
            delay(ResumeRules.CHIP_SHOW_MS)
            expired = true
        }
    }
    val visible = ResumeRules.showsChip(fromMs) && started && !used && (!expired || state.focused)
    SideEffect { state.shown = visible }
    if (state.focused) {
        // Back on the chip: back to the picture, not out of the player
        BackHandler { onReleaseFocus() }
    }
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        val focused = state.focused
        Row(
            modifier = Modifier
                .focusRequester(state.focus)
                .onFocusChanged { state.focused = it.isFocused }
                .clip(RoundedCornerShape(999.dp))
                .background(if (focused) Color.White else Color.Black.copy(alpha = 0.62f))
                .border(1.dp, Color.White.copy(alpha = if (focused) 1f else 0.22f), RoundedCornerShape(999.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    if (state.focused) onReleaseFocus()
                    used = true
                    onStartOver()
                }
                .padding(horizontal = if (isTv) 18.dp else 14.dp, vertical = if (isTv) 11.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                ResumeRules.chipLabel(fromMs),
                color = if (focused) Color.Black.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.72f),
                fontSize = if (isTv) 15.sp else 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Text("·", color = if (focused) Color.Black.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.4f), fontSize = 13.sp)
            Icon(
                Icons.Default.Replay,
                contentDescription = null,
                tint = if (focused) Color.Black else SoulSyncColors.AccentLight,
                modifier = Modifier.size(if (isTv) 18.dp else 16.dp),
            )
            Text(
                "Start over",
                color = if (focused) Color.Black else Color.White,
                fontSize = if (isTv) 15.sp else 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

// ── Start over in the player's controls ─────────────────────────────────────

/** the tv's transport row: a round button beside back 10 / forward 10 */
@Composable
internal fun StartOverHudButton(onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .dpadFocusable(CircleShape, scaleOnFocus = true)
            .hudRoundFill(),
    ) {
        Icon(Icons.Default.Replay, contentDescription = "Start over", tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/** the phone's action bar: a pill like the others there */
@Composable
internal fun StartOverPill(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .dpadFocusable(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Icons.Default.Replay, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
        Text(text = "Start over", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Start over beside Resume on a tv title page. the resume point can go while
 * it holds the focus (watched to the end, then back): it stays until the
 * focus leaves, so the focus never drops into the page
 */
@Composable
internal fun TvStartOverButton(visible: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    if (visible || focused) {
        TvHeroButton(
            label = "Start over",
            icon = Icons.Default.Replay,
            modifier = Modifier.onFocusChanged { focused = it.hasFocus },
            onClick = onClick,
        )
    }
}

// ── the now playing sheet: audiobooks and podcast episodes ──────────────────

internal val AUDIO_RESUMABLE = setOf("audiobook", "podcast_episode")

/**
 * "Resumed at 42:10 · Start over" over the scrubber, for the first 8 s of
 * play after the saved point (ResumeRules.chipLive). same 30 s floor as a
 * video. never takes the focus; focused when it ends, it stays until the
 * focus leaves, and pressed it hands the focus to play/pause first
 */
@Composable
internal fun AudioResumedChip(coordinator: PlaybackCoordinator, releaseFocus: () -> Unit = {}) {
    val item = coordinator.activeItem ?: return
    if (item.isVideo || item.itemType !in AUDIO_RESUMABLE) return
    var focused by remember { mutableStateOf(false) }
    val live = ResumeRules.chipLive(item.resumedFromMs, coordinator.positionMs)
    AnimatedVisibility(visible = live || focused, enter = fadeIn(), exit = fadeOut()) {
        Row(
            modifier = Modifier
                .padding(bottom = 10.dp)
                .onFocusChanged { focused = it.isFocused }
                .clip(RoundedCornerShape(999.dp))
                .background(if (focused) Color.White else Color.White.copy(alpha = 0.08f))
                .border(1.dp, Color.White.copy(alpha = if (focused) 1f else 0.16f), RoundedCornerShape(999.dp))
                .clickable {
                    if (focused) releaseFocus()
                    coordinator.startOverAudio()
                }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                ResumeRules.chipLabel(item.resumedFromMs),
                color = if (focused) Color.Black.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.72f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Text("·", color = if (focused) Color.Black.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.4f), fontSize = 13.sp)
            Icon(Icons.Default.Replay, contentDescription = null, tint = if (focused) Color.Black else SoulSyncColors.AccentLight, modifier = Modifier.size(16.dp))
            Text("Start over", color = if (focused) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Start over in the sheet's transport, beside next; only for an audiobook or a podcast episode */
@Composable
internal fun AudioStartOverButton(coordinator: PlaybackCoordinator, size: androidx.compose.ui.unit.Dp = 44.dp) {
    val item = coordinator.activeItem ?: return
    if (item.isVideo || item.itemType !in AUDIO_RESUMABLE) return
    IconButton(
        onClick = { coordinator.startOverAudio() },
        modifier = Modifier.size(size).clip(CircleShape).dpadFocusable(CircleShape).tvRoundFocus(Color.White.copy(alpha = 0.10f)),
    ) {
        Icon(Icons.Default.Replay, contentDescription = "Start over", tint = Color.White, modifier = Modifier.size(22.dp))
    }
}
