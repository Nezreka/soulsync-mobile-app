package net.ssync.app.player.pocket

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import net.ssync.app.player.AudioQueueEdit
import net.ssync.app.player.LocalSoulSyncImageLoader
import net.ssync.app.player.PhonePlayer
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.app.player.desktop.OldDots
import net.ssync.app.player.desktop.OldGlass
import net.ssync.app.player.desktop.rememberOldCover
import net.ssync.app.player.desktop.rememberOldFont
import net.ssync.app.player.skins.SkinLook
import net.ssync.app.player.skins.SkinScene
import net.ssync.player.desktop.OldColours
import net.ssync.player.desktop.OldShow
import net.ssync.player.desktop.OldText
import net.ssync.player.pocket.PocketPage
import net.ssync.player.pocket.PocketRow

/** the glass: its colours, its letters, and how high a line is. [dots]: one of two colours and few dots, or a colour one */
@Immutable
internal class PocketLook(look: SkinLook, val dots: Boolean, val font: FontFamily) {
    val paper = look.part("paper", "#FFFFFF")
    val ink = look.on(paper, look.part("ink", "#111317"))
    val bar = if (dots) ink else look.part("bar", "#2F7FE0")
    val barInk = if (dots) paper else if (bar.luminance() < 0.36f) Color.White else look.on(bar, Color.White)
    val soft = lerp(ink, paper, if (dots) 0f else 0.42f)
    val ends = ink.toArgb() to paper.toArgb()
    val text: TextUnit = if (dots) 16.sp else 15.sp
    val pad: Dp = if (dots) 3.dp else 10.dp
}

internal val LocalPocket = staticCompositionLocalOf<PocketLook> { error("no pocket player here") }

@Composable
private fun Line(text: String, modifier: Modifier = Modifier, bold: Boolean = false, color: Color = LocalPocket.current.ink, align: TextAlign = TextAlign.Start, runs: Boolean = false, lines: Int = 1, small: Boolean = false) {
    val look = LocalPocket.current
    BasicText(
        text, if (runs) modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1_200, velocity = 34.dp) else modifier,
        TextStyle(
            color = color, fontSize = if (small && !look.dots) 12.sp else look.text, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, fontFamily = look.font, textAlign = align,
            lineHeight = if (look.dots) 16.sp else TextUnit.Unspecified, platformStyle = PlatformTextStyle(includeFontPadding = false),
        ),
        overflow = TextOverflow.Ellipsis, softWrap = lines > 1, maxLines = lines,
    )
}

@Composable
internal fun PocketGlass(hands: PocketHands, c: PlaybackCoordinator, scene: SkinScene, dots: Boolean, locked: Boolean, still: Boolean, modifier: Modifier) {
    if (dots) {
        val font = rememberOldFont()
        val look = remember(scene.look, font) { PocketLook(scene.look, true, font) }
        // few and big: that's how they were
        OldDots(modifier.background(look.paper), dots = 128) { CompositionLocalProvider(LocalPocket provides look) { Pages(hands, c, scene, locked, still = true) } }
    } else {
        val look = remember(scene.look) { PocketLook(scene.look, false, FontFamily.SansSerif) }
        Box(modifier.background(Brush.verticalGradient(listOf(look.paper, lerp(look.paper, look.ink, 0.06f))))) { CompositionLocalProvider(LocalPocket provides look) { Pages(hands, c, scene, locked, still) } }
    }
}

/** what's on the glass now. it's the outgoing one while the next slides in */
private class Shown(val depth: Int, val page: PocketPage)

@Composable
private fun Pages(hands: PocketHands, c: PlaybackCoordinator, scene: SkinScene, locked: Boolean, still: Boolean) = BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
    val look = LocalPocket.current
    val row = with(LocalDensity.current) { if (look.dots) 16.dp else (look.text.toDp() * 2) }
    val head = if (look.dots) 17.dp else row * 0.92f
    val fits = ((maxHeight - head) / row).toInt().coerceAtLeast(1)
    SideEffect { hands.fits = fits; hands.freshen() }
    Column(Modifier.fillMaxSize()) {
        Head(hands, c.isPlaying, locked, Modifier.height(head))
        val depth = hands.way.pages.size
        AnimatedContent(
            Shown(depth, hands.way.here),
            Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                val on = targetState.depth >= initialState.depth
                if (still) EnterTransition.None togetherWith ExitTransition.None
                else slideInHorizontally(tween(210)) { if (on) it else -it } togetherWith slideOutHorizontally(tween(210)) { if (on) -it else it }
            },
            contentKey = { "${it.depth} ${it.page.id}" },
            label = "pocketPage",
        ) { shown -> Page(hands, c, scene, shown.page, row, fits) }
    }
    Letter(hands, Modifier.align(Alignment.Center))
}

@Composable
private fun Page(hands: PocketHands, c: PlaybackCoordinator, scene: SkinScene, page: PocketPage, row: Dp, fits: Int) {
    when {
        page.id == PocketHands.PLAYING -> Playing(hands, c, scene)
        page.id == PocketHands.BRICKS -> Game(hands, scene)
        page.id.startsWith(PocketHands.SHOW) -> Box(Modifier.fillMaxSize()) {
            val show = OldShow.of(page.id.removePrefix(PocketHands.SHOW))
            val covers = remember(c.queue, scene.artworkUrl) { (listOf(scene.artworkUrl) + c.queue.map { it.artworkUrl }).filterNotNull().distinct().take(8) }
            OldGlass(scene.look, covers, show, c.isPlaying, LocalPocket.current.let { l -> l.ends.takeIf { l.dots } })
            Volume(hands, Modifier.align(Alignment.BottomCenter).padding(LocalPocket.current.pad).background(LocalPocket.current.paper))
        }
        else -> Rows(hands, scene, page, row, fits)
    }
}

/** a letter, or the phone paints its red one */
private const val HEART = "♥\uFE0E"

/** the line at the top: playing or not, what page it is, and the phone's battery */
@Composable
private fun Head(hands: PocketHands, playing: Boolean, locked: Boolean, modifier: Modifier) {
    val look = LocalPocket.current
    val line = if (look.dots) look.ink else lerp(look.paper, look.ink, 0.22f)
    val fill = if (look.dots) look.paper else lerp(look.paper, look.ink, 0.1f)
    val battery by rememberBattery()
    Row(modifier.fillMaxWidth().background(fill).padding(horizontal = look.pad), verticalAlignment = Alignment.CenterVertically) {
        val d = if (look.dots) 1.dp else 1.4.dp
        Canvas(Modifier.size(d * 9, d * 9).semantics { contentDescription = if (playing) "Playing" else "Paused" }) {
            val u = d.toPx()
            if (playing) for (i in 0..4) drawRect(look.ink, Offset(i * u * 1.5f, i * u), Size(u * 1.5f, size.height - 2 * i * u))
            else { drawRect(look.ink, Offset(0f, 0f), Size(3 * u, size.height)); drawRect(look.ink, Offset(5 * u, 0f), Size(3 * u, size.height)) }
        }
        val here = hands.way.here
        val title = when {
            here.id == PocketHands.BRICKS -> hands.game?.let { "${it.score}   ${HEART.repeat(it.lives)}" } ?: here.title
            here.id == PocketHands.ROOT && !look.dots -> "SoulSync"
            else -> here.title
        }
        Line(title, Modifier.weight(1f), bold = true, align = TextAlign.Center)
        if (locked) Canvas(Modifier.padding(end = d * 3).size(d * 7, d * 9).semantics { contentDescription = "Hold is on" }) {
            val u = d.toPx()
            drawRect(look.ink, Offset(0f, 4 * u), Size(7 * u, 5 * u))
            drawRect(look.ink, Offset(u, 0f), Size(5 * u, u)); drawRect(look.ink, Offset(u, 0f), Size(u, 4 * u)); drawRect(look.ink, Offset(5 * u, 0f), Size(u, 4 * u))
        }
        Canvas(Modifier.size(d * 16, d * 8).semantics { contentDescription = "Battery $battery %" }) {
            val u = d.toPx()
            drawRect(look.ink, Offset.Zero, Size(14 * u, 8 * u)); drawRect(fill, Offset(u, u), Size(12 * u, 6 * u)); drawRect(look.ink, Offset(14 * u, 2 * u), Size(2 * u, 4 * u))
            drawRect(if (look.dots) look.ink else if (battery < 20) Color(0xFFE0402F) else Color(0xFF46B34A), Offset(2 * u, 2 * u), Size((10 * battery / 100f).coerceAtLeast(1f) * u, 4 * u))
        }
    }
    Canvas(Modifier.fillMaxWidth().height(1.dp)) { drawRect(line) }
}

@Composable
private fun rememberBattery() = LocalContext.current.let { context ->
    produceState(100, context) {
        while (true) {
            val i = context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val of = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
            value = (i?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100) * 100 / of
            delay(60_000)
        }
    }
}

// ── the lists ──

@Composable
private fun Rows(hands: PocketHands, scene: SkinScene, page: PocketPage, row: Dp, fits: Int) {
    val look = LocalPocket.current
    val rows = page.rows
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (rows == null) {
                Dotted("Loading", Modifier.align(Alignment.Center))
                return@Box
            }
            val more = rows.size > fits
            Column(Modifier.fillMaxSize().padding(end = if (more) (if (look.dots) 5.dp else 7.dp) else 0.dp)) {
                for (i in page.top until (page.top + fits).coerceAtMost(rows.size)) OneRow(rows[i], i == page.at, row) { hands.touch(i) }
            }
            if (more) Canvas(Modifier.align(Alignment.CenterEnd).padding(1.dp).width(if (look.dots) 3.dp else 4.dp).fillMaxHeight()) {
                val high = (size.height * fits / rows.size).coerceAtLeast(8.dp.toPx())
                drawRect(if (look.dots) look.paper else lerp(look.paper, look.ink, 0.12f))
                drawRect(if (look.dots) look.ink else look.soft, Offset(0f, (size.height - high) * page.top / (rows.size - fits).coerceAtLeast(1)), Size(size.width, high))
            }
        }
        // beside a menu the covers go by: what the line is on, or what's playing
        val songs = rows?.any { it.id.startsWith("track:") || it.id.startsWith(PocketHands.QUEUED) } == true
        if (!look.dots && !songs && rows != null) Beside(page.row?.art, scene.artworkUrl)
    }
}

@Composable
private fun OneRow(row: PocketRow, on: Boolean, high: Dp, onTouch: () -> Unit) {
    val look = LocalPocket.current
    val ink = if (on) look.barInk else look.ink
    val fill = if (!on) Modifier else if (look.dots) Modifier.background(look.bar) else Modifier.background(Brush.verticalGradient(listOf(lerp(look.bar, Color.White, 0.25f), look.bar)))
    Row(
        Modifier.fillMaxWidth().height(high).then(fill).clickable(remember { MutableInteractionSource() }, null, onClick = onTouch).padding(horizontal = look.pad),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Line(row.title, Modifier.weight(1f), bold = !look.dots, color = if (row.note) (if (on) ink else look.soft) else ink, runs = on)
        if (row.value != null) Line(row.value.orEmpty(), color = if (on) ink else look.soft)
        else if (!row.plays && !row.note) Canvas(Modifier.size(if (look.dots) 5.dp else 6.dp, if (look.dots) 9.dp else 11.dp)) {
            val n = 5
            for (i in 0 until n) { val u = size.width / n; val v = size.height / (2 * n - 1); drawRect(ink, Offset(i * u, i * v), Size(u * 1.6f, v)); drawRect(ink, Offset(i * u, (2 * n - 2 - i) * v), Size(u * 1.6f, v)) }
        }
    }
}

@Composable
private fun Beside(url: String?, playing: String?) = Box(Modifier.fillMaxHeight().width(112.dp).clipToBounds()) {
    // the picture before stays until the next one is here, and a quick turn of the wheel asks for none on its way
    var under by remember { mutableStateOf(playing) }
    var over by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(url, playing) {
        delay(140)
        over = url
        if (url == null) under = playing
    }
    SoulSyncArtwork(under, null, Modifier.fillMaxSize(), maxPx = 500)
    over?.let { next ->
        AsyncImage(
            next, null, LocalSoulSyncImageLoader.current, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            onSuccess = { under = next }, onError = { under = playing },
        )
    }
    Canvas(Modifier.fillMaxSize()) { drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent), 0f, 14.dp.toPx())) }
}

/** going fast through a long list: the letter you're at */
@Composable
private fun Letter(hands: PocketHands, modifier: Modifier) {
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(hands.letterAt) { on = hands.letterAt > 0; delay(650); on = false }
    val letter = hands.way.here.row?.title?.firstOrNull()?.uppercase() ?: return
    if (!on) return
    val look = LocalPocket.current
    Box(modifier.size(if (look.dots) 30.dp else 74.dp).background(if (look.dots) look.ink else Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
        BasicText(letter, style = TextStyle(color = if (look.dots) look.paper else Color.White, fontSize = if (look.dots) 16.sp else 42.sp, fontWeight = FontWeight.Bold, fontFamily = look.font))
    }
}

/** three dots that come one after the other */
@Composable
private fun Dotted(text: String, modifier: Modifier) {
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(350); n = (n + 1) % 4 } }
    Line(text + ".".repeat(n), modifier, color = LocalPocket.current.soft)
}

// ── the song ──

@Composable
private fun Playing(hands: PocketHands, c: PlaybackCoordinator, scene: SkinScene) {
    val look = LocalPocket.current
    val p = hands.p
    LaunchedEffect(hands.seek) { hands.seek?.let { delay(600); hands.go(it) } }
    // left alone, the seek bar is the usual one again
    LaunchedEffect(hands.face, hands.seek) { if (hands.face == PocketFace.SEEK && hands.seek == null) { delay(6_000); hands.face = PocketFace.SONG } }
    Column(Modifier.fillMaxSize().padding(look.pad)) {
        when (hands.face) {
            PocketFace.COVER -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { PocketCover(scene, Modifier.fillMaxHeight().aspectRatio(1f, true)) }
            PocketFace.WORDS -> Sung(hands, Modifier.weight(1f).fillMaxWidth())
            else -> BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val side = minOf(maxWidth, maxHeight - if (look.dots) 52.dp else 96.dp)
                // room above and below: the cover on top, as big as it goes
                if (maxHeight > maxWidth * 0.95f) Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                    PocketCover(scene, Modifier.size(side))
                    Names(c, p, scene, Modifier.fillMaxWidth().padding(top = if (look.dots) 3.dp else 10.dp), TextAlign.Center)
                } else Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (look.dots) 5.dp else 14.dp)) {
                    BoxWithConstraints(Modifier.weight(0.5f).fillMaxHeight(), contentAlignment = Alignment.Center) { PocketCover(scene, Modifier.size(minOf(maxWidth, maxHeight))) }
                    Names(c, p, scene, Modifier.weight(0.5f), TextAlign.Start)
                }
            }
        }
        if (!Volume(hands, Modifier.padding(top = if (look.dots) 2.dp else 8.dp))) Progress(hands, p.positionMs, p.durationMs, Modifier.padding(top = if (look.dots) 2.dp else 8.dp))
    }
}

/** what it's called and who made it, and which of how many it is */
@Composable
private fun Names(c: PlaybackCoordinator, p: PhonePlayer, scene: SkinScene, modifier: Modifier, align: TextAlign) {
    val look = LocalPocket.current
    val gap = if (look.dots) 0.dp else 3.dp
    Column(modifier) {
        val wide = Modifier.fillMaxWidth()
        Line(scene.title, wide, bold = true, align = align, runs = true)
        if (scene.artist.isNotBlank()) Line(scene.artist, wide.padding(top = gap), align = align, runs = true)
        p.facts.album?.let { Line(it, wide.padding(top = gap), color = look.soft, align = align, runs = true) }
        val at = AudioQueueEdit.currentIndex(c.queue, p.item)
        val small = listOfNotNull(if (at >= 0 && c.queue.size > 1) "${at + 1} of ${c.queue.size}" else null, HEART.takeIf { p.liked }, p.sleep).joinToString("  ")
        if (small.isNotEmpty()) Line(small, wide.padding(top = gap * 2), color = look.soft, align = align, small = true)
    }
}

@Composable
private fun PocketCover(scene: SkinScene, modifier: Modifier) {
    val look = LocalPocket.current
    if (!look.dots) { SoulSyncArtwork(scene.artworkUrl, "Cover of ${scene.title}", modifier, maxPx = 720); return }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val cover by rememberOldCover(scene.artworkUrl, minOf(maxWidth, maxHeight).value.toInt(), OldColours.TWO, look.ends)
        Canvas(Modifier.fillMaxSize()) { cover?.let { drawImage(it, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.None) } }
    }
}

/** the words, as many as there's room for, with the sung line a little above the middle */
@Composable
private fun Sung(hands: PocketHands, modifier: Modifier) = BoxWithConstraints(modifier.clipToBounds()) {
    val p = hands.p
    val look = LocalPocket.current
    // some lines are two
    val n = (maxHeight / if (look.dots) 20.dp else 38.dp).toInt().coerceIn(3, 9)
    val now = p.lyrics.indexOfLast { it.timeMs != null && it.timeMs <= p.positionMs + 250L }
    val timed = p.lyrics.any { it.timeMs != null }
    val last = (p.lyrics.size - n).coerceAtLeast(0)
    // without times they move along with the song, or only the first lines are ever seen
    val from = if (timed) (now - n / 3).coerceIn(0, last)
    else if (p.durationMs > 0) (last * p.positionMs / p.durationMs).toInt().coerceIn(0, last)
    else 0
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        for (i in from until (from + n).coerceAtMost(p.lyrics.size)) {
            Line(p.lyrics[i].text, Modifier.padding(vertical = if (look.dots) 0.dp else 5.dp), bold = i == now, color = if (i == now || !timed) look.ink else look.soft, align = TextAlign.Center, lines = 2)
        }
    }
}

@Composable
private fun Progress(hands: PocketHands, atMs: Long, longMs: Long, modifier: Modifier) {
    val look = LocalPocket.current
    val at = hands.seek ?: if (longMs > 0) (atMs.toFloat() / longMs).coerceIn(0f, 1f) else 0f
    val seeks = hands.face == PocketFace.SEEK
    Column(modifier.fillMaxWidth()) {
        Bar(at, seeks)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val here = (at * longMs).toLong()
            Line(OldText.clock(if (longMs > 0) here else atMs), small = true)
            if (seeks) Line("Turn to seek", color = look.soft, small = true)
            if (longMs > 0) Line("-" + OldText.clock(longMs - here), small = true)
        }
    }
}

/** true while it shows: the wheel was just turned */
@Composable
private fun Volume(hands: PocketHands, modifier: Modifier): Boolean {
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(hands.volumeAt) { on = System.currentTimeMillis() - hands.volumeAt < 1_600; delay(1_600); on = false }
    if (!on) return false
    val look = LocalPocket.current
    Column(modifier.fillMaxWidth()) {
        Bar(hands.volume, false)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Line("Volume", small = true)
            Line("${(hands.volume * 100).roundToInt()}%", small = true)
        }
    }
    return true
}

@Composable
private fun Bar(at: Float, handle: Boolean) {
    val look = LocalPocket.current
    Canvas(Modifier.fillMaxWidth().height(if (look.dots) 8.dp else 13.dp).semantics { contentDescription = "${(at * 100).roundToInt()} %" }) {
        val d = 1.dp.toPx()
        drawRect(look.ink)
        drawRect(look.paper, Offset(d, d), Size(size.width - 2 * d, size.height - 2 * d))
        val w = (size.width - 2 * d) * at
        if (look.dots) drawRect(look.ink, Offset(d, d), Size(w, size.height - 2 * d))
        else drawRect(Brush.verticalGradient(listOf(lerp(look.bar, Color.White, 0.45f), look.bar)), Offset(d, d), Size(w, size.height - 2 * d))
        if (handle) drawRect(if (look.dots) look.ink else lerp(look.bar, Color.Black, 0.35f), Offset((w - 2 * d).coerceAtLeast(0f), 0f), Size(5 * d, size.height))
    }
}
