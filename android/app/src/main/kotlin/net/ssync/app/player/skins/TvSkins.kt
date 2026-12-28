package net.ssync.app.player.skins

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.app.player.ActivePlayable
import net.ssync.app.player.BigVisual
import net.ssync.app.player.DeviceDisplayPrefs
import net.ssync.app.player.MissingPlays
import net.ssync.app.player.PhonePlayer
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.PlayerDevicePrefs
import net.ssync.app.player.QueueText
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.app.player.TvQueueList
import net.ssync.app.player.TvQueuePanel
import net.ssync.app.player.TvQueueState
import net.ssync.app.player.TvSidePanel
import net.ssync.app.player.desktop.DesktopPlayer
import net.ssync.app.player.desktop.DesktopWays
import net.ssync.app.player.pocket.PocketPlayer
import net.ssync.app.player.rack.RackPlayer
import net.ssync.app.player.rememberReducedMotion
import net.ssync.app.player.rememberSongWave
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.PlayerApiClient
import net.ssync.player.skins.SharedSkin
import net.ssync.player.skins.Skin
import net.ssync.player.skins.SkinShelf
import net.ssync.player.skins.SkinStore

/** what stands where a tv has the cover, in a skin with a picture of its own */
internal class TvStage(val scene: SkinScene, val clock: SkinClock)

/**
 * a tv's player in the skin you picked: the page it always had with the skin's
 * own picture and light, or a skin that is the whole player. they're picked from
 * a row at the bottom, and the player wears whichever the remote is on.
 */
@Composable
internal fun TvSkinned(
    c: PlaybackCoordinator, api: PlayerApiClient, prefs: DeviceDisplayPrefs, item: ActivePlayable, positionMs: Long, durationMs: Long,
    play: FocusRequester, picking: Boolean, onPicking: (Boolean) -> Unit, player: @Composable () -> PhonePlayer, usual: @Composable (TvStage?) -> Unit,
) {
    val own = remember(prefs.ownSkins) { SkinStore.read(prefs.ownSkins) }
    val gallery = remember(c.homeApi) { SkinGallery(c.homeApi.skins) }
    // the one the remote is on
    var on by remember { mutableStateOf<Skin?>(null) }
    // it was kept: on until the settings say so too, or the old one flashes up in between
    var kept by remember { mutableStateOf(false) }
    LaunchedEffect(kept, prefs.skin) {
        if (kept && on?.id.let { it == null || it == prefs.skin }) { on = null; kept = false }
    }
    val skin = gallery.trying?.skin ?: on ?: SkinShelf.find(prefs.skin, own)
    val place by rememberUpdatedState(if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f)
    val plain = skin.id == SkinShelf.DEFAULT.id
    val whole = skin.stage in Skin.WHOLE
    val look = rememberSkinLook(skin, item.artworkUrl)
    val wave = if (plain && !picking) emptyList() else rememberSongWave(item, api)
    // only a skin that is the whole player is held in the hand: on the page the remote has its own keys
    val scene = SkinScene(
        look = look, title = item.title, artist = MissingPlays.line(item).substringBefore(" · "), artworkUrl = item.artworkUrl, itemType = item.itemType,
        playing = c.isPlaying, progress = { place }, durationMs = durationMs, wave = wave, onSeek = { to -> c.seekTo((to * durationMs).toLong()) },
        onPlay = { want -> if (c.isPlaying != want) c.togglePlayPause() }, touch = whole,
    )
    val still = rememberReducedMotion()
    // the player steps back while you go along the skins: all of it can be seen, and the row lies on nothing
    val back = animateFloatAsState(if (picking) 1f else 0f, if (still) snap() else tween(280), label = "skins")
    Box(Modifier.fillMaxSize().drawBehind { if (back.value > 0f) drawRect(NIGHT) }) {
        Box(Modifier.fillMaxSize().stepsBack(back)) {
            val clock = if (plain) null else rememberSkinClock(c.isPlaying, still)
            // the page's words are white: a skin of paper has the cover's own dark behind it
            if (clock == null || look.light && !whole) TvBlur(item.artworkUrl) else SkinBackdrop(look, item.artworkUrl, clock)
            if (whole && clock != null) TvWhole(c, player(), scene, clock, play, live = !picking) { onPicking(true) }
            // one place for all the others, so the page stays while you go along the skins
            else usual(clock?.let { TvStage(scene, it) })
        }
        if (picking) {
            LaunchedEffect(gallery) { gallery.load() }
            fun done(keep: Boolean) {
                if (keep) kept = true else on = null
                if (!keep) gallery.trying = null else if (gallery.trying != null) gallery.keep() else on?.let(::put)
                onPicking(false)
            }
            TvSkinRow(scene, skin, own, gallery, { s, shared -> kept = false; gallery.trying = shared; on = s.takeIf { shared == null } }, { kept = true }, ::done)
        }
    }
    // the row is gone: the remote is back on the player
    var was by remember { mutableStateOf(false) }
    LaunchedEffect(picking) {
        if (was && !picking) {
            repeat(3) { withFrameNanos { } }
            runCatching { play.requestFocus() }
        }
        was = picking
    }
}

/** half as big, at the top in the middle, with round corners */
private fun Modifier.stepsBack(by: State<Float>): Modifier = graphicsLayer {
    val s = 1f - by.value * 0.5f
    scaleX = s
    scaleY = s
    transformOrigin = TransformOrigin(0.5f, 0f)
    translationY = by.value * 18.dp.toPx()
    clip = by.value > 0f
    shape = RoundedCornerShape(28.dp)
}.drawWithContent {
    drawContent()
    if (by.value > 0f) drawRoundRect(Color.White.copy(alpha = 0.22f * by.value), cornerRadius = CornerRadius(28.dp.toPx()), style = Stroke(3.dp.toPx()))
}

/** a skin's picture where a tv has the cover. a light skin can't go behind the white words, so its paper is the sheet the picture lies on */
@Composable
internal fun TvPicture(stage: TvStage, modifier: Modifier) {
    val look = stage.scene.look
    if (!look.light) return SkinStage(stage.scene, stage.clock, modifier)
    val sheet = RoundedCornerShape(20.dp)
    Box(modifier.shadow(40.dp, sheet, spotColor = Color.Black).clip(sheet)) {
        SkinBackdrop(look, stage.scene.artworkUrl, stage.clock, underBars = false)
        SkinStage(stage.scene, stage.clock, Modifier.fillMaxSize().padding(26.dp))
    }
}

/** the cover, far out of focus (180 px is plenty for a blur), and the night over it */
@Composable
private fun TvBlur(url: String?) {
    SoulSyncArtwork(
        url = net.ssync.player.PlayerArtwork.full(url), contentDescription = null, maxPx = 180,
        // zoomed past the edges, so a cover's own frame never shows as bands
        modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f }.blur(64.dp),
    )
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.0f to Color(0xA80A0C16), 0.45f to Color(0xCC090B14), 1.0f to Color(0xFA07080E))))
}

/** a skin that is the whole player, as big as a sofa needs it */
@Composable
private fun BoxScope.TvWhole(c: PlaybackCoordinator, p: PhonePlayer, scene: SkinScene, clock: SkinClock, play: FocusRequester, live: Boolean, onSkins: () -> Unit) {
    val still = rememberReducedMotion()
    val held = remember { Held() }
    var more by remember { mutableStateOf(false) }
    var big by remember { mutableStateOf(false) }
    val queue = remember { TvQueueState(LazyListState()) }
    val upcoming = QueueText.after(c.queue, p.item)
    val toPlayer: () -> Unit = { runCatching { play.requestFocus() } }
    val ways = DesktopWays(
        onSkins = onSkins,
        onVisuals = { if (p.visual == null) p.onVisual(); big = true },
        onLeave = { PlayerDevicePrefs.update { it.copy(skin = SkinShelf.DEFAULT.id) } },
    )
    val next: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().padding(10.dp)) {
            if (upcoming.isEmpty()) Text("Nothing comes after this one", color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp)
            else TvQueueList(queue, upcoming, c.queueEditable, { c.playFromQueue(it.row) }, toPlayer)
        }
    }
    CompositionLocalProvider(LocalPlayKey provides play) {
        Box(Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 20.dp)) {
            when (scene.look.skin.stage) {
                "pocket" -> Bigger(1.2f) { PocketPlayer(c, p, scene, ways, still, live = live) }
                "rack" -> Bigger(1.3f) { RackPlayer(c, p, scene, held, clock, ways, { more = true }, live = live, queue = next) }
                else -> DesktopPlayer(c, p, scene, held, clock, ways, live = live, queue = next)
            }
        }
    }
    TvSidePanel(
        visible = more, title = "More", subtitle = p.item.title, actions = p.more,
        onBack = { more = false; toPlayer() },
        onPick = { a -> if (!a.keepOpen) { more = false; toPlayer() }; a.onClick() },
    )
    TvQueuePanel(queue, c, upcoming, toPlayer)
    if (big) Box(Modifier.fillMaxSize().background(Color.Black).takesRemote()) {
        val close = { big = false; toPlayer() }
        BackHandler(onBack = close)
        BigVisual(p, c.isPlaying, close)
    }
}

@Composable
private fun Bigger(by: Float, content: @Composable () -> Unit) {
    val now = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(now.density * by, now.fontScale), content = content)
}

private val NIGHT = Color(0xFF08090F)

/** every skin, small, along the bottom. OK keeps the one the remote is on, Back leaves it as it was */
@Composable
private fun BoxScope.TvSkinRow(scene: SkinScene, on: Skin, own: List<Skin>, gallery: SkinGallery, onLook: (Skin, SharedSkin?) -> Unit, onKept: () -> Unit, onDone: (Boolean) -> Unit) {
    var changing by remember { mutableStateOf(false) }
    BackHandler { if (changing) changing = false else onDone(false) }
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 22.dp).takesRemote()) {
        Row(Modifier.fillMaxWidth().marked(RING).padding(horizontal = 56.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (changing) "Change ${on.name}" else "Skins", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(if (changing) "Back when it's right" else "OK keeps it, Back leaves it as it was", Modifier.weight(1f).padding(start = 14.dp), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1)
            TvWord(if (changing) "All skins" else "Change this one") {
                // what's changed is yours, so it's kept first. from then on the player wears the one that's kept
                if (!changing) {
                    if (gallery.trying != null) gallery.keep() else put(on)
                    onKept()
                }
                changing = !changing
            }
        }
        // its lines start where the heading does
        if (changing) Box(Modifier.marked(RING).padding(horizontal = 36.dp)) { SkinEditor(on, own, low = true, high = 184.dp) }
        else TvSkinCards(scene, on, own, gallery, onLook) { onDone(true) }
    }
}

private val RING: androidx.compose.ui.graphics.drawscope.DrawScope.(androidx.compose.ui.geometry.Rect) -> Unit = { r ->
    val d = 1.dp.toPx()
    drawRoundRect(Color.White, Offset(r.left - 3 * d, r.top - 3 * d), Size(r.width + 6 * d, r.height + 6 * d), CornerRadius(22 * d, 22 * d), Stroke(2.5f * d))
}

@Composable
private fun TvWord(label: String, onClick: () -> Unit) = Box(
    Modifier.height(36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
    contentAlignment = Alignment.Center,
) { Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }

@Composable
private fun TvSkinCards(scene: SkinScene, on: Skin, own: List<Skin>, gallery: SkinGallery, onLook: (Skin, SharedSkin?) -> Unit, onKeep: () -> Unit) {
    val others = gallery.offered(own)
    val all = own + others.map { it.skin } + SkinShelf.ALL
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (all.indexOfFirst { it.id == on.id } - 2).coerceAtLeast(0))
    val first = remember { on.id }
    val start = remember { FocusRequester() }
    var at by remember { mutableStateOf<Skin?>(null) }
    // going fast, only the one you stop at is put on
    LaunchedEffect(at) {
        val skin = at ?: return@LaunchedEffect
        delay(160)
        onLook(skin, others.firstOrNull { it.skin.id == skin.id })
    }
    // the row gives its first card the remote by itself, two before the one you wear
    LaunchedEffect(Unit) {
        repeat(8) {
            withFrameNanos { }
            if (at?.id != first) runCatching { start.requestFocus() }
        }
    }
    LazyRow(state = list, contentPadding = PaddingValues(horizontal = 56.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        items(all, key = { it.id }) { skin ->
            val from = others.firstOrNull { it.skin.id == skin.id }
            Column(Modifier.width(128.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TvSkinCard(skin, scene, skin.id == on.id, (if (skin.id == first) Modifier.focusRequester(start) else Modifier).onFocusChanged { if (it.isFocused) at = skin }, onKeep)
                Spacer(Modifier.height(8.dp))
                Text(skin.name, color = if (skin.id == on.id) Color.White else Color.White.copy(alpha = 0.65f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (from != null && !from.yours) Text("from ${skin.by}", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun TvSkinCard(skin: Skin, scene: SkinScene, on: Boolean, modifier: Modifier, onKeep: () -> Unit) {
    val mini = remember(skin, scene.look) { scene.look.of(skin) }
    val still = remember { SkinClock() }
    val small = SkinScene(
        look = mini, title = scene.title, artist = scene.artist, artworkUrl = scene.artworkUrl, itemType = scene.itemType,
        playing = false, progress = { 0.38f }, durationMs = scene.durationMs, wave = scene.wave, live = false,
    )
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.fillMaxWidth().height(112.dp).tvArtFocus(shape).clip(shape).border(1.dp, Color.White.copy(alpha = if (on) 0.7f else 0.14f), shape).semantics { selected = on }
            .clickable(role = Role.Button, onClickLabel = "Use ${skin.name}", onClick = onKeep),
    ) {
        SkinBackdrop(mini, scene.artworkUrl, null)
        SkinStage(small, still, Modifier.fillMaxSize().padding(8.dp))
    }
}
