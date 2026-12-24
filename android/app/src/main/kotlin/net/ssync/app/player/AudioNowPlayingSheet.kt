package net.ssync.app.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.filled.Radio
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.ItemInfoTypes
import net.ssync.player.PlayerApiClient
import net.ssync.player.SongRefPayload
import kotlin.math.cos

private enum class NowPlayingPanel {
    ARTWORK,
    LYRICS,
    QUEUE,
}

private val SLEEP_PRESETS_MIN = listOf(0, 15, 30, 45, 60)

/** the sleep button: off, 15, 30, 45, 60 minutes, end of this one, off */
private fun nextSleep(coordinator: PlaybackCoordinator, secondsLeft: Int) {
    if (coordinator.sleepAtEndOfItem) {
        coordinator.setSleepTimer(0)
        return
    }
    val curMin = if (secondsLeft > 0) (secondsLeft + 59) / 60 else 0
    val idx = SLEEP_PRESETS_MIN.indexOfFirst { it > curMin }
    if (idx >= 0) coordinator.setSleepTimer(SLEEP_PRESETS_MIN[idx]) else coordinator.sleepAtEndOfThisItem()
}

private fun sleepLabel(coordinator: PlaybackCoordinator, secondsLeft: Int): String = when {
    coordinator.sleepAtEndOfItem -> "End"
    secondsLeft > 0 -> "${(secondsLeft + 59) / 60}m"
    else -> "Sleep"
}

@Composable
fun AudioNowPlayingSheet(
    coordinator: PlaybackCoordinator,
    api: PlayerApiClient,
    castConnected: Boolean = false,
    onOpenCast: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val item = coordinator.activeItem ?: return
    val isTv = LocalIsTv.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // a radio from the song playing: it keeps playing, the radio replaces what's queued after it
    val startRadioHere: () -> Unit = {
        val now = coordinator.activeItem
        val id = now?.takeIf { it.itemType == "track" }?.itemId?.toIntOrNull()
        if (id != null) {
            scope.launch {
                val line = TrackRadioStarter.start(api, coordinator, id, now)
                android.widget.Toast.makeText(context.applicationContext, line, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    LaunchedEffect(context) { PlayerDevicePrefs.init(context) }
    val prefs by PlayerDevicePrefs.state.collectAsState()

    // the app's one liked-songs state, so a heart here and in a list agree
    val likedState = rememberLikedTracksState(api)
    LaunchedEffect(likedState) { likedState.ensureLoaded() }

    // On TV default right pane to Live Lyrics; on mobile default center pager to Cover Art / Visualizer
    val parsedLyrics = remember(coordinator.lyricsText) { LyricsLrc.parse(coordinator.lyricsText) }
    var panel by remember(isTv) { mutableStateOf(if (isTv) NowPlayingPanel.LYRICS else NowPlayingPanel.ARTWORK) }
    var showVisualizer by remember { mutableStateOf(false) }
    var visualizerTheme by remember { mutableStateOf(DesktopVisualizerTheme.BARSCOPE) }
    val pagerState = rememberPagerState(initialPage = 1, pageCount = { 3 })
    var sleepSecondsLeft by remember { mutableIntStateOf(0) }
    var showEq by remember { mutableStateOf(false) }
    if (showEq) EqualizerSheet(onDismiss = { showEq = false })
    var showVolume by remember { mutableStateOf(false) }
    if (showVolume) MusicVolumeSheet(onDismiss = { showVolume = false })
    // a sonic adventure from the song playing to one you pick
    var showAdventure by remember { mutableStateOf(false) }
    val adventureFrom = item.takeIf { it.itemType == "track" }?.itemId?.toIntOrNull()
    if (showAdventure && adventureFrom != null) {
        SonicAdventureSheet(adventureFrom, item.title, api, coordinator, onDismiss = { showAdventure = false })
    }
    val shuffleOn = coordinator.shuffleEnabled
    val repeatMode = coordinator.repeatMode
    val repeatOn = repeatMode != androidx.media3.common.Player.REPEAT_MODE_OFF
    var addPlaylistTarget by remember { mutableStateOf<SongRefPayload?>(null) }
    var showReportIssue by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    if (showInfo) {
        ItemInfoSheet(
            api = api,
            itemType = item.itemType,
            itemId = item.itemId,
            fallbackTitle = item.title,
            fallbackSubtitle = item.subtitle,
            fallbackArtwork = item.artworkUrl,
            onDismiss = { showInfo = false },
        )
    }
    val cycleTheme: () -> Unit = {
        val themes = DesktopVisualizerTheme.entries
        visualizerTheme = themes[(themes.indexOf(visualizerTheme) + 1) % themes.size]
    }

    val playPauseFocus = remember { FocusRequester() }
    LaunchedEffect(isTv) {
        if (isTv) {
            delay(80L)
            runCatching { playPauseFocus.requestFocus() }
        }
    }

    val isTrack = item.itemType == "track"
    // one that isn't has no radio, lyrics, waveform, info or download to ask for
    val inLibrary = item.inLibrary
    val songRef = remember(item) {
        SongRefPayload(
            lib2TrackId = item.itemId.toIntOrNull(),
            title = item.title,
            artist = item.subtitle.substringBefore(" · ").ifBlank { "Unknown Artist" },
            durationMs = item.durationMs.takeIf { it > 0L },
        )
    }
    val theirs = net.ssync.network.VisitPaths.friendId(item.streamUrl) != null
    val liked = isTrack && likedState.isLiked(songRef.lib2TrackId, songRef.artist, songRef.title)
    val isOfflineLocal = item.streamUrl.startsWith("file://")

    // the timer lives in the coordinator: this only reads it, once a second
    LaunchedEffect(coordinator.sleepEndsAtMs) {
        while (coordinator.sleepEndsAtMs > 0L) {
            sleepSecondsLeft = ((coordinator.sleepEndsAtMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
            delay(1_000L)
        }
        sleepSecondsLeft = 0
    }

    val hasDuration = coordinator.durationMs > 0L
    val dur = if (hasDuration) coordinator.durationMs else 0L
    val pos = if (hasDuration) coordinator.positionMs.coerceIn(0L, dur) else coordinator.positionMs.coerceAtLeast(0L)
    val progressFrac = if (hasDuration) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
    val artScale by animateFloatAsState(
        targetValue = if (coordinator.isPlaying) 1.0f else 0.93f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "plexampArtBreath",
    )

    val pillText = buildString {
        if (isOfflineLocal) append("OFFLINE · ")
        if (prefs.crossfadeSeconds > 0 && isTrack) append("CROSSFADE ${prefs.crossfadeSeconds}s")
        else append("GAPLESS · HI-FI")
    }
    val speed = coordinator.playbackSpeed
    val speedLabel = if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"
    val speedActive = speed != 1.0f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF08090F))
            .onPreviewKeyEvent { ev ->
                if (net.ssync.player.MediaKeys.isPlayPauseKey(ev.nativeKeyEvent.keyCode)) {
                    return@onPreviewKeyEvent musicMediaKey(coordinator, ev.nativeKeyEvent)
                }
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.nativeKeyEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        coordinator.skipNext()
                        true
                    }
                    android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        coordinator.skipPrevious()
                        true
                    }
                    else -> false
                }
            },
    ) {
        // Signature Plexamp atmospheric full-bleed blurred artwork backdrop (180px decode = 16x lighter blur!)
        SoulSyncArtwork(
            url = net.ssync.player.PlayerArtwork.full(item.artworkUrl),
            contentDescription = null,
            maxPx = 180,
            modifier = Modifier
                .fillMaxSize()
                // zoomed past the edges, so a cover's own frame never shows as bands
                .graphicsLayer {
                    scaleX = 1.5f
                    scaleY = 1.5f
                }
                .blur(64.dp),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0xA80A0C16),
                        0.45f to Color(0xCC090B14),
                        1.0f to Color(0xFA07080E),
                    ),
                ),
        )

        if (isTv) {
            // the tv player: cover, the song in full, lyrics or what's next, one row of controls, More
            TvMusicNowPlaying(
                coordinator = coordinator,
                api = api,
                item = item,
                lyrics = parsedLyrics,
                positionMs = pos,
                durationMs = dur,
                liked = liked,
                onToggleLike = if (isTrack && !theirs) ({ scope.launch { likedState.toggle(songRef) } }) else null,
                crossfadeSeconds = prefs.crossfadeSeconds,
                sleepLabel = sleepLabel(coordinator, sleepSecondsLeft),
                sleepActive = sleepSecondsLeft > 0 || coordinator.sleepAtEndOfItem,
                showVisualizer = showVisualizer,
                visualizerTheme = visualizerTheme,
                onCycleTheme = cycleTheme,
                playPauseFocus = playPauseFocus,
                moreActions = tvMusicMoreActions(
                    isTrack = isTrack,
                    showVisualizer = showVisualizer,
                    visualizerThemeLabel = visualizerTheme.label,
                    sleepLabel = if (sleepSecondsLeft > 0 || coordinator.sleepAtEndOfItem) sleepLabel(coordinator, sleepSecondsLeft) else "Off",
                    speedLabel = speedLabel,
                    volume = net.ssync.player.PlayerVolumes.music(LocalContext.current).percent.collectAsState().value,
                    eqOn = prefs.eqEnabled,
                    onAddToPlaylist = { addPlaylistTarget = songRef },
                    onRadio = startRadioHere.takeIf { inLibrary },
                    onAdventure = if (adventureFrom != null) ({ showAdventure = true }) else null,
                    onVolume = { showVolume = true },
                    onEq = { showEq = true },
                    onToggleVisualizer = { showVisualizer = !showVisualizer },
                    onCycleTheme = cycleTheme,
                    onSleep = { nextSleep(coordinator, sleepSecondsLeft) },
                    onSpeed = { coordinator.cycleSpeed() },
                    onStartOver = { if (isTrack) coordinator.seekTo(0L) else coordinator.startOverAudio() },
                    onInfo = if (inLibrary && ItemInfoTypes.supports(item.itemType)) ({ showInfo = true }) else null,
                    onReport = if (inLibrary) ({ showReportIssue = true }) else null,
                    onStop = {
                        coordinator.stopPlayback()
                        onDismiss()
                    },
                ),
            )
        } else {
            // =========================================================================
            // MOBILE PORTRAIT PLEXAMP-KILLER LAYOUT
            // =========================================================================
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Part {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .dpadFocusable(CircleShape).tvRoundFocus(Color.White.copy(alpha = 0.08f)),
                        ) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Minimize", tint = Color.White, modifier = Modifier.size(26.dp))
                        }

                        Column(
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = when (pagerState.currentPage) {
                                    0 -> "LIVE LYRICS"
                                    2 -> QueueText.upNext(QueueText.after(coordinator.queue, item)).uppercase()
                                    else -> if (showVisualizer) "VISUALIZER · ${visualizerTheme.label.uppercase()}" else if (isOfflineLocal) "PLAYING OFFLINE" else "NOW PLAYING"
                                },
                                color = SoulSyncColors.AccentLight,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.2.sp,
                            )
                            if (item.subtitle.isNotBlank()) {
                                Text(
                                    text = MissingPlays.line(item),
                                    color = Color.White.copy(alpha = 0.78f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        if (inLibrary && ItemInfoTypes.supports(item.itemType)) {
                            ItemInfoIconButton(
                                api = api,
                                itemType = item.itemType,
                                itemId = item.itemId,
                                title = item.title,
                                subtitle = item.subtitle,
                                artworkUrl = item.artworkUrl,
                                size = 38.dp,
                                tint = Color.White.copy(alpha = 0.85f),
                                background = Color.White.copy(alpha = 0.08f),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        if (!theirs && inLibrary) IconButton(
                            onClick = { showReportIssue = true },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .dpadFocusable(androidx.compose.foundation.shape.CircleShape).tvRoundFocus(Color.White.copy(alpha = 0.08f)),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Flag,
                                contentDescription = "Report issue",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        if (onOpenCast != null) {
                            IconButton(
                                onClick = onOpenCast,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .dpadFocusable(androidx.compose.foundation.shape.CircleShape).tvRoundFocus(Color.White.copy(alpha = 0.08f)),
                            ) {
                                Icon(
                                    imageVector = if (castConnected) Icons.Default.CastConnected else Icons.Default.Cast,
                                    contentDescription = "Cast",
                                    tint = if (castConnected) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.size(38.dp))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Part {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // 3-page swipeable Plexamp center stage:
                        // Slide Right -> Lyrics (0) | Center -> Cover Art <-> Visualizer on tap (1) | Slide Left -> Queue (2)
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            beyondViewportPageCount = 1,
                        ) { page ->
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                when (page) {
                                    0 -> {
                                        SyncedLyricsView(
                                            lines = parsedLyrics,
                                            positionMs = pos,
                                            isTv = false,
                                            onSeek = { coordinator.seekTo(it) },
                                            trackId = item.itemId.takeIf { isTrack && inLibrary },
                                            api = api,
                                            playing = coordinator.isPlaying,
                                        )
                                    }

                                    1 -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.92f)
                                                .aspectRatio(1f)
                                                .graphicsLayer {
                                                    scaleX = artScale
                                                    scaleY = artScale
                                                }
                                                .shadow(
                                                    28.dp,
                                                    RoundedCornerShape(22.dp),
                                                    ambientColor = Color.Black,
                                                    spotColor = SoulSyncColors.Accent.copy(alpha = 0.35f),
                                                )
                                                .clip(RoundedCornerShape(22.dp))
                                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
                                                .clickable { showVisualizer = !showVisualizer },
                                        ) {
                                            AnimatedContent(
                                                targetState = showVisualizer,
                                                transitionSpec = { fadeIn(tween(240)).togetherWith(fadeOut(tween(180))) },
                                                label = "mobileCoverVisualizerToggle",
                                            ) { vizActive ->
                                                if (vizActive) {
                                                    DesktopSoulSyncVisualizer(
                                                        artworkUrl = item.artworkUrl,
                                                        theme = visualizerTheme,
                                                        isPlaying = coordinator.isPlaying,
                                                        onCycleTheme = {
                                                            val themes = DesktopVisualizerTheme.entries
                                                            visualizerTheme = themes[(themes.indexOf(visualizerTheme) + 1) % themes.size]
                                                        },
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
                                    }

                                    else -> {
                                        UpNextQueueList(
                                            queue = coordinator.queue,
                                            currentItem = item,
                                            onSelect = { idx, qItem -> coordinator.playAudio(qItem, coordinator.queue.drop(idx + 1)) },
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Subtle 3-dot swipe indicator (Lyrics • Cover/Visualizer • Queue)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            repeat(3) { idx ->
                                val active = pagerState.currentPage == idx
                                Box(
                                    modifier = Modifier
                                        .width(if (active) 18.dp else 6.dp)
                                        .height(5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (active) SoulSyncColors.AccentLight
                                            else Color.White.copy(alpha = 0.28f),
                                        ),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Part {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = item.title,
                                color = Color.White,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (item.subtitle.isNotBlank()) {
                                Text(
                                    text = MissingPlays.line(item),
                                    color = SoulSyncColors.TextSoft,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (isTrack && !theirs) {
                            IconButton(
                                onClick = { scope.launch { likedState.toggle(songRef) } },
                                modifier = Modifier.size(38.dp).dpadFocusable(androidx.compose.foundation.shape.CircleShape).tvRoundFocus(),
                            ) {
                                Icon(
                                    imageVector = if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = if (liked) "Unlike" else "Like",
                                    tint = if (liked) Color(0xFFF43F5E) else Color.White.copy(alpha = 0.8f),
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            IconButton(
                                onClick = { addPlaylistTarget = songRef },
                                modifier = Modifier.size(38.dp).dpadFocusable(androidx.compose.foundation.shape.CircleShape).tvRoundFocus(),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                                    contentDescription = "Add to playlist",
                                    tint = Color.White.copy(alpha = 0.8f),
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            if (inLibrary) IconButton(
                                onClick = { startRadioHere() },
                                modifier = Modifier.size(38.dp).clip(CircleShape).dpadFocusable(CircleShape).tvRoundFocus(),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Radio,
                                    contentDescription = "Start radio",
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        }
                        if (inLibrary) OfflineDownloadButton(
                            api = api,
                            itemType = item.itemType,
                            itemId = item.itemId,
                            title = item.title,
                            subtitle = item.subtitle,
                            artworkUrl = item.artworkUrl,
                            streamUrl = if (isOfflineLocal) api.streamUrl(item.itemType, item.itemId) else item.streamUrl,
                            isVideo = false,
                            parentId = item.parentId,
                            compact = true,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                AudioResumedChip(coordinator)
                // Signature Plexamp Sonic Waveform Scrubber
                SonicWaveformScrubber(
                    seedKey = item.itemId,
                    progress = progressFrac,
                    isPlaying = coordinator.isPlaying,
                    isTv = false,
                    onSeekFraction = { frac -> coordinator.seekTo((frac * dur).toLong()) },
                    onSeekDeltaMs = { delta -> coordinator.seekTo((pos + delta).coerceIn(0L, dur)) },
                    onTogglePlayPause = { coordinator.togglePlayPause() },
                    trackId = item.itemId.takeIf { isTrack && inLibrary },
                    api = api,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(formatTimeMs(pos), color = SoulSyncColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = pillText,
                        color = SoulSyncColors.TextSoft,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                    Text(if (hasDuration) "-${formatTimeMs((dur - pos).coerceAtLeast(0L))}" else "--:--", color = SoulSyncColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                }

                Spacer(modifier = Modifier.height(14.dp))

                Part {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = { coordinator.skipPrevious() }, modifier = Modifier.size(38.dp).dpadFocusable(androidx.compose.foundation.shape.CircleShape).tvRoundFocus()) {
                                Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(28.dp))
                            }
                            IconButton(
                                onClick = {
                                    coordinator.stopPlayback()
                                    onDismiss()
                                },
                                modifier = Modifier.size(38.dp).dpadFocusable(androidx.compose.foundation.shape.CircleShape).tvRoundFocus(),
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = "Stop", tint = Color(0xFFFDA4AF), modifier = Modifier.size(26.dp))
                            }
                            IconButton(onClick = { coordinator.skipNext() }, modifier = Modifier.size(38.dp).dpadFocusable(androidx.compose.foundation.shape.CircleShape).tvRoundFocus()) {
                                Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(28.dp))
                            }
                            AudioStartOverButton(coordinator, size = 38.dp)
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        IconButton(
                            onClick = { coordinator.togglePlayPause() },
                            modifier = Modifier
                                .size(64.dp)
                                .shadow(16.dp, CircleShape, spotColor = Color.White.copy(alpha = 0.4f))
                                .clip(CircleShape)
                                .dpadFocusable(CircleShape, onLightSurface = true)
                                .tvFocusFill(CircleShape, Color.White, TvFocusLook.PrimaryRest, Color.White),
                        ) {
                            Icon(
                                imageVector = if (coordinator.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (coordinator.isPlaying) "Pause" else "Play",
                                tint = Color.Black,
                                modifier = Modifier.size(34.dp),
                            )
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = { coordinator.toggleShuffle() }, modifier = Modifier.size(38.dp).dpadFocusable(androidx.compose.foundation.shape.CircleShape).tvRoundFocus()) {
                                Icon(
                                    Icons.Default.Shuffle,
                                    contentDescription = "Shuffle",
                                    tint = if (shuffleOn) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.6f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(onClick = { coordinator.cycleRepeatMode() }, modifier = Modifier.size(38.dp).dpadFocusable(androidx.compose.foundation.shape.CircleShape).tvRoundFocus()) {
                                Icon(
                                    imageVector = if (repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE) {
                                        Icons.Default.RepeatOne
                                    } else {
                                        Icons.Default.Repeat
                                    },
                                    contentDescription = "Loop",
                                    tint = if (repeatOn) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.6f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (speedActive) SoulSyncColors.Accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.08f))
                                    .border(
                                        1.dp,
                                        if (speedActive) SoulSyncColors.Accent.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.14f),
                                        RoundedCornerShape(999.dp),
                                    )
                                    .clickable { coordinator.cycleSpeed() }
                                    .padding(horizontal = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = speedLabel,
                                    color = if (speedActive) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.82f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                            EqPill(prefs) { showEq = true }
                            if (adventureFrom != null) AdventurePill { showAdventure = true }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Part {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DockTab(
                            icon = Icons.Default.Lyrics,
                            label = "Lyrics",
                            active = pagerState.currentPage == 0,
                            onClick = {
                                scope.launch {
                                    pagerState.animateScrollToPage(if (pagerState.currentPage == 0) 1 else 0)
                                }
                            },
                        )
                        DockTab(
                            icon = Icons.Default.GraphicEq,
                            label = "Visuals",
                            active = pagerState.currentPage == 1 && showVisualizer,
                            onClick = {
                                scope.launch {
                                    if (pagerState.currentPage != 1) {
                                        showVisualizer = true
                                        pagerState.animateScrollToPage(1)
                                    } else {
                                        showVisualizer = !showVisualizer
                                    }
                                }
                            },
                        )
                        DockTab(
                            icon = Icons.AutoMirrored.Filled.QueueMusic,
                            label = "Queue",
                            active = pagerState.currentPage == 2,
                            onClick = {
                                scope.launch {
                                    pagerState.animateScrollToPage(if (pagerState.currentPage == 2) 1 else 2)
                                }
                            },
                        )
                        DockTab(
                            icon = Icons.Default.Bedtime,
                            label = sleepLabel(coordinator, sleepSecondsLeft),
                            active = sleepSecondsLeft > 0 || coordinator.sleepAtEndOfItem,
                            onClick = {
                                nextSleep(coordinator, sleepSecondsLeft)
                            },
                        )
                    }
                }
            }
        }
    }

    if (showReportIssue) {
        ReportIssueDialog(
            api = api,
            itemType = item.itemType,
            itemId = item.itemId,
            title = item.title,
            subtitle = item.subtitle,
            positionSec = (coordinator.positionMs / 1000L).toInt(),
            onDismiss = { showReportIssue = false },
        )
    }

    if (addPlaylistTarget != null) {
        AddToPlaylistSheet(
            song = addPlaylistTarget!!,
            api = api,
            onDismiss = { addPlaylistTarget = null },
        )
    }
}

/**
 * Plexamp-signature interactive 56-bar Sonic Waveform Scrubber:
 * - Touch tap/drag scrubbing on mobile
 * - D-pad Left/Right (±10s, hold ±30s) & Center Play/Pause on Android TV
 * - Played bars glow in SoulSync Accent -> White; unplayed bars sit in frosted glass
 */
@Composable
internal fun SonicWaveformScrubber(
    seedKey: String,
    progress: Float,
    isPlaying: Boolean,
    isTv: Boolean,
    onSeekFraction: (Float) -> Unit,
    onSeekDeltaMs: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    /** a library song's id: its measured levels draw the bars */
    trackId: String? = null,
    api: PlayerApiClient? = null,
) {
    val barCount = 56
    // the song's own loudness from the server's music analysis. a song not
    // analysed yet is analysed when we ask (now=1), so it's asked again a few
    // seconds later. until then the bars are even, not a made-up shape (they
    // were sine waves seeded from the id)
    var measured by remember(seedKey) { mutableStateOf<List<Float>?>(null) }
    LaunchedEffect(seedKey, trackId, api) {
        if (trackId == null || api == null) return@LaunchedEffect
        for (wait in listOf(0L, 8_000L, 12_000L, 40_000L)) {
            if (wait > 0) kotlinx.coroutines.delay(wait)
            val levels = runCatching { api.fetchTrackWaveform(trackId) }.getOrNull()
            val bars = levels?.let { net.ssync.player.WaveformBars.fromLevels(it, barCount) }
            if (bars != null) {
                measured = bars
                return@LaunchedEffect
            }
        }
    }
    val bars = measured ?: remember(barCount) { net.ssync.player.WaveformBars.placeholder(barCount) }
    var isFocused by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableStateOf<Float?>(null) }
    val activeFrac = (dragFrac ?: progress).coerceIn(0f, 1f)
    val accentColor = SoulSyncColors.AccentLight

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (isFocused) {
                    Modifier
                        .background(Color.White.copy(alpha = 0.10f))
                        .border(2.5.dp, Color.White, RoundedCornerShape(10.dp))
                } else {
                    Modifier
                },
            )
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .then(if (isTv) Modifier.focusable() else Modifier)
            .onPreviewKeyEvent { ev ->
                if (!isTv || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val step = if (ev.nativeKeyEvent.repeatCount > 3) 30_000L else 10_000L
                when (ev.nativeKeyEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> {
                        onSeekDeltaMs(-step)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        onSeekDeltaMs(step)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                    android.view.KeyEvent.KEYCODE_ENTER -> {
                        onTogglePlayPause()
                        true
                    }
                    else -> false
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onSeekFraction(frac)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        dragFrac?.let(onSeekFraction)
                        dragFrac = null
                    },
                    onDragCancel = { dragFrac = null },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragFrac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    },
                )
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val totalW = size.width
            val totalH = size.height
            val slotW = totalW / barCount
            val barW = (slotW * 0.58f).coerceAtLeast(2.dp.toPx())
            val radius = CornerRadius(barW / 2f, barW / 2f)
            val activeIndex = (activeFrac * barCount).toInt()

            bars.forEachIndexed { idx, amp ->
                val barH = (amp * totalH).coerceAtLeast(4.dp.toPx())
                val x = idx * slotW + (slotW - barW) / 2f
                val y = (totalH - barH) / 2f
                val played = idx <= activeIndex
                val isHead = idx == activeIndex
                val color = when {
                    isHead -> Color.White
                    played -> if (isPlaying) accentColor else Color.White.copy(alpha = 0.82f)
                    else -> Color.White.copy(alpha = 0.22f)
                }
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, y),
                    size = Size(barW, barH),
                    cornerRadius = radius,
                )
            }
        }
    }
}

/**
 * Time-synced Apple Music / Plexamp-beating live lyrics view:
 * Auto-scrolls the active line smoothly into focus and lets users click/tap any synced line to seek.
 */
@Composable
internal fun SyncedLyricsView(
    lines: List<SyncedLyricLine>,
    positionMs: Long,
    isTv: Boolean,
    onSeek: (Long) -> Unit,
    /** the song (a library track id): translate, romanise and the saved timing need it */
    trackId: String? = null,
    api: PlayerApiClient? = null,
    playing: Boolean = true,
) {
    if (lines.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Default.Lyrics, contentDescription = null, tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(40.dp))
                Text(
                    text = "No lyrics available for this track",
                    color = SoulSyncColors.TextSoft,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        return
    }

    val extras = remember(trackId, lines) { LyricsTrackExtras() }
    val hasTimestamps = remember(lines) { lines.any { it.timeMs != null } }
    val activeIdx = remember(lines, positionMs, hasTimestamps, extras.offsetMs) {
        if (!hasTimestamps) -1
        else lines.indexOfLast { it.timeMs != null && it.timeMs <= positionMs + extras.offsetMs + 250L }
    }
    // the song's clock between position reports: only the line being sung reads it
    val clock = rememberLyricClock(positionMs, playing, active = activeIdx >= 0 && lines[activeIdx].words.isNotEmpty())
    val listState = rememberLazyListState()
    // bilingual files: the translation sits under each line, hidden on this device if asked
    val prefs by PlayerDevicePrefs.state.collectAsState()
    val hasSubs = remember(lines) { LyricsLrc.hasSubLines(lines) }
    val showSubs = hasSubs && !prefs.hideLyricTranslation

    // on a tv the lyrics are one stop: up and down pass over them to the
    // controls (every line was a stop, and reaching the scrubber meant
    // pressing through the whole song). OK steps in to pick a line; Back, or
    // past the first or last line, steps out. LyricsTvFocus says why the steps
    val tvFocus = remember(lines) { LyricsTvFocus() }
    val boxFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val lineFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var pickIdx by remember(lines) { androidx.compose.runtime.mutableIntStateOf(-1) }
    LaunchedEffect(tvFocus.mode) {
        when (tvFocus.mode) {
            LyricsTvFocus.Mode.ENTERING -> {
                // the line is focusable now: focus it, then the box stops being a stop
                androidx.compose.runtime.withFrameNanos { }
                if (runCatching { lineFocus.requestFocus() }.isSuccess) tvFocus.entered() else tvFocus.closed()
            }
            LyricsTvFocus.Mode.LEAVING -> {
                androidx.compose.runtime.withFrameNanos { }
                runCatching { boxFocus.requestFocus() }
                tvFocus.closed()
            }
            else -> Unit
        }
    }

    // the view's own height: synced lines get half of it above and below, so
    // the first and last lines can sit in the middle too
    var viewportPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(activeIdx, tvFocus.mode, viewportPx) {
        // picking a line: the list stays where the remote put it
        if (activeIdx >= 0 && viewportPx > 0 && !(isTv && tvFocus.mode == LyricsTvFocus.Mode.PICKING)) {
            // the line being sung sits in the middle. it used to be scrolled to
            // two items below the top: big tv lines that wrap, with a
            // translation under them, put it below the view, out of sight
            listState.centerLyricLine(activeIdx)
        }
    }

    // the pills sit above the lyrics: on a tv every synced line is a stop, so
    // under them they were 60 presses away. Up from the top line on screen reaches them
    val toolsFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    Column(modifier = Modifier.fillMaxSize()) {
    LyricsToolsRow(
        lines = lines,
        trackId = trackId,
        api = api,
        extras = extras,
        synced = hasTimestamps,
        firstFocus = toolsFocus,
        fileTranslation = if (hasSubs) {
            {
                LyricTranslationSwitch(
                    hidden = prefs.hideLyricTranslation,
                    onToggle = { PlayerDevicePrefs.update { it.copy(hideLyricTranslation = !it.hideLyricTranslation) } },
                )
            }
        } else {
            null
        },
    )
    var boxFocused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .then(
                if (isTv) {
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .border(
                            2.dp,
                            if (boxFocused) SoulSyncColors.AccentLight else Color.Transparent,
                            RoundedCornerShape(12.dp),
                        )
                        .onFocusChanged { f ->
                            boxFocused = f.isFocused
                            // stepped out past the first or last line: one stop again
                            if (!f.hasFocus && tvFocus.mode == LyricsTvFocus.Mode.PICKING) tvFocus.closed()
                        }
                        .onPreviewKeyEvent { ev ->
                            if (ev.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                boxFocused && (ev.key == androidx.compose.ui.input.key.Key.DirectionCenter ||
                                    ev.key == androidx.compose.ui.input.key.Key.Enter ||
                                    ev.key == androidx.compose.ui.input.key.Key.NumPadEnter) -> {
                                    pickIdx = if (activeIdx >= 0) activeIdx else listState.firstVisibleItemIndex
                                    tvFocus.enter()
                                    true
                                }
                                ev.key == androidx.compose.ui.input.key.Key.Back && tvFocus.mode == LyricsTvFocus.Mode.PICKING -> {
                                    tvFocus.leave()
                                    true
                                }
                                else -> false
                            }
                        }
                        .focusRequester(boxFocus)
                        .focusProperties { canFocus = tvFocus.boxFocusable }
                        .focusable()
                } else {
                    Modifier
                },
            ),
    ) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val edgePad = if (hasTimestamps && viewportPx > 0) with(density) { (viewportPx * 0.4f).toDp() } else 12.dp
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewportPx = it.height },
        contentPadding = PaddingValues(vertical = edgePad),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 12.dp),
    ) {
        itemsIndexed(lines) { idx, line ->
            val isActive = hasTimestamps && idx == activeIdx
            val alpha = when {
                !hasTimestamps -> 0.90f
                isActive -> 1.0f
                idx < activeIdx -> 0.42f
                else -> 0.52f
            }
            // a duet's second voice answers from the other side
            val align = if (line.secondVoice) TextAlign.End else TextAlign.Start
            val size = when {
                isActive && isTv -> 24
                isActive -> 22
                isTv -> 19
                else -> 18
            }
            val height = if (isActive) 32 else 26
            Column(
                horizontalAlignment = if (line.secondVoice) Alignment.End else Alignment.Start,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .then(
                        if (line.timeMs != null) {
                            Modifier
                                .then(
                                    if (isTv) {
                                        Modifier.onPreviewKeyEvent { ev ->
                                            val up = ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                                                ev.key == androidx.compose.ui.input.key.Key.DirectionUp
                                            up && idx <= listState.firstVisibleItemIndex &&
                                                runCatching { toolsFocus.requestFocus() }.isSuccess
                                        }
                                    } else {
                                        Modifier
                                    },
                                )
                                .then(
                                    if (isTv) {
                                        Modifier
                                            .then(if (idx == pickIdx) Modifier.focusRequester(lineFocus) else Modifier)
                                            .focusProperties { canFocus = tvFocus.linesFocusable }
                                            // the picked line: white with its words drawn dark (white words on the
                                            // white focus were a blank bar)
                                            .tvFocusFill(RoundedCornerShape(10.dp))
                                    } else {
                                        Modifier
                                    },
                                )
                                .dpadFocusable(RoundedCornerShape(10.dp), drawRim = !isTv)
                                .clickable { onSeek((line.timeMs - extras.offsetMs).coerceAtLeast(0L)) }
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                if (isActive && (line.words.isNotEmpty() || line.bgWords.isNotEmpty())) {
                    SungLyricLine(line, clock, extras.offsetMs, size, height, align)
                } else {
                    RestingLyricLine(
                        line,
                        color = if (isActive) Color.White else Color.White.copy(alpha = alpha),
                        fontSizeSp = size,
                        lineHeightSp = height,
                        align = align,
                        weight = if (isActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                    )
                }
                if (showSubs) {
                    line.sub.forEach { sub ->
                        Text(
                            text = sub,
                            color = Color.White.copy(alpha = if (isActive) 0.72f else alpha * 0.8f),
                            fontSize = if (isTv) 15.sp else 14.sp,
                            lineHeight = if (isTv) 21.sp else 19.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = align,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                LyricAiLines(idx, extras, Color.White.copy(alpha = if (isActive) 0.72f else alpha * 0.8f), isTv, align)
            }
        }
    }
    if (isTv && boxFocused) {
        Text(
            text = "OK to pick a line",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
    }
    }
}

/**
 * the tv lyrics' focus steps. a focused node that stops being focusable drops
 * focus somewhere else on the page (tv-focus notes), so going in and out
 * passes through a step where both the box and the lines can hold it.
 */
@androidx.compose.runtime.Stable
internal class LyricsTvFocus {
    enum class Mode { CLOSED, ENTERING, PICKING, LEAVING }

    var mode by mutableStateOf(Mode.CLOSED)
        private set

    /** the box is a stop: closed, and on the way in or out */
    val boxFocusable: Boolean get() = mode != Mode.PICKING

    /** the lines are stops only while picking (and on the way in or out) */
    val linesFocusable: Boolean get() = mode != Mode.CLOSED

    fun enter() { if (mode == Mode.CLOSED) mode = Mode.ENTERING }
    fun entered() { if (mode == Mode.ENTERING) mode = Mode.PICKING }
    fun leave() { if (mode == Mode.PICKING) mode = Mode.LEAVING }
    fun closed() { mode = Mode.CLOSED }
}

/** "Hide translation" / "Show translation": one pill that only changes its words, so the tv focus stays on it */
@Composable
private fun LyricTranslationSwitch(hidden: Boolean, onToggle: () -> Unit) {
    val rest = if (hidden) Color.White.copy(alpha = 0.06f) else SoulSyncColors.Accent.copy(alpha = 0.18f)
    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, if (hidden) Color.White.copy(alpha = 0.10f) else SoulSyncColors.Accent.copy(alpha = 0.45f)),
        modifier = Modifier
            .dpadFocusable(CircleShape)
            .tvFocusFill(CircleShape, rest, rest)
            .semantics { stateDescription = if (hidden) "Translation hidden" else "Translation shown" }
            .clickable(onClick = onToggle),
    ) {
        Text(
            text = if (hidden) "Show translation" else "Hide translation",
            color = if (hidden) Color.White.copy(alpha = 0.78f) else Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
internal fun UpNextQueueList(
    queue: List<ActivePlayable>,
    currentItem: ActivePlayable,
    /** the tv player: tighter rows so four or five fit beside the cover, not two */
    compact: Boolean = false,
    onSelect: (Int, ActivePlayable) -> Unit,
) {
    if (queue.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Queue is empty", color = SoulSyncColors.TextSecondary, fontSize = 14.sp)
        }
        return
    }
    val moreFrom = QueueText.moreFrom(queue)
    val clips by net.ssync.player.MissingSongs.clips.collectAsState()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 6.dp),
    ) {
        itemsIndexed(queue, key = { idx, q -> "${idx}_${q.itemType}_${q.itemId}" }) { idx, qItem ->
            val isCurrent = qItem.itemId == currentItem.itemId && qItem.itemType == currentItem.itemType
            if (idx == moreFrom) MoreLikeThisLabel()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvArtFocus(RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isCurrent) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.04f))
                    .border(
                        1.dp,
                        if (isCurrent) SoulSyncColors.Accent.copy(alpha = 0.55f) else Color.Transparent,
                        RoundedCornerShape(12.dp),
                    )
                    .clickable { onSelect(idx, qItem) }
                    .padding(horizontal = 10.dp, vertical = if (compact) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp),
            ) {
                Box(modifier = Modifier.size(if (compact) 32.dp else 42.dp).clip(RoundedCornerShape(if (compact) 6.dp else 8.dp))) {
                    SoulSyncArtwork(url = qItem.artworkUrl, contentDescription = qItem.title, fallbackIcon = audioFallbackIcon(qItem.itemType), modifier = Modifier.fillMaxSize())
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = qItem.title,
                        color = if (isCurrent) SoulSyncColors.AccentLight else Color.White,
                        fontSize = if (compact) 13.sp else 14.sp,
                        lineHeight = if (compact) 16.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (qItem.subtitle.isNotBlank()) {
                        Text(
                            text = MissingPlays.line(qItem, clips),
                            color = SoulSyncColors.TextSecondary,
                            fontSize = if (compact) 11.sp else 12.sp,
                            lineHeight = if (compact) 14.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (isCurrent) {
                    Text(
                        text = "PLAYING",
                        color = SoulSyncColors.AccentLight,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun DockTab(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    // a tv: white with dark words while focused (the fill under the border is tvFocusFill's)
    val rest = if (active) SoulSyncColors.Accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f)
    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, if (active) SoulSyncColors.Accent.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.08f)),
        modifier = Modifier.dpadFocusable(CircleShape).tvFocusFill(CircleShape, rest, rest).clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.78f),
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                color = if (active) Color.White else Color.White.copy(alpha = 0.78f),
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

internal fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return "%d:%02d".format(m, s)
}

/** play/pause keys on the music sheet: toggle, play, pause, and the tv remote's cec pause
 * that means play again. eats the key up and held repeats so the session doesn't act too */
private fun musicMediaKey(coordinator: PlaybackCoordinator, native: android.view.KeyEvent): Boolean {
    if (native.action != android.view.KeyEvent.ACTION_DOWN || native.repeatCount > 0) return true
    val playing = coordinator.isPlaying
    val action = net.ssync.player.MediaKeys.actionFor(native.keyCode, native.source, playing) ?: return false
    if ((action == net.ssync.player.MediaKeyAction.PLAY) != playing) coordinator.togglePlayPause()
    return true
}


/** scroll so line [index] sits in the middle of the view: a short glide when
 *  it is on screen, a jump to it first when it is not (a seek, a skip) */
internal suspend fun androidx.compose.foundation.lazy.LazyListState.centerLyricLine(index: Int) {
    fun offsetToCenter(): Float? {
        val info = layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return null
        val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
        return (item.offset + item.size / 2 - middle).toFloat()
    }
    val near = offsetToCenter()
    if (near != null) {
        if (kotlin.math.abs(near) > 1f) {
            animateScrollBy(near)
        }
        return
    }
    scrollToItem(index)
    androidx.compose.runtime.withFrameNanos { }
    offsetToCenter()?.let { if (kotlin.math.abs(it) > 1f) animateScrollBy(it) }
}
