package net.ssync.app.player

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.eq.EqualizerSheet
import net.ssync.app.player.eq.equalizerNow
import net.ssync.app.player.skins.TvSkinned
import net.ssync.app.player.skins.neverLost
import net.ssync.app.player.skins.pages
import net.ssync.app.player.skins.staysIn
import net.ssync.app.player.together.ListenTogether
import net.ssync.app.player.together.RoomText
import net.ssync.app.player.together.roomHere
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.ItemInfoTypes
import net.ssync.player.PlayerApiClient
import net.ssync.player.SongRefPayload
import net.ssync.player.direct.DirectSound
import net.ssync.player.direct.DirectWords
import net.ssync.player.together.ListeningRooms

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
    onTop: Boolean = true,
    onOpenCast: (() -> Unit)? = null,
    onOpenPage: (PlayerDestination) -> Unit = {},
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

    val parsedLyrics = remember(coordinator.lyricsText) { LyricsLrc.parse(coordinator.lyricsText) }
    // the same choice as "Music visuals" in Settings
    val showVisualizer = MusicVisual.of(prefs) != null
    val visualizerTheme = MusicVisual.last(prefs)
    val toggleVisualizer: () -> Unit = { PlayerDevicePrefs.update(MusicVisual::toggled) }
    var sleepSecondsLeft by remember { mutableIntStateOf(0) }
    var showEq by remember { mutableStateOf(false) }
    if (showEq) EqualizerSheet(coordinator.homeApi, casting = castConnected, onDismiss = { showEq = false })
    val eqNow = equalizerNow()
    var showVolume by remember { mutableStateOf(false) }
    if (showVolume) MusicVolumeSheet(onDismiss = { showVolume = false })
    // a sonic adventure from the song playing to one you pick
    var showAdventure by remember { mutableStateOf(false) }
    val adventureFrom = item.takeIf { it.itemType == "track" }?.itemId?.toIntOrNull()
    if (showAdventure && adventureFrom != null) {
        SonicAdventureSheet(adventureFrom, item.title, api, coordinator, onDismiss = { showAdventure = false })
    }
    // it picks what plays next
    var showDj by remember { mutableStateOf(false) }
    var showMix by remember { mutableStateOf(false) }
    if (showMix) BetweenSongsSheet { showMix = false }
    if (showDj) DjSheet(coordinator, onDismiss = { showDj = false }, onMix = { showDj = false; showMix = true })
    val dj by net.ssync.player.MusicQueue.dj.collectAsState()
    val repeatMode = coordinator.repeatMode
    val room = roomHere()
    val anyRoom by ListeningRooms.room.collectAsState()
    // no blend and no fade there, so it says that in their place
    val straight = DirectSound.now.collectAsState().value?.format?.let { DirectWords.TITLE }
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
    val cycleTheme: () -> Unit = { PlayerDevicePrefs.update(MusicVisual::stepped) }
    val ways = rememberSongWays(item, api, onOpenPage)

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
    val speed = coordinator.playbackSpeed
    val speedLabel = if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"

    // the rare things: a tv has them in its panel, a phone in a sheet
    val volumeNow = net.ssync.player.PlayerVolumes.music(LocalContext.current).percent.collectAsState().value
    val moreActions: ((() -> Unit)?, (() -> Unit)?) -> List<TvPlayerAction> = { onVolume, onSkins ->
        tvMusicMoreActions(
            isTrack = isTrack,
            showVisualizer = showVisualizer,
            visualizerThemeLabel = visualizerTheme.label,
            sleepLabel = if (sleepSecondsLeft > 0 || coordinator.sleepAtEndOfItem) sleepLabel(coordinator, sleepSecondsLeft) else "Off",
            speedLabel = speedLabel,
            volume = volumeNow,
            eqNow = eqNow,
            onAddToPlaylist = { addPlaylistTarget = songRef },
            onRadio = startRadioHere.takeIf { inLibrary && room == null },
            onAdventure = if (adventureFrom != null && room == null) ({ showAdventure = true }) else null,
            dj = DjText.now(dj),
            onDj = if (room == null && DjText.fits(item)) ({ showDj = true }) else null,
            together = anyRoom?.let { RoomText.who(it.party) },
            ways = ways,
            onTogether = when {
                anyRoom != null -> ({ ListenTogether.open = true })
                ListenTogether.fits(coordinator.activeItem) -> ({ ListenTogether.asking = ListenTogether.ofNow(coordinator) })
                else -> null
            },
            onVolume = onVolume,
            onEq = { showEq = true },
            onToggleVisualizer = toggleVisualizer,
            onCycleTheme = cycleTheme,
            onSleep = { nextSleep(coordinator, sleepSecondsLeft) },
            onSpeed = if (room == null) ({ coordinator.cycleSpeed() }) else null,
            onStartOver = { if (isTrack) coordinator.seekTo(0L) else coordinator.startOverAudio() },
            onInfo = if (inLibrary && ItemInfoTypes.supports(item.itemType)) ({ showInfo = true }) else null,
            onReport = if (inLibrary && !theirs) ({ showReportIssue = true }) else null,
            onStop = {
                coordinator.stopPlayback()
                onDismiss()
            },
            onSkins = onSkins,
        )
    }

    // for the players that show all of it themselves
    val whole: @Composable (List<TvPlayerAction>) -> PhonePlayer = { more ->
        val facts = rememberSoundFacts(item, api)
        PhonePlayer(
            item = item,
            lyrics = parsedLyrics,
            positionMs = pos,
            durationMs = dur,
            liked = liked,
            onLike = if (isTrack && !theirs) ({ scope.launch { likedState.toggle(songRef) } }) else null,
            sound = if (prefs.soundLine) soundLine(facts, straight ?: mixLabel(prefs).takeIf { isTrack && room == null }) else null,
            facts = facts,
            sleep = sleepLabel(coordinator, sleepSecondsLeft).takeIf { sleepSecondsLeft > 0 || coordinator.sleepAtEndOfItem },
            onSleep = { nextSleep(coordinator, sleepSecondsLeft) },
            speed = speedLabel,
            visual = visualizerTheme.takeIf { showVisualizer },
            onVisual = toggleVisualizer,
            onNextVisual = cycleTheme,
            casting = castConnected,
            onCast = onOpenCast.takeUnless { isTv },
            more = more,
            ways = ways,
            onDismiss = onDismiss,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF08090F))
            .neverLost(playPauseFocus, onTop)
            .staysIn()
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
        if (isTv) {
            var skins by remember { mutableStateOf(false) }
            TvSkinned(coordinator, api, prefs, item, pos, dur, playPauseFocus, skins, { skins = it }, { whole(moreActions({ showVolume = true }, null)) }) { stage ->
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
                    mixLabel = straight ?: mixLabel(prefs).takeIf { room == null },
                    sleepLabel = sleepLabel(coordinator, sleepSecondsLeft),
                    sleepActive = sleepSecondsLeft > 0 || coordinator.sleepAtEndOfItem,
                    showVisualizer = showVisualizer,
                    visualizerTheme = visualizerTheme,
                    onCycleTheme = cycleTheme,
                    playPauseFocus = playPauseFocus,
                    moreActions = moreActions({ showVolume = true }, { skins = true }),
                    stage = stage,
                    mine = !skins,
                )
            }
        } else {
            Part {
                PhoneNowPlaying(coordinator, api, prefs, whole(moreActions(null, null)))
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
    extras: LyricsTrackExtras = remember(trackId, lines) { LyricsTrackExtras() },
    /** the way to the lyrics' buttons when they're drawn somewhere else (the tv's player) */
    toolsElsewhere: androidx.compose.ui.focus.FocusRequester? = null,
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
    val ownTools = remember { androidx.compose.ui.focus.FocusRequester() }
    val toolsFocus = toolsElsewhere ?: ownTools
    Column(modifier = Modifier.fillMaxSize()) {
    if (toolsElsewhere == null) LyricsToolsRow(lines, trackId, api, extras, firstFocus = ownTools)
    var boxFocused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .then(
                if (isTv) {
                    Modifier
                        // under what's in it: a border went through the words of the hint that sits on it
                        .drawBehind {
                            val line = 2.dp.toPx()
                            if (boxFocused) {
                                drawRoundRect(
                                    SoulSyncColors.AccentLight,
                                    androidx.compose.ui.geometry.Offset(line / 2, line / 2),
                                    androidx.compose.ui.geometry.Size(size.width - line, size.height - line),
                                    androidx.compose.ui.geometry.CornerRadius(12.dp.toPx() - line / 2),
                                    androidx.compose.ui.graphics.drawscope.Stroke(line),
                                )
                            }
                        }
                        .onFocusChanged { f ->
                            boxFocused = f.isFocused
                            // stepped out past the first or last line: one stop again
                            if (!f.hasFocus && tvFocus.mode == LyricsTvFocus.Mode.PICKING) tvFocus.closed()
                        }
                        .onPreviewKeyEvent { ev ->
                            if (ev.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                // words without times have no line to go to
                                hasTimestamps && boxFocused && (ev.key == androidx.compose.ui.input.key.Key.DirectionCenter ||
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
                        .then(if (hasTimestamps) Modifier else Modifier.pages(listState))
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
            .fadesUpAndDown(listState, on = { tvFocus.mode == LyricsTvFocus.Mode.CLOSED })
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
    if (isTv && boxFocused && hasTimestamps) {
        Text(
            text = "OK to pick a line",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                // sits on the frame: with room for one line only it lay over the words
                .align(Alignment.BottomEnd)
                .offset(x = (-14).dp, y = 13.dp)
                .clip(CircleShape)
                .background(Color(0xFF14121C))
                .border(1.dp, SoulSyncColors.AccentLight, CircleShape)
                .padding(horizontal = 12.dp, vertical = 5.dp),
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
internal fun LyricTranslationSwitch(hidden: Boolean, onToggle: () -> Unit) {
    val lit = net.ssync.app.player.skins.LocalLit.current ?: SoulSyncColors.Accent
    val rest = if (hidden) Color.White.copy(alpha = 0.06f) else lit.copy(alpha = 0.18f)
    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, if (hidden) Color.White.copy(alpha = 0.10f) else lit.copy(alpha = 0.45f)),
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

/** a nine hour book is 9:08:25, not 548:25 */
internal fun formatTimeMs(ms: Long): String = net.ssync.player.ResumeRules.clock(ms)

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
