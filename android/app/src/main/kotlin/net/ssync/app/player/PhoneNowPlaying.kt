package net.ssync.app.player

import android.app.Activity
import android.content.ContextWrapper
import android.os.Build
import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import net.ssync.app.player.classic.ClassicPlayer
import net.ssync.app.player.classic.ClassicSong
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.desktop.DesktopPlayer
import net.ssync.app.player.desktop.DesktopWays
import net.ssync.app.player.pocket.PocketPlayer
import net.ssync.app.player.rack.RackPlayer
import net.ssync.app.player.skins.DARK_CARD
import net.ssync.app.player.skins.Held
import net.ssync.app.player.skins.LYING
import net.ssync.app.player.skins.LocalLit
import net.ssync.app.player.skins.SkinBackdrop
import net.ssync.app.player.skins.SkinClock
import net.ssync.app.player.skins.SkinGallery
import net.ssync.app.player.skins.SkinLook
import net.ssync.app.player.skins.SkinPicker
import net.ssync.app.player.skins.SkinScene
import net.ssync.app.player.skins.SkinSeek
import net.ssync.app.player.skins.SkinStage
import net.ssync.app.player.skins.rememberSkinClock
import net.ssync.app.player.skins.rememberSkinLook
import net.ssync.app.player.speakers.LocalSpeaker
import net.ssync.app.player.together.ListenTogether
import net.ssync.app.player.together.RoomText
import net.ssync.app.player.together.roomHere
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.AutoMix
import net.ssync.player.BarButton
import net.ssync.player.MusicQueue
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerBar
import net.ssync.player.WaveformBars
import net.ssync.player.skins.Skin
import net.ssync.player.skins.SkinShelf
import net.ssync.player.skins.SkinStore
import net.ssync.player.together.ListeningRoom

/** what the phone's player shows and does that isn't in the coordinator */
internal class PhonePlayer(
    val item: ActivePlayable,
    val lyrics: List<SyncedLyricLine>,
    val positionMs: Long,
    val durationMs: Long,
    val liked: Boolean,
    val onLike: (() -> Unit)?,
    /** "FLAC · 24-bit · 96 kHz", then what mixes the songs */
    val sound: String?,
    val facts: NowPlayingFacts,
    /** "14m" while a sleep timer runs */
    val sleep: String?,
    val onSleep: () -> Unit,
    val speed: String,
    val visual: DesktopVisualizerTheme?,
    val onVisual: () -> Unit,
    val onNextVisual: () -> Unit,
    val casting: Boolean,
    val onCast: (() -> Unit)?,
    val more: List<TvPlayerAction>,
    val ways: SongWays,
    val onDismiss: () -> Unit,
)

private const val LYRICS = 0
private const val STAGE = 1
private const val QUEUE = 2

/**
 * Now Playing on a phone: the skin in the middle, one row of five controls, and
 * a row of places to go. upright and sideways. everything rare is under More.
 */
@Composable
internal fun PhoneNowPlaying(coordinator: PlaybackCoordinator, api: PlayerApiClient, prefs: DeviceDisplayPrefs, p: PhonePlayer) {
    val own = remember(prefs.ownSkins) { SkinStore.read(prefs.ownSkins) }
    val gallery = remember(coordinator.homeApi) { SkinGallery(coordinator.homeApi.skins) }
    val skin = gallery.trying?.skin ?: SkinShelf.find(prefs.skin, own)
    val look = rememberSkinLook(skin, p.item.artworkUrl)
    val clock = rememberSkinClock(coordinator.isPlaying, rememberReducedMotion())
    val wave = rememberSongWave(p.item, api)
    val held = remember { Held() }
    val scope = rememberCoroutineScope()
    val pages = rememberPagerState(initialPage = STAGE, pageCount = { 3 })
    var picking by remember { mutableStateOf(false) }
    if (picking) {
        LaunchedEffect(gallery) { gallery.load() }
        DisposableEffect(gallery) { onDispose { gallery.keep() } }
    }
    var more by remember { mutableStateOf(false) }
    var buttons by remember { mutableStateOf(false) }
    if (buttons) PlayerBarSheet { buttons = false }
    var mixing by remember { mutableStateOf(false) }
    if (mixing) BetweenSongsSheet { mixing = false }
    var big by remember { mutableStateOf(false) }
    var lent by remember { mutableStateOf(false) }
    val context = LocalContext.current
    if (p.visual == null && !lent) big = false

    val place by rememberUpdatedState(if (p.durationMs > 0L) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else 0f)
    val scene = SkinScene(
        look = look,
        title = p.item.title,
        artist = MissingPlays.line(p.item).substringBefore(" · "),
        artworkUrl = p.item.artworkUrl,
        itemType = p.item.itemType,
        playing = coordinator.isPlaying,
        progress = { place },
        durationMs = p.durationMs,
        wave = wave,
        onSeek = { coordinator.seekTo((it * p.durationMs).toLong()) },
        onPlay = { want -> if (coordinator.isPlaying != want) coordinator.togglePlayPause() },
        onTap = p.onVisual,
    )
    val small: () -> Unit = {
        big = false
        // the classic player only borrowed them
        if (lent) p.onVisual()
        lent = false
    }
    val open: (Int) -> Unit = { page -> scope.launch { pages.animateScrollToPage(if (pages.currentPage == page) STAGE else page) } }
    BackHandler(picking || big || pages.currentPage != STAGE) {
        if (picking) picking = false else if (big) small() else open(STAGE)
    }

    BarsOf(dark = !look.light || big)
    BoxWithConstraints(Modifier.fillMaxSize().swipeDown(!picking, p.onDismiss)) {
        SkinBackdrop(look, p.item.artworkUrl, clock)
        val sideways = maxWidth > maxHeight * LYING
        // lying down it's the classic player, for whoever switched it on
        val classic = sideways && prefs.classic && !big
        if (classic) NoBars()
        val screen = PhoneScreen(coordinator, api, p, look, clock, scene, held, pages, open, onSkins = { picking = !picking }, onMore = { more = true }, onBig = { big = true }, onButtons = { buttons = true }, onMix = { mixing = true })
        when {
            big && p.visual != null -> BigVisual(p, coordinator.isPlaying, small)
            classic -> ClassicPlayer(
                coordinator,
                ClassicSong(
                    title = p.item.title, artist = scene.artist, positionMs = p.positionMs, durationMs = p.durationMs, kbps = p.facts.kbps, khz = p.facts.khz,
                    spoken = p.item.itemType in AUDIO_RESUMABLE,
                    onMore = { more = true },
                    onEqualizer = { p.more.firstOrNull { it.icon == Icons.Default.Equalizer }?.onClick?.invoke() },
                    onVisuals = { if (p.visual == null) { lent = true; p.onVisual() }; big = true },
                    onLeave = { PlayerDevicePrefs.update { it.copy(classic = false) }; say(context, "The classic player is off. Skins has it.") },
                    onClose = p.onDismiss,
                ),
                prefs.classicSkin, still = rememberReducedMotion(),
            ) { Panel(look) { QueuePage(coordinator, p.item) } }
            skin.stage in Skin.WHOLE -> Whole(screen, picking, skin, own, gallery, sideways, { p.onVisual(); lent = true; big = true }) { picking = false }
            sideways -> Sideways(screen, picking, skin, own, gallery) { picking = false }
            else -> Upright(screen, picking, skin, own, gallery, low = maxHeight < 620.dp) { picking = false }
        }
        // the players that are a skin of their own have no such row
        val row = !classic && skin.stage !in Skin.WHOLE
        if (more) PhoneMoreSheet(p, api, if (row) screen.notInTheRow(prefs) else emptyList(), screen.onButtons.takeIf { row }) { more = false }
    }
}

/**
 * the skin goes behind the clock and the battery, and they're readable on it:
 * white ones are gone on Paper. android 15 draws that way by itself, before
 * it the page is asked to, or a strip in one colour sits on top of the cover.
 * as it was when the player closes.
 */
@Composable
private fun BarsOf(dark: Boolean) {
    val view = LocalView.current
    val window = remember(view) { generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()?.window } ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, view)
        val top = bars.isAppearanceLightStatusBars
        val bottom = bars.isAppearanceLightNavigationBars
        val undo = if (Build.VERSION.SDK_INT < 35) behindTheBars(window) else null
        onDispose {
            bars.isAppearanceLightStatusBars = top
            bars.isAppearanceLightNavigationBars = bottom
            undo?.invoke()
        }
    }
    LaunchedEffect(window, dark) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = !dark
        bars.isAppearanceLightNavigationBars = !dark
    }
}

/** android 14 and older: the page under see-through bars. gives back what undoes it */
@Suppress("DEPRECATION")
private fun behindTheBars(window: Window): () -> Unit {
    val top = window.statusBarColor
    val bottom = window.navigationBarColor
    val guarded = Build.VERSION.SDK_INT >= 29 && window.isNavigationBarContrastEnforced
    WindowCompat.setDecorFitsSystemWindows(window, false)
    window.statusBarColor = android.graphics.Color.TRANSPARENT
    window.navigationBarColor = android.graphics.Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
    return {
        WindowCompat.setDecorFitsSystemWindows(window, true)   // nothing else in the app turns it off
        window.statusBarColor = top
        window.navigationBarColor = bottom
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = guarded
    }
}

/** the whole screen, no clock over it, while the classic player lies there */
@Composable
private fun NoBars() {
    val view = LocalView.current
    val window = remember(view) { generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()?.window } ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, view)
        val was = bars.systemBarsBehavior
        bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose {
            bars.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            bars.systemBarsBehavior = was
        }
    }
}

private fun say(context: android.content.Context, line: String) = android.widget.Toast.makeText(context.applicationContext, line, android.widget.Toast.LENGTH_SHORT).show()

/** the pieces every part of the page draws from */
private class PhoneScreen(
    val coordinator: PlaybackCoordinator,
    val api: PlayerApiClient,
    val p: PhonePlayer,
    val look: SkinLook,
    val clock: SkinClock,
    val scene: SkinScene,
    val held: Held,
    val pages: PagerState,
    val open: (Int) -> Unit,
    val onSkins: () -> Unit,
    val onMore: () -> Unit,
    val onBig: () -> Unit,
    val onButtons: () -> Unit,
    val onMix: () -> Unit,
) {
    fun visuals() {
        if (pages.currentPage != STAGE) {
            open(STAGE)
            if (p.visual == null) p.onVisual()
        } else {
            p.onVisual()
        }
    }

    fun skins() {
        if (pages.currentPage != STAGE) open(STAGE)
        // a visual covers the skin you came to change
        if (p.visual != null) p.onVisual()
        onSkins()
    }

    /** what the row would have had, for More. the visuals and the rest are in there anyway */
    fun notInTheRow(prefs: DeviceDisplayPrefs): List<TvPlayerAction> = (BarButton.entries - PlayerBar.read(prefs.playerBar).toSet()).mapNotNull { button ->
        when (button) {
            BarButton.LYRICS -> TvPlayerAction(button.icon, "Lyrics") { open(LYRICS) }
            BarButton.QUEUE -> TvPlayerAction(button.icon, "Queue", "What comes next") { open(QUEUE) }
            BarButton.SKINS -> TvPlayerAction(button.icon, "Skins", "How the player looks", onClick = ::skins)
            BarButton.MIX -> TvPlayerAction(button.icon, "Crossfade and AutoMix", mixLabel(prefs) ?: "Off", onClick = onMix).takeIf { p.item.itemType == "track" }
            else -> null
        }
    }
}

/** pulled down it closes, like a page you put away. lists on it scroll first */
@Composable
private fun Modifier.swipeDown(on: Boolean, close: () -> Unit): Modifier {
    val shift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(close)
    return this
        .graphicsLayer {
            translationY = shift.value
            val k = (shift.value / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
            scaleX = 1f - 0.08f * k
            scaleY = 1f - 0.08f * k
        }
        .draggable(
            rememberDraggableState { by -> scope.launch { shift.snapTo((shift.value + by).coerceAtLeast(0f)) } },
            Orientation.Vertical,
            enabled = on,
            onDragStopped = { speed -> if (shift.value > 420f || (speed > 1_800f && shift.value > 60f)) done() else shift.animateTo(0f, tween(220)) },
        )
}

@Composable
private fun Upright(s: PhoneScreen, picking: Boolean, skin: net.ssync.player.skins.Skin, own: List<net.ssync.player.skins.Skin>, gallery: SkinGallery, low: Boolean, onPicked: () -> Unit) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.weight(1f).widthIn(max = 620.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Part { TopRow(s, Modifier.padding(horizontal = 14.dp)) }
            Part { Middle(s, Modifier.weight(1f).padding(top = if (low) 4.dp else 10.dp)) }
        }
        AnimatedContent(
            picking,
            transitionSpec = { (fadeIn(tween(200)) + slideInVertically { it / 5 }).togetherWith(fadeOut(tween(140)) + slideOutVertically { it / 5 }) },
            label = "phonePicker",
        ) { skins ->
            if (skins) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Part { Sample(s, Modifier.widthIn(max = 620.dp).padding(horizontal = 24.dp)) }
                    SkinPicker(s.look, s.scene, skin, own, gallery, low = low, onDone = onPicked)
                }
            } else {
                Column(Modifier.navigationBarsPadding().widthIn(max = 620.dp).fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Part { PageDots(s) }
                    Spacer(Modifier.height(if (low) 6.dp else 14.dp))
                    Part { TitleRow(s) }
                    Spacer(Modifier.height(if (low) 2.dp else 8.dp))
                    Part { SeekPart(s) }
                    Spacer(Modifier.height(if (low) 4.dp else 12.dp))
                    Part { Transport(s, play = if (low) 60.dp else 74.dp) }
                    Spacer(Modifier.height(if (low) 6.dp else 16.dp))
                    Part { Dock(s) }
                    Spacer(Modifier.height(if (low) 4.dp else 10.dp))
                }
            }
        }
    }
}

/** a skin that is the whole player. while you pick another one it's still all there, only smaller */
@Composable
private fun Whole(s: PhoneScreen, picking: Boolean, skin: Skin, own: List<Skin>, gallery: SkinGallery, sideways: Boolean, onVisuals: () -> Unit, onPicked: () -> Unit) {
    val context = LocalContext.current
    val ways = DesktopWays(
        onSkins = s.onSkins,
        onVisuals = { if (s.p.visual == null) onVisuals() else s.onBig() },
        onLeave = { PlayerDevicePrefs.update { it.copy(skin = SkinShelf.DEFAULT.id) }; say(context, "Skins has it when you want it back") },
    )
    val still = rememberReducedMotion()
    val player: @Composable (Modifier) -> Unit = { m ->
        if (skin.stage == "pocket") PocketPlayer(s.coordinator, s.p, s.scene, ways, still, m, live = !picking)
        else if (skin.stage == "rack") RackPlayer(s.coordinator, s.p, s.scene, s.held, s.clock, ways, s.onMore, m, live = !picking) { Panel(s.look) { QueuePage(s.coordinator, s.p.item) } }
        else DesktopPlayer(s.coordinator, s.p, s.scene, s.held, s.clock, ways, m, live = !picking) { Panel(s.look) { QueuePage(s.coordinator, s.p.item) } } }
    if (!picking) {
        player(Modifier.fillMaxSize().displayCutoutPadding().statusBarsPadding().navigationBarsPadding())
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding()) {
        val whole = maxWidth to maxHeight
        if (sideways) Row(Modifier.fillMaxSize().displayCutoutPadding().navigationBarsPadding()) {
            Smaller(whole.first, whole.second, Modifier.weight(1f).fillMaxHeight(), player)
            SkinPicker(s.look, s.scene, skin, own, gallery, Modifier.weight(1f), low = true, onDone = onPicked)
        } else Column {
            Smaller(whole.first, whole.second, Modifier.weight(1f).fillMaxWidth(), player)
            SkinPicker(s.look, s.scene, skin, own, gallery, onDone = onPicked)
        }
    }
}

/** drawn as big as it is, and shown as big as there's room */
@Composable
private fun Smaller(width: Dp, height: Dp, modifier: Modifier, content: @Composable (Modifier) -> Unit) = BoxWithConstraints(modifier.padding(8.dp), contentAlignment = Alignment.Center) {
    val k = minOf(maxWidth / width, maxHeight / height)
    Box(Modifier.size(width * k, height * k), contentAlignment = Alignment.Center) {
        content(Modifier.requiredSize(width, height).graphicsLayer { scaleX = k; scaleY = k })
    }
}

/** the picture on one side, the controls on the other */
@Composable
private fun Sideways(s: PhoneScreen, picking: Boolean, skin: net.ssync.player.skins.Skin, own: List<net.ssync.player.skins.Skin>, gallery: SkinGallery, onPicked: () -> Unit) {
    Row(
        Modifier.fillMaxSize().displayCutoutPadding().statusBarsPadding().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Middle(s, Modifier.weight(1f).fillMaxHeight())
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            if (picking) {
                Part { Sample(s, Modifier.padding(horizontal = 8.dp)) }
                SkinPicker(s.look, s.scene, skin, own, gallery, Modifier.weight(1f, fill = false), low = true, onDone = onPicked)
            } else {
                Part { TopRow(s, Modifier) }
                Part { TitleRow(s) }
                Part { SeekPart(s) }
                Part { Transport(s, play = 58.dp) }
                Part { Dock(s) }
            }
        }
    }
}

@Composable
private fun TopRow(s: PhoneScreen, modifier: Modifier) {
    val page = s.pages.currentPage
    Row(modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Icons.Default.KeyboardArrowDown, "Close", s.look.ink, 28.dp, onClick = s.p.onDismiss)
        val room = roomHere()
        val speaker = LocalSpeaker.current?.takeIf { it.ready }
        room?.takeIf { page != LYRICS && page != QUEUE }?.let {
            TogetherLine(it, s.look, Modifier.weight(1f))
        } ?: Text(
            when (page) {
                LYRICS -> "Lyrics"
                QUEUE -> QueueText.upNext(QueueText.after(s.coordinator.queue, s.p.item))
                else -> speaker?.let { "Playing on ${it.speaker.title}" } ?: if (s.p.item.streamUrl.startsWith("file://")) "Playing from this phone" else "Now playing"
            },
            color = s.look.soft,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        if (s.p.onCast != null) {
            val away = s.p.casting || speaker != null
            RoundButton(if (speaker != null) Icons.Default.Speaker else if (away) Icons.Default.CastConnected else Icons.Default.Cast, "Play somewhere else", if (away) s.look.bright else s.look.ink, 22.dp, onClick = s.p.onCast)
        } else {
            Spacer(Modifier.size(46.dp))
        }
    }
}

/** who's listening along, and the way into the room */
@Composable
private fun TogetherLine(room: ListeningRoom, look: SkinLook, modifier: Modifier) = Box(modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(look.bright.copy(alpha = 0.18f))
            .clickable(onClickLabel = "Open the listening party") { ListenTogether.open = true }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Default.Groups, null, tint = look.bright, modifier = Modifier.size(17.dp))
        Text(RoomText.line(room), color = look.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (room.party.steers && room.suggestions.isNotEmpty()) {
            Text("${room.suggestions.size} new", color = look.bright, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/** lyrics, the skin, the queue: side by side, a swipe apart */
@Composable
private fun Middle(s: PhoneScreen, modifier: Modifier) {
    HorizontalPager(s.pages, modifier.fillMaxWidth(), beyondViewportPageCount = 1) { page ->
        when (page) {
            LYRICS -> Panel(s.look) {
                SyncedLyricsView(
                    lines = s.p.lyrics,
                    positionMs = s.p.positionMs,
                    isTv = false,
                    onSeek = { s.coordinator.seekTo(it) },
                    trackId = s.p.item.itemId.takeIf { s.p.item.itemType == "track" && s.p.item.inLibrary },
                    api = s.api,
                    playing = s.coordinator.isPlaying,
                )
            }
            QUEUE -> Panel(s.look) { QueuePage(s.coordinator, s.p.item) }
            else -> Box(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
                val visual = s.p.visual
                AnimatedContent(visual != null, transitionSpec = { fadeIn(tween(260)).togetherWith(fadeOut(tween(180))) }, label = "phoneVisual") { on ->
                    if (on && visual != null) {
                        DesktopSoulSyncVisualizer(
                            artworkUrl = s.p.item.artworkUrl,
                            theme = visual,
                            isPlaying = s.coordinator.isPlaying,
                            onCycleTheme = s.p.onNextVisual,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = "Whole screen", onClick = s.onBig),
                        )
                    } else {
                        SkinStage(s.scene, s.clock, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

/** the lyrics and the queue are white on dark. a light skin gets them on a dark card, not white on white */
@Composable
private fun Panel(look: SkinLook, content: @Composable () -> Unit) {
    val card = if (!look.light) Modifier.padding(horizontal = 14.dp) else {
        Modifier.padding(horizontal = 14.dp).clip(RoundedCornerShape(22.dp)).background(DARK_CARD.copy(alpha = 0.94f)).padding(horizontal = 6.dp)
    }
    CompositionLocalProvider(LocalLit provides look.lit) {
        Box(Modifier.fillMaxSize().then(card)) { content() }
    }
}

@Composable
private fun PageDots(s: PhoneScreen) = Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    repeat(3) { i ->
        val on = s.pages.currentPage == i
        Box(Modifier.size(width = if (on) 18.dp else 6.dp, height = 5.dp).clip(CircleShape).background(if (on) s.look.accent else s.look.faint))
    }
}

/** the name and the seek bar stay while a skin is picked: they're part of it */
@Composable
private fun Sample(s: PhoneScreen, modifier: Modifier) = Column(modifier.fillMaxWidth().padding(bottom = 8.dp)) {
    SongName(s, 21.sp)
    SkinSeek(s.scene, s.held)
}

@Composable
private fun SongName(s: PhoneScreen, size: TextUnit, modifier: Modifier = Modifier) = Text(
    s.p.item.title,
    color = s.look.ink,
    fontFamily = s.look.font,
    fontSize = size,
    fontWeight = s.look.weight,
    maxLines = 1,
    modifier = modifier.basicMarquee(iterations = 3, initialDelayMillis = 2_500),
)

/** the name leads to the album, the artist to theirs. no ripple: they're words */
private fun Modifier.leadsTo(label: String, go: (() -> Unit)?): Modifier =
    if (go == null) this else clickable(interactionSource = null, indication = null, onClickLabel = label, onClick = go)

@Composable
private fun TitleRow(s: PhoneScreen) {
    // the big letters are the title already
    val quiet = s.look.skin.stage == "type" && s.pages.currentPage == STAGE && s.p.visual == null
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SongName(s, if (quiet) 16.sp else 23.sp, Modifier.leadsTo("Go to album", s.p.ways.album))
            if (s.p.item.subtitle.isNotBlank()) {
                Text(MissingPlays.line(s.p.item), color = s.look.soft, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.leadsTo("Go to artist", s.p.ways.artist))
            }
        }
        if (s.p.onLike != null) {
            Spacer(Modifier.width(8.dp))
            RoundButton(
                if (s.p.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                if (s.p.liked) "Unlike" else "Like",
                if (s.p.liked) Color(0xFFF43F5E) else s.look.ink,
                26.dp,
                onClick = s.p.onLike,
            )
        }
    }
}

@Composable
private fun SeekPart(s: PhoneScreen) = Column(Modifier.fillMaxWidth()) {
    // the chip has light words
    Box(if (s.look.light) Modifier.clip(CircleShape).background(Color(0xFF23252D)) else Modifier) { AudioResumedChip(s.coordinator) }
    SkinSeek(s.scene, s.held)
    val at = s.held.at?.let { (it * s.p.durationMs).toLong() } ?: s.p.positionMs
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Clock(formatTimeMs(at), if (s.held.at != null) s.look.ink else s.look.soft, s.held.at != null)
        Row(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            s.p.sound?.let { Note(it, s.look, Modifier.weight(1f, fill = false)) }
            s.p.sleep?.let { Note("Sleep $it", s.look, Modifier.clickable(onClickLabel = "Change the sleep timer", onClick = s.p.onSleep)) }
        }
        Clock(if (s.p.durationMs > 0L) "-${formatTimeMs((s.p.durationMs - at).coerceAtLeast(0L))}" else "--:--", s.look.soft, false)
    }
}

@Composable
private fun Clock(text: String, color: Color, held: Boolean) =
    Text(text, color = color, fontSize = if (held) 14.sp else 12.sp, fontWeight = if (held) FontWeight.Bold else FontWeight.Medium, maxLines = 1)

@Composable
private fun Note(text: String, look: SkinLook, modifier: Modifier = Modifier) = Text(
    text,
    color = look.soft,
    fontSize = 10.5.sp,
    fontWeight = FontWeight.SemiBold,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    modifier = Modifier.clip(CircleShape).background(look.hair).then(modifier).padding(horizontal = 10.dp, vertical = 4.dp),
)

@Composable
private fun Transport(s: PhoneScreen, play: Dp) {
    val c = s.coordinator
    // a book or a podcast isn't shuffled: it's started over, and played faster
    val spoken = s.p.item.itemType in AUDIO_RESUMABLE
    // the room has one order for everyone. a tap says so
    val order = Modifier.alpha(if (roomHere() == null) 1f else 0.35f)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        if (spoken) {
            RoundButton(Icons.Default.Replay, "Start over", s.look.soft, 24.dp) { c.startOverAudio() }
        } else {
            Switch(Icons.Default.Shuffle, "Shuffle", c.shuffleEnabled, s.look, order) { c.toggleShuffle() }
        }
        RoundButton(Icons.Default.SkipPrevious, "Previous", s.look.ink, 38.dp, box = 58.dp) { c.skipPrevious() }
        PlayButton(c.isPlaying, s.look, play) { c.togglePlayPause() }
        RoundButton(Icons.Default.SkipNext, "Next", s.look.ink, 38.dp, box = 58.dp) { c.skipNext() }
        if (spoken) {
            Box(Modifier.size(46.dp).clip(CircleShape).clickable(onClickLabel = "Speed", role = Role.Button) { c.cycleSpeed() }, contentAlignment = Alignment.Center) {
                Text(s.p.speed, color = if (c.playbackSpeed != 1f) s.look.bright else s.look.soft, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            val mode = c.repeatMode
            Switch(
                if (mode == androidx.media3.common.Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                "Repeat", mode != androidx.media3.common.Player.REPEAT_MODE_OFF, s.look, order,
            ) { c.cycleRepeatMode() }
        }
    }
}

@Composable
private fun PlayButton(playing: Boolean, look: SkinLook, size: Dp, onClick: () -> Unit) = Box(
    Modifier
        .size(size)
        .shadow(14.dp, CircleShape, spotColor = look.accent)
        .clip(CircleShape)
        .background(look.ink)
        .clickable(onClickLabel = if (playing) "Pause" else "Play", role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) {
    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", tint = look.onInk, modifier = Modifier.size(size * 0.54f))
}

@Composable
internal fun RoundButton(icon: ImageVector, label: String, tint: Color, size: Dp, box: Dp = 46.dp, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.size(box).clip(CircleShape).clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(icon, label, tint = tint, modifier = Modifier.size(size)) }

/** on is the accent and a dot under it: colour alone doesn't tell everyone */
@Composable
private fun Switch(icon: ImageVector, label: String, on: Boolean, look: SkinLook, modifier: Modifier, onClick: () -> Unit) = Box(modifier, contentAlignment = Alignment.Center) {
    RoundButton(icon, label, if (on) look.bright else look.soft, 23.dp, modifier = Modifier.semantics { stateDescription = if (on) "On" else "Off" }, onClick = onClick)
    if (on) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(4.dp).clip(CircleShape).background(look.bright))
}

/** the ones you picked, and More. held down, any of them leads to the picking */
@Composable
private fun Dock(s: PhoneScreen) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    val bar = PlayerBar.read(prefs.playerBar)
    val dj by MusicQueue.dj.collectAsState()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (bar.size > 1) Arrangement.SpaceBetween else Arrangement.SpaceEvenly) {
        // six on a narrow phone: each has its share, and none pushes another out
        val each = if (bar.size < PlayerBar.MOST) Modifier else Modifier.weight(1f)
        for (button in bar) DockSlot(s, button, mixes = prefs.autoMix != AutoMix.OFF, picks = dj.mode != null, each)
        DockButton(Icons.Default.MoreHoriz, "More", false, s.look, s.onButtons, each, onClick = s.onMore)
    }
}

@Composable
private fun DockSlot(s: PhoneScreen, button: BarButton, mixes: Boolean, picks: Boolean, modifier: Modifier) {
    val page = s.pages.currentPage
    val context = LocalContext.current
    // a radio from a podcast, a song without an album: it's shown, and says so
    val action = s.p.more.firstOrNull { it.button == button }
    val on = when (button) {
        BarButton.LYRICS -> page == LYRICS
        BarButton.QUEUE -> page == QUEUE
        BarButton.VISUALS -> page == STAGE && s.p.visual != null
        BarButton.DJ -> picks
        BarButton.MIX -> mixes
        BarButton.SLEEP -> s.p.sleep != null
        BarButton.TOGETHER -> roomHere() != null
        else -> false
    }
    val does: (() -> Unit)? = when (button) {
        BarButton.LYRICS -> ({ s.open(LYRICS) })
        BarButton.QUEUE -> ({ s.open(QUEUE) })
        BarButton.VISUALS -> s::visuals
        BarButton.SKINS -> s::skins
        BarButton.MIX -> s.onMix.takeIf { s.p.item.itemType == "track" }
        else -> action?.onClick
    }
    DockButton(button.icon, button.word, on, s.look, s.onButtons, modifier, faded = does == null) { does?.invoke() ?: say(context, "Not for this one") }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DockButton(icon: ImageVector, label: String, on: Boolean, look: SkinLook, onHold: () -> Unit, modifier: Modifier, faded: Boolean = false, onClick: () -> Unit) = Column(
    modifier
        .alpha(if (faded) 0.4f else 1f)
        .clip(RoundedCornerShape(14.dp))
        .combinedClickable(interactionSource = null, indication = LocalIndication.current, role = Role.Button, onLongClickLabel = "Choose the buttons", onLongClick = onHold, onClick = onClick)
        .widthIn(min = 48.dp)
        .padding(horizontal = 1.dp, vertical = 7.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(3.dp),
) {
    // the one you're on is lit from behind. in the cover's colour alone it could be the darkest of the five
    Box(Modifier.size(width = 46.dp, height = 26.dp).clip(CircleShape).background(if (on) look.accent.copy(alpha = 0.38f) else Color.Transparent), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (on) look.ink else look.soft, modifier = Modifier.size(21.dp))
    }
    Text(label, color = if (on) look.ink else look.soft, fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
}

/** the visual on the whole screen, with the song in a corner. a tap goes back */
@Composable
internal fun BigVisual(p: PhonePlayer, playing: Boolean, onBack: () -> Unit) {
    val theme = p.visual ?: return
    var words by remember(p.item.itemId) { mutableStateOf(true) }
    LaunchedEffect(p.item.itemId) {
        delay(5_000L)
        words = false
    }
    Box(Modifier.fillMaxSize().clickable(onClickLabel = "Back to the player", onClick = onBack)) {
        DesktopSoulSyncVisualizer(p.item.artworkUrl, theme, playing, p.onNextVisual, Modifier.fillMaxSize().navigationBarsPadding())
        androidx.compose.animation.AnimatedVisibility(words, enter = fadeIn(), exit = fadeOut(tween(900)), modifier = Modifier.align(Alignment.BottomStart)) {
            Column(Modifier.navigationBarsPadding().padding(start = 24.dp, end = 150.dp, bottom = 24.dp)) {
                Text(p.item.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(MissingPlays.line(p.item), color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** the rare things, in words. the song on top, with its download */
@Composable
private fun PhoneMoreSheet(p: PhonePlayer, api: PlayerApiClient, first: List<TvPlayerAction>, onButtons: (() -> Unit)?, onDismiss: () -> Unit) {
    val rows = first + p.more + listOfNotNull(onButtons?.let { TvPlayerAction(Icons.Default.Tune, "Choose the buttons", "What stands in the row under the song", onClick = it) })
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SoulSyncArtwork(net.ssync.player.PlayerArtwork.full(p.item.artworkUrl), null, Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)), fallbackIcon = audioFallbackIcon(p.item.itemType))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(p.item.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(MissingPlays.line(p.item), color = SoulSyncColors.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (p.item.inLibrary) {
                OfflineDownloadButton(
                    api = api,
                    itemType = p.item.itemType,
                    itemId = p.item.itemId,
                    title = p.item.title,
                    subtitle = p.item.subtitle,
                    artworkUrl = p.item.artworkUrl,
                    streamUrl = if (p.item.streamUrl.startsWith("file://")) api.streamUrl(p.item.itemType, p.item.itemId) else p.item.streamUrl,
                    isVideo = false,
                    parentId = p.item.parentId,
                    compact = true,
                )
            }
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.padding(horizontal = 12.dp).padding(bottom = 20.dp)) {
            items(rows.size) { i ->
                val a = rows[i]
                ContextMenuRow(icon = a.icon, label = a.label, detail = a.detail) {
                    if (!a.keepOpen) onDismiss()
                    a.onClick()
                }
            }
        }
    }
}

/** what you're hearing: "FLAC · 24-bit · 96 kHz", or the smaller size it's sent in, and what goes between the songs */
@Composable
internal fun rememberSoundFacts(item: ActivePlayable, api: PlayerApiClient): NowPlayingFacts {
    var facts by remember(item.itemType, item.itemId) { mutableStateOf(NowPlayingFacts()) }
    LaunchedEffect(item.itemType, item.itemId) {
        if (item.itemType != "track" || !item.inLibrary) return@LaunchedEffect
        val client = net.ssync.player.ItemInfoApiClient(api.baseUrl, api.pinnedAuthenticatedClient)
        (client.fetch("track", item.itemId) as? net.ssync.player.MusicApiResult.Success)?.let { facts = NowPlayingFacts.from(it.data) }
    }
    val sizes by net.ssync.player.SongSizes.open.collectAsState()
    return facts.sentIn(sizes[net.ssync.network.VisitPaths.itemKey(item.itemType, item.itemId, item.streamUrl)] ?: 0)
}

internal fun soundLine(heard: NowPlayingFacts, mix: String?): String? = listOfNotNull(heard.quality, mix).joinToString("  ·  ").ifBlank { null }

/** how loud the song is along its length. one the server hasn't listened to yet is asked for again a little later */
@Composable
internal fun rememberSongWave(item: ActivePlayable, api: PlayerApiClient, bars: Int = 72): List<Float> {
    var wave by remember(item.itemType, item.itemId) { mutableStateOf<List<Float>>(emptyList()) }
    LaunchedEffect(item.itemType, item.itemId, api) {
        if (item.itemType != "track" || !item.inLibrary) return@LaunchedEffect
        for (wait in listOf(0L, 8_000L, 12_000L, 40_000L)) {
            if (wait > 0) delay(wait)
            val found = runCatching { api.fetchTrackWaveform(item.itemId) }.getOrNull()?.let { WaveformBars.fromLevels(it, bars) }
            if (found != null) {
                wave = found
                return@LaunchedEffect
            }
        }
    }
    return wave
}
