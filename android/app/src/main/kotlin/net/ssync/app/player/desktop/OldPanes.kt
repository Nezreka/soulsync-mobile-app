package net.ssync.app.player.desktop

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ssync.app.player.LocalSoulSyncImageLoader
import net.ssync.app.player.NowPlayingFacts
import net.ssync.app.player.SyncedLyricLine
import net.ssync.app.player.skins.SkinClock
import net.ssync.app.player.skins.pagedStop
import net.ssync.app.player.skins.SkinLook
import net.ssync.player.AudioSpectrumBus
import net.ssync.player.PlayerArtwork
import net.ssync.player.desktop.OldColours
import net.ssync.player.desktop.OldPicture as Dots
import net.ssync.player.desktop.OldShow
import net.ssync.player.desktop.OldSound

/** a cover as few dots as this screen has, in as few colours as you like. null while it's loading, or when there is none */
@Composable
internal fun rememberOldCover(url: String?, side: Int, colours: OldColours, ends: Pair<Int, Int>? = null): State<ImageBitmap?> {
    val loader = LocalSoulSyncImageLoader.current
    val context = LocalContext.current
    // the last one stays until the next is there: a black square between two songs looks broken
    return produceState<ImageBitmap?>(null, url, side, colours, ends, loader) {
        if (url == null || side < 8) { value = null; return@produceState }
        val px = readDots(context, loader, url, side)
        value = px?.let { withContext(Dispatchers.Default) { colours.paint(it, side); ends?.let { (dark, lit) -> for (i in it.indices) it[i] = if (it[i] == OldColours.WHITE) lit else dark }; Bitmap.createBitmap(it, side, side, Bitmap.Config.ARGB_8888).asImageBitmap() } }
    }
}

private suspend fun readDots(context: android.content.Context, loader: coil.ImageLoader, url: String, side: Int): IntArray? {
    val request = ImageRequest.Builder(context).data(PlayerArtwork.full(url)).size(side).allowHardware(false).build()
    val drawable = (loader.execute(request) as? SuccessResult)?.drawable ?: return null
    return withContext(Dispatchers.Default) {
        IntArray(side * side).also { drawable.toBitmap(side, side, Bitmap.Config.ARGB_8888).getPixels(it, 0, side, 0, 0, side, side) }
    }
}

/** the cover, and how many colours it gets */
@Composable
internal fun PicturePane(url: String?, colours: OldColours, onColours: (OldColours) -> Unit, liked: Boolean, onLike: (() -> Unit)?) = Beside(
    pane = {
        BoxWithConstraints(Modifier.fillMaxSize().sunken(LocalOld.current.shade).padding(2.dp), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight).value.toInt()
            val cover by rememberOldCover(url, side, colours)
            Canvas(Modifier.size(minOf(maxWidth, maxHeight)).semantics { contentDescription = "Cover" }) {
                cover?.let { drawImage(it, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.None) }
                    ?: old(OldIcons.album, Offset(size.width / 2 - 24.dp.toPx(), size.height / 2 - 24.dp.toPx()), 3.dp.toPx())
            }
        }
    },
) {
    OldGroup("Colors") { OldColours.entries.forEach { c -> OldRadio(if (c == OldColours.TWO) "Mono" else c.label.removeSuffix(" colors"), c == colours) { onColours(c) } } }
    if (onLike != null) OldGroup("Rating", Modifier.padding(top = 5.dp)) { OldCheck("Liked", liked, Modifier.fillMaxWidth(), onLike) }
}

/** a pane, and a narrow column of switches next to it */
@Composable
private fun Beside(pane: @Composable () -> Unit, switches: @Composable (high: Dp) -> Unit) = Row(Modifier.fillMaxSize()) {
    Box(Modifier.weight(1f).fillMaxHeight()) { pane() }
    Spacer(Modifier.width(7.dp))
    BoxWithConstraints(Modifier.width(98.dp).fillMaxHeight()) {
        val high = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { switches(high) }
    }
}

/** a little screen that moves to the song, and the lamps that say there is a signal */
@Composable
internal fun MonitorPane(look: SkinLook, covers: List<String>, show: OldShow, onShow: (OldShow) -> Unit, playing: Boolean, away: Boolean, clock: SkinClock, onBig: () -> Unit) = Beside(
    pane = { Monitor(look, covers, show, playing, away, Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Fill the window", onClick = onBig)) },
) { high ->
    OldGroup("Display") { OldShow.entries.forEach { s -> OldRadio(s.label, s == show) { onShow(s) } } }
    val o = LocalOld.current
    // a phone lying down has room for the switches only: half a box looks broken
    if (high >= 230.dp) OldGroup("Signal", Modifier.padding(top = 5.dp)) {
        Canvas(Modifier.fillMaxWidth().height(15.dp).semantics { contentDescription = "How loud it is, left and right" }) {
            clock.frame   // read here, so only this is drawn again
            val d = 1.dp.toPx()
            val n = (size.width / (6 * d)).toInt()
            for ((row, loud) in listOf(clock.left.at, clock.right.at).withIndex()) for (i in 0 until n) {
                val lit = i < loud * n + 0.3
                val c = if (i > n * 0.8f) HOT else if (i > n * 0.6f) WARM else o.lamp
                drawRect(if (lit) c else o.shade, Offset(i * 6 * d, row * 8 * d), Size(5 * d, 6 * d))
            }
        }
    }
}

private val HOT = androidx.compose.ui.graphics.Color(0xFFE8361E)
private val WARM = androidx.compose.ui.graphics.Color(0xFFE8D21E)

@Composable
internal fun Monitor(look: SkinLook, covers: List<String>, show: OldShow, playing: Boolean, away: Boolean, modifier: Modifier) {
    val o = LocalOld.current
    Box(modifier.sunken(o.glass).padding(2.dp).semantics { contentDescription = "Monitor: ${show.label}" }, contentAlignment = Alignment.Center) {
        OldGlass(look, covers, show, playing)
        if (away) Words("It plays on another device", Modifier.background(o.glass).padding(6.dp), color = o.lamp, align = TextAlign.Center, lines = 3)
    }
}

/** one of the moving pictures, dot for dot. [ends]: a glass that only has two colours, the dark one and the lit one */
@Composable
internal fun OldGlass(look: SkinLook, covers: List<String>, show: OldShow, playing: Boolean, ends: Pair<Int, Int>? = null) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // a whole window of single dots would keep the phone warm for nothing
        val coarse = if (maxWidth.value * maxHeight.value > 62_000) 2 else 1
        val w = (maxWidth.value / coarse).toInt().coerceIn(32, 420)
        val h = (maxHeight.value / coarse).toInt().coerceIn(32, 420)
        val screen = remember(show, w, h) { show.make(w, h) }
        val pictures = rememberDots(covers.takeIf { show == OldShow.MAZE || show == OldShow.COVERS }.orEmpty())
        val main = look.part("", "\$main+0.12").toArgb()
        val accent = look.part("", "\$accent+0.12").toArgb()
        LaunchedEffect(screen, pictures) { screen.pictures = pictures }
        LaunchedEffect(screen, main, accent) { screen.colours = intArrayOf(main, accent, 0xFFD8DCE2.toInt(), 0xFFE2B93B.toInt(), 0xFF3BA0E2.toInt()) }
        // drawn into one while the other is on the glass
        val glass = remember(w, h) { Array(2) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) } }
        val pics = remember(glass) { glass.map { it.asImageBitmap() } }
        var frame by remember { mutableIntStateOf(0) }
        val runs by rememberUpdatedState(playing)
        LaunchedEffect(screen, glass, playing) {
            val sound = OldSound(AudioSpectrumBus.BAND_COUNT, AudioSpectrumBus.WAVE_COUNT)
            var last = 0L
            var time = 0f
            var rest = 0f
            // thirty a second, as these always did. paused it comes to rest and stops
            while (runs || rest < 1.2f) {
                val now = withFrameNanos { it }
                if (last != 0L && now - last < 31_000_000L) continue
                val dt = if (last == 0L) 0.033f else ((now - last) / 1e9f).coerceIn(0.001f, 0.1f)
                last = now
                time += dt
                if (!runs) rest += dt
                val live = runs && AudioSpectrumBus.sampleFrame(true, time, dt, sound.bands, sound.wave).isLive
                sound.step(live, dt)
                if (!runs && show != OldShow.LAMPS && show != OldShow.SCOPE && frame > 0) break
                val into = glass[(frame + 1) % 2]
                withContext(Dispatchers.Default) {
                    screen.step(sound, dt)
                    val px = if (ends == null) screen.px else screen.px.copyOf().also { OldColours.glass(it, w, ends.first, ends.second) }
                    into.setPixels(px, 0, w, 0, 0, w, h)
                }
                frame++
            }
        }
        Canvas(Modifier.fillMaxSize()) { if (frame > 0) drawImage(pics[frame % 2], dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.None) }
    }
}

/** the covers for the walls, one after the other as they load */
@Composable
private fun rememberDots(urls: List<String>): List<Dots> {
    val loader = LocalSoulSyncImageLoader.current
    val context = LocalContext.current
    var all by remember { mutableStateOf<List<Dots>>(emptyList()) }
    LaunchedEffect(urls, loader) {
        val made = ArrayList<Dots>()
        for (url in urls) {
            val px = readDots(context, loader, url, 64) ?: continue
            withContext(Dispatchers.Default) { OldColours.MANY.paint(px, 64) }
            made += Dots(64, 64, px)
            all = made.toList()
        }
    }
    return all
}

/** the words in a window like a letter. the line that's sung is marked, a tap goes to one */
@Composable
internal fun LyricsPane(lines: List<SyncedLyricLine>, positionMs: Long, onSeek: (Long) -> Unit) {
    val o = LocalOld.current
    Box(Modifier.fillMaxSize().sunken().padding(2.dp)) {
        if (lines.isEmpty()) {
            Words("No lyrics for this song", Modifier.align(Alignment.Center).padding(12.dp), color = o.paperInk, align = TextAlign.Center, lines = 3)
            return@Box
        }
        val now = lines.indexOfLast { it.timeMs != null && it.timeMs <= positionMs + 250L }
        val list = rememberLazyListState((now - 3).coerceAtLeast(0))
        // with the remote on a line the words stand still, or that line scrolls off with it
        var picking by remember { mutableStateOf(false) }
        LaunchedEffect(now, picking) { if (now >= 0 && !picking && !list.isScrollInProgress) list.animateScrollToItem((now - 3).coerceAtLeast(0)) }
        val timed = remember(lines) { lines.any { it.timeMs != null } }
        LazyColumn(Modifier.fillMaxSize().onFocusChanged { picking = it.hasFocus }.then(if (timed) Modifier else Modifier.pagedStop(list)), list) {
            itemsIndexed(lines) { i, line ->
                val on = i == now
                val at = line.timeMs
                Words(
                    line.text.ifBlank { " " },
                    Modifier.fillMaxWidth().background(if (on) o.title else o.paper)
                        .then(if (at == null) Modifier else Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Go to this line") { onSeek(at) })
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    color = if (on) o.titleWords else o.paperInk, lines = 4,
                )
            }
        }
    }
}

/** what the file is */
@Composable
internal fun AboutPane(title: String, artist: String, facts: NowPlayingFacts, clock: String) {
    val o = LocalOld.current
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().pagedStop(scroll).verticalScroll(scroll)) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            OldImage(OldIcons.song)
            Column(Modifier.padding(start = 8.dp)) {
                Words(title, bold = true, lines = 2)
                if (artist.isNotBlank()) Words(artist)
            }
        }
        Groove(Modifier.padding(vertical = 5.dp))
        val rows = listOfNotNull(facts.quality?.let { "Sound" to it }, "Length" to clock) + facts.about.filter { it.first != "Quality" && it.first != "Length" }
        for ((name, value) in rows.distinctBy { it.first }) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                Words("$name:", Modifier.width(104.dp), color = o.soft)
                Words(value, Modifier.weight(1f), lines = 3)
            }
        }
        if (facts.quality != null) {
            Groove(Modifier.padding(vertical = 5.dp))
            OldCheck("Lossless", facts.lossless, Modifier.padding(horizontal = 4.dp), onClick = null)
        }
    }
}
