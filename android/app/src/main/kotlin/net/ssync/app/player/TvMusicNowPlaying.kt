package net.ssync.app.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.ItemInfoApiClient
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/** one row of the player's More panel; [keepOpen] rows change a setting in place */
internal data class TvPlayerAction(
    val icon: ImageVector,
    val label: String,
    val detail: String? = null,
    val keepOpen: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * the music player on a tv. the cover is the picture; the song's name, artist,
 * album and file quality sit beside it in full. lyrics fill the middle when the
 * song has them, what's next when it doesn't, and the song's facts when nothing
 * is queued. one row of big controls; everything else lives under More, with
 * words, so nothing on screen is a tiny unlabelled icon.
 */
@Composable
internal fun TvMusicNowPlaying(
    coordinator: PlaybackCoordinator,
    api: PlayerApiClient,
    item: ActivePlayable,
    lyrics: List<SyncedLyricLine>,
    positionMs: Long,
    durationMs: Long,
    liked: Boolean,
    onToggleLike: (() -> Unit)?,
    crossfadeSeconds: Int,
    sleepLabel: String,
    sleepActive: Boolean,
    showVisualizer: Boolean,
    visualizerTheme: DesktopVisualizerTheme,
    onCycleTheme: () -> Unit,
    playPauseFocus: FocusRequester,
    moreActions: List<TvPlayerAction>,
) {
    val isTrack = item.itemType == "track"
    val hasDuration = durationMs > 0L
    val frac = if (hasDuration) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    // album, year, genre and quality: the same rows the info sheet shows
    var facts by remember(item.itemType, item.itemId) { mutableStateOf(NowPlayingFacts()) }
    LaunchedEffect(item.itemType, item.itemId) {
        if (!isTrack || !item.inLibrary) return@LaunchedEffect
        val client = ItemInfoApiClient(api.baseUrl, api.pinnedAuthenticatedClient)
        (client.fetch("track", item.itemId) as? MusicApiResult.Success)?.let { facts = NowPlayingFacts.from(it.data) }
    }

    // what fills the middle: lyrics if any, else what's next, else the song's facts
    val upcoming = QueueText.after(coordinator.queue, item)
    var showQueue by remember(item.itemId) { mutableStateOf(false) }
    val middle = when {
        lyrics.isNotEmpty() && !showQueue -> Middle.LYRICS
        upcoming.isNotEmpty() -> Middle.QUEUE
        else -> Middle.ABOUT
    }

    var moreOpen by remember { mutableStateOf(false) }
    val moreFocus = remember { FocusRequester() }
    val moreButtonFocus = remember { FocusRequester() }
    LaunchedEffect(moreOpen) {
        if (moreOpen) {
            delay(60L)
            runCatching { moreFocus.requestFocus() }
        }
    }
    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { playPauseFocus.requestFocus() }
    }

    Box(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxSize().padding(start = 56.dp, end = 48.dp, top = 40.dp, bottom = 34.dp),
            horizontalArrangement = Arrangement.spacedBy(36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // the cover, as big as the screen allows
            Box(
                modifier = Modifier
                    .fillMaxHeight(0.74f)
                    .aspectRatio(1f)
                    .shadow(40.dp, RoundedCornerShape(20.dp), spotColor = Color.Black)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White.copy(alpha = 0.05f)),
            ) {
                AnimatedContent(
                    targetState = showVisualizer,
                    transitionSpec = { fadeIn(tween(260)).togetherWith(fadeOut(tween(180))) },
                    label = "tvMusicCover",
                ) { viz ->
                    if (viz) {
                        DesktopSoulSyncVisualizer(
                            artworkUrl = item.artworkUrl,
                            theme = visualizerTheme,
                            isPlaying = coordinator.isPlaying,
                            onCycleTheme = onCycleTheme,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        SoulSyncArtwork(
                            url = net.ssync.player.PlayerArtwork.full(item.artworkUrl),
                            contentDescription = item.title,
                            fallbackIcon = audioFallbackIcon(item.itemType),
                            maxPx = 1080,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            Column(Modifier.weight(1f).fillMaxHeight()) {
                // quality and playback chips
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    facts.quality?.let { Chip(if (facts.lossless) "LOSSLESS · $it" else it, accent = facts.lossless) }
                    if (crossfadeSeconds > 0 && isTrack) Chip("Crossfade ${crossfadeSeconds}s")
                    if (item.streamUrl.startsWith("file://")) Chip("Offline")
                    if (sleepActive) Chip(sleepLabel, icon = Icons.Default.Bedtime)
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    item.title,
                    color = Color.White,
                    fontSize = 30.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                val artist = item.subtitle.substringBefore(" · ").ifBlank { item.subtitle }
                // a single's album is its own title: say it once
                val album = (facts.album ?: MissingPlays.line(item).substringAfter(" · ", "").ifBlank { null })
                    ?.takeUnless { it.equals(item.title, ignoreCase = true) }
                Text(
                    listOfNotNull(artist.ifBlank { null }, album).joinToString("  ·  "),
                    color = Color.White.copy(alpha = 0.86f),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                facts.metaLine?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = Color.White.copy(alpha = 0.55f), fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                // the middle: lyrics, what's next, or the song's facts
                Column(Modifier.weight(1f).fillMaxWidth().padding(top = 18.dp, bottom = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (lyrics.isNotEmpty()) {
                            Segment("Lyrics", Icons.Default.Lyrics, selected = middle == Middle.LYRICS) { showQueue = false }
                        }
                        if (upcoming.isNotEmpty()) {
                            Segment(QueueText.upNext(upcoming), Icons.AutoMirrored.Filled.QueueMusic, selected = middle == Middle.QUEUE) { showQueue = true }
                        }
                        if (middle == Middle.ABOUT) {
                            Text("About this song", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        if (lyrics.isEmpty() && isTrack) {
                            Text("No lyrics for this song", color = Color.White.copy(alpha = 0.38f), fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        AnimatedContent(
                            targetState = middle,
                            transitionSpec = { fadeIn(tween(200)).togetherWith(fadeOut(tween(140))) },
                            label = "tvMusicMiddle",
                        ) { m ->
                            when (m) {
                                Middle.LYRICS -> SyncedLyricsView(
                                    lines = lyrics,
                                    positionMs = positionMs,
                                    isTv = true,
                                    onSeek = { coordinator.seekTo(it) },
                                    trackId = item.itemId.takeIf { isTrack && item.inLibrary },
                                    api = api,
                                    playing = coordinator.isPlaying,
                                )
                                Middle.QUEUE -> UpNextQueueList(
                                    queue = upcoming,
                                    currentItem = item,
                                    compact = true,
                                    onSelect = { idx, q -> coordinator.playAudio(q, upcoming.drop(idx + 1)) },
                                )
                                Middle.ABOUT -> AboutSong(facts.aboutBeyond(artist))
                            }
                        }
                    }
                }

                AudioResumedChip(coordinator) { runCatching { playPauseFocus.requestFocus() } }
                SonicWaveformScrubber(
                    seedKey = item.itemId,
                    progress = frac,
                    isPlaying = coordinator.isPlaying,
                    isTv = true,
                    onSeekFraction = { f -> coordinator.seekTo((f * durationMs).toLong()) },
                    onSeekDeltaMs = { d -> coordinator.seekTo((positionMs + d).coerceIn(0L, durationMs)) },
                    onTogglePlayPause = { coordinator.togglePlayPause() },
                    trackId = item.itemId.takeIf { isTrack && item.inLibrary },
                    api = api,
                )
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTimeMs(positionMs), color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (hasDuration) "-${formatTimeMs((durationMs - positionMs).coerceAtLeast(0L))}" else "--:--",
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 12.5.sp,
                    )
                }
                Spacer(Modifier.height(12.dp))

                // one row of big controls: like, the transport, more
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (onToggleLike != null) {
                        LabelButton(
                            icon = if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            label = if (liked) "Liked" else "Like",
                            tint = if (liked) Color(0xFFF43F5E) else null,
                            onClick = onToggleLike,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    val repeatMode = coordinator.repeatMode
                    RoundButton(Icons.Default.Shuffle, "Shuffle", on = coordinator.shuffleEnabled, size = 42) { coordinator.toggleShuffle() }
                    Spacer(Modifier.width(10.dp))
                    RoundButton(Icons.Default.SkipPrevious, "Previous", size = 48) { coordinator.skipPrevious() }
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .size(60.dp)
                            .clip(CircleShape)
                            .focusRequester(playPauseFocus)
                            .dpadFocusable(CircleShape, scaleOnFocus = true)
                            .tvFocusFill(CircleShape, Color.White, TvFocusLook.PrimaryRest, Color.White)
                            .clickable { coordinator.togglePlayPause() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (coordinator.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (coordinator.isPlaying) "Pause" else "Play",
                            tint = Color.Black,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    RoundButton(Icons.Default.SkipNext, "Next", size = 48) { coordinator.skipNext() }
                    Spacer(Modifier.width(10.dp))
                    // only draws for an audiobook or a podcast episode
                    AudioStartOverButton(coordinator, size = 42.dp)
                    if (!isTrack) Spacer(Modifier.width(10.dp))
                    RoundButton(
                        if (repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        "Repeat",
                        on = repeatMode != androidx.media3.common.Player.REPEAT_MODE_OFF,
                        size = 42,
                    ) { coordinator.cycleRepeatMode() }
                    Spacer(Modifier.weight(1f))
                    LabelButton(Icons.Default.MoreHoriz, "More", modifier = Modifier.focusRequester(moreButtonFocus)) { moreOpen = true }
                }
            }
        }

        // More: a panel from the right, every option in words, over a dimmed page
        AnimatedVisibility(visible = moreOpen, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
        AnimatedVisibility(
            visible = moreOpen,
            enter = fadeIn(tween(160)) + slideInHorizontally(tween(220)) { it / 3 },
            exit = fadeOut(tween(140)) + slideOutHorizontally(tween(180)) { it / 3 },
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            BackHandler(enabled = moreOpen) {
                moreOpen = false
                runCatching { moreButtonFocus.requestFocus() }
            }
            Column(
                Modifier
                    .fillMaxHeight()
                    .widthIn(min = 300.dp, max = 340.dp)
                    .background(SoulSyncColors.Ink)
                    .border(1.dp, Color.White.copy(alpha = 0.06f))
                    .padding(horizontal = 18.dp, vertical = 28.dp),
            ) {
                Text("More", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                Text(item.title, color = Color.White.copy(alpha = 0.55f), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(14.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                    items(moreActions, key = { it.label }) { a ->
                        val first = a === moreActions.first()
                        MoreRow(
                            a,
                            modifier = if (first) Modifier.focusRequester(moreFocus) else Modifier,
                        ) {
                            if (!a.keepOpen) {
                                moreOpen = false
                                runCatching { moreButtonFocus.requestFocus() }
                            }
                            a.onClick()
                        }
                    }
                }
            }
        }
    }
}

private enum class Middle { LYRICS, QUEUE, ABOUT }

/** the standard More rows for a song, built from what the sheet can do */
internal fun tvMusicMoreActions(
    isTrack: Boolean,
    showVisualizer: Boolean,
    visualizerThemeLabel: String,
    sleepLabel: String,
    speedLabel: String,
    volume: Int,
    eqOn: Boolean,
    onAddToPlaylist: () -> Unit,
    onRadio: (() -> Unit)?,
    onAdventure: (() -> Unit)?,
    onVolume: () -> Unit,
    onEq: () -> Unit,
    onToggleVisualizer: () -> Unit,
    onCycleTheme: () -> Unit,
    onSleep: () -> Unit,
    onSpeed: () -> Unit,
    onStartOver: () -> Unit,
    onInfo: (() -> Unit)?,
    onReport: (() -> Unit)?,
    onStop: () -> Unit,
): List<TvPlayerAction> = buildList {
    if (isTrack) {
        add(TvPlayerAction(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to a playlist", onClick = onAddToPlaylist))
        onRadio?.let { add(TvPlayerAction(Icons.Default.Radio, "Start a radio from this song", "Replaces what's queued after it", onClick = it)) }
        onAdventure?.let { add(TvPlayerAction(Icons.Default.Explore, "Sonic adventure", "A path from this song to another", onClick = it)) }
    }
    add(TvPlayerAction(Icons.AutoMirrored.Filled.VolumeUp, "Volume", net.ssync.player.VolumeRules.label(volume), onClick = onVolume))
    add(TvPlayerAction(Icons.Default.Equalizer, "Equalizer", if (eqOn) "On" else "Off", onClick = onEq))
    add(
        TvPlayerAction(
            if (showVisualizer) Icons.Default.Image else Icons.Default.GraphicEq,
            if (showVisualizer) "Show the cover" else "Show the visualizer",
            keepOpen = true,
            onClick = onToggleVisualizer,
        ),
    )
    if (showVisualizer) add(TvPlayerAction(Icons.Default.GraphicEq, "Visual style", visualizerThemeLabel, keepOpen = true, onClick = onCycleTheme))
    add(TvPlayerAction(Icons.Default.Bedtime, "Sleep timer", sleepLabel, keepOpen = true, onClick = onSleep))
    add(TvPlayerAction(Icons.Default.Speed, "Speed", speedLabel, keepOpen = true, onClick = onSpeed))
    add(TvPlayerAction(Icons.Default.Replay, "Play from the start", onClick = onStartOver))
    onInfo?.let { add(TvPlayerAction(Icons.Default.Info, "Song info", "File, quality and tags", onClick = it)) }
    onReport?.let { add(TvPlayerAction(Icons.Default.Flag, "Report a problem", onClick = it)) }
    add(TvPlayerAction(Icons.Default.Stop, "Stop playing", onClick = onStop))
}

@Composable
private fun Chip(text: String, accent: Boolean = false, icon: ImageVector? = null) {
    val c = if (accent) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.82f)
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (accent) SoulSyncColors.Accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f))
            .border(1.dp, if (accent) SoulSyncColors.Accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.12f), CircleShape)
            .padding(horizontal = 11.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = c, modifier = Modifier.size(12.dp))
        Text(text, color = c, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp, maxLines = 1)
    }
}

@Composable
private fun Segment(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(CircleShape)
            .dpadFocusable(CircleShape)
            .tvFocusFill(CircleShape, restFill = if (selected) Color.White.copy(alpha = 0.16f) else Color.Transparent)
            .border(1.dp, if (selected) Color.White.copy(alpha = 0.3f) else Color.White.copy(alpha = 0.1f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = Color.White.copy(alpha = if (selected) 1f else 0.7f), modifier = Modifier.size(16.dp))
        Text(label, color = Color.White.copy(alpha = if (selected) 1f else 0.7f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, on: Boolean = false, size: Int, onClick: () -> Unit) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .dpadFocusable(CircleShape, scaleOnFocus = true)
            .tvFocusFill(CircleShape, restFill = Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (on) SoulSyncColors.AccentLight else Color.White,
            modifier = Modifier.size((size * 0.5f).dp),
        )
        if (on) {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(4.dp).clip(CircleShape).background(SoulSyncColors.AccentLight))
        }
    }
}

@Composable
private fun LabelButton(
    icon: ImageVector,
    label: String,
    tint: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .height(42.dp)
            .clip(CircleShape)
            .dpadFocusable(CircleShape)
            .tvFocusFill(CircleShape, restFill = Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, null, tint = tint ?: Color.White, modifier = Modifier.size(19.dp))
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MoreRow(a: TvPlayerAction, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .dpadFocusable(RoundedCornerShape(12.dp))
            .tvFocusFill(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(a.icon, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(a.label, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            a.detail?.let { Text(it, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun AboutSong(facts: NowPlayingFacts) {
    if (facts.about.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            Text("Nothing queued after this song.", color = Color.White.copy(alpha = 0.5f), fontSize = 14.sp)
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        facts.about.take(6).forEach { (label, value) ->
            Row {
                Text(label, color = Color.White.copy(alpha = 0.5f), fontSize = 13.5.sp, modifier = Modifier.width(120.dp))
                Text(value, color = Color.White.copy(alpha = 0.9f), fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
