package net.ssync.app.player.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import net.ssync.app.player.PhonePlayer
import net.ssync.app.player.skins.Held
import net.ssync.app.player.skins.Loud
import net.ssync.app.player.skins.SkinClock
import net.ssync.app.player.skins.SkinScene
import net.ssync.app.player.skins.remote
import net.ssync.app.player.skins.scrub
import net.ssync.app.player.skins.spoken
import net.ssync.player.desktop.OldDigits
import net.ssync.player.desktop.OldText

/** one thin line pressed in */
@Composable
internal fun Modifier.hollow(): Modifier {
    val o = LocalOld.current
    return drawBehind {
        val d = 1.dp.toPx()
        drawRect(o.shade, size = Size(size.width, d))
        drawRect(o.shade, size = Size(d, size.height))
        drawRect(o.light, Offset(0f, size.height - d), Size(size.width, d))
        drawRect(o.light, Offset(size.width - d, 0f), Size(d, size.height))
    }
}

@Composable
internal fun Down() {
    val ink = LocalOld.current.ink
    Canvas(Modifier.size(7.dp, 4.dp)) { val d = 1.dp.toPx(); for (y in 0 until 4) drawRect(ink, Offset(y * d, y * d), Size((7 - 2 * y) * d, d)) }
}

@Composable
internal fun Lamp(on: Boolean) {
    val o = LocalOld.current
    Canvas(Modifier.size(9.dp)) {
        val d = 1.dp.toPx()
        drawRect(o.dark)
        drawRect(if (on) o.lamp else lerp(o.lamp, Color.Black, 0.7f), Offset(d, d), Size(7 * d, 7 * d))
        if (on) drawRect(Color.White, Offset(2 * d, 2 * d), Size(2 * d, 2 * d))
    }
}

/** how far it is, a few notes on their way to the speaker, and how long it takes. the second clock turns round when it's tapped */
@Composable
internal fun Clocks(p: PhonePlayer, clock: SkinClock, held: Held) = Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
    var left by remember { mutableStateOf(false) }
    val at = held.at?.let { (it * p.durationMs).toLong() } ?: p.positionMs
    Glass(OldText.clock(at), "Time played")
    Notes(p.item.streamUrl.startsWith("file://"), clock, Modifier.weight(1f).fillMaxHeight())
    Glass(if (p.durationMs <= 0L) OldText.clock(-1) else if (left) "-" + OldText.clock(p.durationMs - at) else OldText.clock(p.durationMs), if (left) "Time left" else "Length") { left = !left }
}

/** a number out of seven bars on black glass, the dark ones faintly there */
@Composable
private fun Glass(text: String, name: String, onClick: (() -> Unit)? = null) {
    val o = LocalOld.current
    val wide = text.sumOf { if (it == ':') 5.toInt() else 11 } + 9
    Box(
        Modifier.width(max(wide, 62).dp).fillMaxHeight().sunken(o.glass).semantics { contentDescription = "$name $text" }
            .then(if (onClick == null) Modifier else Modifier.tapped(onClick)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size((wide - 9).dp, 15.dp)) {
            sevenBars(text, Offset.Zero, 1.dp.toPx(), o.lamp)
        }
    }
}

/** [text] as a display shows it, 15 dots high and 11 a digit. how wide it was */
internal fun DrawScope.sevenBars(text: String, at: Offset, d: Float, lamp: Color): Float {
    var x = at.x
    for (c in text) {
        if (c == ':') {
            drawRect(lamp, Offset(x + d, at.y + 4 * d), Size(2 * d, 2 * d))
            drawRect(lamp, Offset(x + d, at.y + 9 * d), Size(2 * d, 2 * d))
            x += 5 * d
            continue
        }
        val lit = OldDigits.lit(c)
        for ((bar, r) in BARS) drawRect(if (bar in lit) lamp else lamp.copy(alpha = lamp.alpha * 0.13f), Offset(x + r[0] * d, at.y + r[1] * d), Size(r[2] * d, r[3] * d))
        x += 11 * d
    }
    return x - at.x
}

private val BARS = mapOf(
    'A' to intArrayOf(1, 0, 7, 2), 'B' to intArrayOf(7, 1, 2, 6), 'C' to intArrayOf(7, 8, 2, 6), 'D' to intArrayOf(1, 13, 7, 2),
    'E' to intArrayOf(0, 8, 2, 6), 'F' to intArrayOf(0, 1, 2, 6), 'G' to intArrayOf(1, 7, 7, 1),
)

private fun Modifier.tapped(onClick: () -> Unit) = pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); val up = awaitPointerEvent().changes.first(); if (!up.pressed || !up.isConsumed) onClick() } }

/** from your server, or from this phone, note by note over to the speaker. they stand still when the music does */
@Composable
private fun Notes(here: Boolean, clock: SkinClock, modifier: Modifier) {
    val o = LocalOld.current
    Canvas(modifier.padding(horizontal = 7.dp)) {
        val d = 1.dp.toPx()
        val t = clock.turned
        val y = ((size.height - 16 * d) / 2 / d).roundToInt() * d
        old(if (here) OldIcons.phone else OldIcons.server, Offset(0f, y), d)
        val end = ((size.width / d).toInt() - 16) * d
        old(OldIcons.speaker, Offset(end, y), d)
        val from = 13 * d
        val way = end - from - 6 * d
        if (way < 20 * d) return@Canvas
        if (clock.pace < 0.02f) return@Canvas
        val n = (way / (30 * d)).toInt().coerceIn(2, 4)
        for (i in 0 until n) {
            val k = ((t * 0.42f + i.toFloat() / n) % 1f)
            // up, over and down into the horn, whole dots only
            val x = ((from + way * k) / d).roundToInt() * d
            val hop = (sin(k * PI).toFloat() * 9f).roundToInt() * d
            old(OldIcons.note, Offset(x, size.height - 11 * d - hop), d, alpha = if (k < 0.06f || k > 0.95f) 0f else 1f)
        }
        // a lamp on the box blinks when a note leaves
        if ((t * 0.42f * n) % 1f < 0.25f) drawRect(o.lamp, Offset(9 * d, y + 9 * d), Size(2 * d, d))
    }
}

/** the song as blocks. drag it, and further up it goes finer */
@Composable
internal fun BlockWave(scene: SkinScene, held: Held, clock: SkinClock, modifier: Modifier) {
    val o = LocalOld.current
    val at = held.at ?: scene.progress()
    Box(modifier.sunken().padding(3.dp).scrub(scene, held).spoken(scene, at)) {
        Canvas(Modifier.fillMaxSize()) { blocks(o, scene.wave, at) }
        // only the block row that's playing moves with the sound
        Canvas(Modifier.fillMaxSize()) {
            clock.frame
            meter(o, at, max(clock.left.at, clock.right.at).toFloat())
        }
    }
}

private const val BLOCK = 5

private fun DrawScope.blocks(o: OldLook, wave: List<Float>, at: Float) {
    val d = 1.dp.toPx()
    val cols = (size.width / (BLOCK * d)).toInt()
    val rows = (size.height / (BLOCK * d)).toInt()
    if (cols < 4 || rows < 1) return
    val head = (at * cols).toInt().coerceIn(0, cols - 1)
    val faint = lerp(o.paper, o.shade, 0.2f)
    for (c in 0 until cols) {
        // a song nobody has listened to yet is an even row
        val v = if (wave.isEmpty()) 0.45f else wave[(c * wave.size / cols).coerceAtMost(wave.size - 1)]
        val high = (v * rows).roundToInt().coerceIn(1, rows)
        for (r in 0 until rows) {
            val colour = if (r >= high) faint else if (c <= head) o.played else o.ahead
            drawRect(colour, Offset(c * BLOCK * d, size.height - (r + 1) * BLOCK * d), Size((BLOCK - 1) * d, (BLOCK - 1) * d))
        }
    }
}

private fun DrawScope.meter(o: OldLook, at: Float, loud: Float) {
    val d = 1.dp.toPx()
    val cols = (size.width / (BLOCK * d)).toInt()
    val rows = (size.height / (BLOCK * d)).toInt()
    if (cols < 4 || rows < 1) return
    val head = (at * cols).toInt().coerceIn(0, cols - 1)
    for (r in 0 until rows) {
        val high = r.toFloat() / rows
        val lit = r < loud * rows + 0.5f
        val c = if (!lit) o.dark else if (high > 0.75f) Color(0xFFF0361E) else if (high > 0.5f) Color(0xFFF0D81E) else Color(0xFF1ED83A)
        drawRect(c, Offset(head * BLOCK * d, size.height - (r + 1) * BLOCK * d), Size((BLOCK - 1) * d, (BLOCK - 1) * d))
    }
}

/** the phone's own volume, on a rail with marks. its keys on the side move it too */
@Composable
internal fun VolumeRail(audio: Loud) {
    val o = LocalOld.current
    var at by remember { mutableFloatStateOf(audio.now()) }
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { if (!held) at = audio.now(); delay(400) } }
    fun to(v: Float) {
        at = v.coerceIn(0f, 1f)
        audio.turn(at)
    }
    Row(Modifier.fillMaxWidth().height(27.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        OldImage(OldIcons.speaker, Modifier.padding(start = 4.dp))
        Canvas(
            Modifier.weight(1f).fillMaxHeight()
                .semantics { contentDescription = "Volume"; progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f); setProgress { to(it); true } }
                .remote(grabs = false) { by -> to(at + by * 0.05f) }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val edge = 5.dp.toPx()
                        fun place(x: Float) = (x - edge) / (size.width - 2 * edge)
                        down.consume()
                        held = true
                        to(place(down.position.x))
                        drag(down.id) { it.consume(); to(place(it.position.x)) }
                        held = false
                    }
                },
        ) {
            val d = 1.dp.toPx()
            val w = size.width - 10 * d
            drawRect(o.shade, Offset(5 * d, 9 * d), Size(w, 4 * d))
            drawRect(o.dark, Offset(6 * d, 10 * d), Size(w - 2 * d, 2 * d))
            drawRect(o.light, Offset(5 * d, 13 * d), Size(w, d))
            for (i in 0..10) drawRect(o.ink, Offset((5 + ((w / d - 1) * i / 10).roundToInt()) * d, 22 * d), Size(d, 3 * d))
            val x = ((w / d) * at).roundToInt() * d
            drawRect(o.dark, Offset(x, 2 * d), Size(11 * d, 18 * d))
            drawRect(o.light, Offset(x, 2 * d), Size(10 * d, 17 * d))
            drawRect(o.shade, Offset(x + d, 3 * d), Size(9 * d, 16 * d))
            drawRect(o.face, Offset(x + d, 3 * d), Size(8 * d, 15 * d))
        }
        Box(Modifier.width(44.dp).height(23.dp).sunken(), contentAlignment = Alignment.Center) { Words("${(at * 100).roundToInt()}%", color = o.paperInk, align = TextAlign.Center) }
    }
}
