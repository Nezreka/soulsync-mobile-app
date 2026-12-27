package net.ssync.app.player.eq

import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.app.player.skins.Feel
import net.ssync.app.player.skins.rememberFeel
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.AudioSpectrumBus
import net.ssync.player.eq.EqBand
import net.ssync.player.eq.EqMath
import net.ssync.player.eq.EqPlot
import net.ssync.player.eq.EqSetting
import net.ssync.player.eq.EqSliders
import net.ssync.player.eq.EqWords
import net.ssync.player.eq.MusicEqualizer
import kotlin.math.pow
import kotlin.math.sign

/** which band the numbers are about, and whether it's being moved right now */
internal class EqHand {
    var picked by mutableStateOf(-1)
    var moving by mutableStateOf(false)
}

private val SIDE = 22.dp
private val TONES = EqMath.tones(180)

/**
 * what the equalizer does to every tone, over the song as it's heard, with the
 * bands to drag. a preset has ten that go up and down; a curve's go anywhere,
 * and two fingers make one wider. on a tv OK takes hold of them.
 */
@Composable
internal fun EqGraph(eq: MusicEqualizer, setting: EqSetting, hand: EqHand, live: Boolean, modifier: Modifier = Modifier) {
    val bands = remember(setting) { setting.bands() }
    val curve = remember(bands) { EqMath.curveDb(bands, TONES) }
    // it stays as it is under a finger: a band dragged up would run away from it
    val room = remember { Room() }
    if (!hand.moving) room.span = EqPlot.span(bands, curve)
    val shape = RoundedCornerShape(20.dp)
    val said = bands.getOrNull(hand.picked)?.let { "${EqWords.hz(it.freq)}, ${EqWords.db(it.gain)}" } ?: setting.name()
    Box(
        modifier.clip(shape).background(Brush.verticalGradient(listOf(Color(0xFF1A1C26), Color(0xFF11121A)))).border(1.dp, Color.White.copy(alpha = 0.07f), shape)
            .semantics {
                contentDescription = "Equalizer"
                stateDescription = said
            }
            .bandKeys(eq, setting, hand)
            .bandTouch(eq, setting, hand, room),
    ) {
        if (live) HeardNow(curve, room, Modifier.fillMaxSize())
        Picture(bands, curve, room, setting, hand, Modifier.fillMaxSize())
    }
}

private class Room {
    var span by mutableStateOf(15.0)
}

// ── drawing ─────────────────────────────────────────────────────────────────

@Composable
private fun Picture(bands: List<EqBand>, curve: DoubleArray, room: Room, setting: EqSetting, hand: EqHand, modifier: Modifier) {
    val text = rememberTextMeasurer(cacheSize = 32)
    val own = setting.curve != null
    val color = if (setting.on) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.45f)
    Canvas(modifier) {
        val plot = EqPlot(size.width, size.height, SIDE.toPx(), room.span)
        grid(plot, text, own)
        response(plot, curve, color)
        bands.forEachIndexed { i, b -> if (i != hand.picked) handle(plot, b, i, own, color, false, text) }
        bands.getOrNull(hand.picked)?.let { handle(plot, it, hand.picked, own, color, true, text) }
    }
}

private val SMALL = TextStyle(color = Color.White.copy(alpha = 0.42f), fontSize = 9.5.sp, fontWeight = FontWeight.Medium)

private fun DrawScope.label(text: TextMeasurer, words: String, x: Float, y: Float, style: TextStyle = SMALL) {
    val laid = text.measure(words, style, maxLines = 1)
    drawText(laid, topLeft = Offset((x - laid.size.width / 2f).coerceIn(2f, size.width - laid.size.width - 2f), y - laid.size.height / 2f))
}

private fun DrawScope.grid(plot: EqPlot, text: TextMeasurer, own: Boolean) {
    val step = if (plot.span > 20) 12 else 6
    for (db in step until plot.span.toInt() step step) for (s in intArrayOf(1, -1)) {
        val y = plot.y(db * s.toDouble())
        drawLine(Color.White.copy(alpha = 0.06f), Offset(0f, y), Offset(size.width, y), 1f)
        label(text, if (s > 0) "+$db" else "\u2212$db", 13.dp.toPx(), y - 7.dp.toPx())
    }
    val middle = plot.y(0.0)
    drawLine(Color.White.copy(alpha = 0.2f), Offset(0f, middle), Offset(size.width, middle), 1.dp.toPx())
    val foot = size.height - 10.dp.toPx()
    val marks = if (own) MARKS else EqSliders.HZ.zip(EqSliders.LABELS)
    for ((hz, name) in marks) {
        val x = plot.x(hz)
        drawLine(Color.White.copy(alpha = if (own) 0.06f else 0.10f), Offset(x, 10.dp.toPx()), Offset(x, foot - 9.dp.toPx()), 1f)
        label(text, name, x, foot)
    }
}

private val MARKS = listOf(20.0 to "20", 50.0 to "50", 100.0 to "100", 200.0 to "200", 500.0 to "500", 1000.0 to "1k", 2000.0 to "2k", 5000.0 to "5k", 10_000.0 to "10k", 20_000.0 to "20k")

private fun DrawScope.response(plot: EqPlot, curve: DoubleArray, color: Color) {
    val line = Path()
    curve.forEachIndexed { i, db -> if (i == 0) line.moveTo(plot.x(TONES[i]), plot.y(db)) else line.lineTo(plot.x(TONES[i]), plot.y(db)) }
    val fill = Path().apply {
        addPath(line)
        lineTo(plot.x(TONES.last()), plot.y(0.0))
        lineTo(plot.x(TONES.first()), plot.y(0.0))
        close()
    }
    drawPath(fill, color.copy(alpha = color.alpha * 0.16f))
    drawPath(line, color.copy(alpha = color.alpha * 0.25f), style = Stroke(7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(line, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.handle(plot: EqPlot, band: EqBand, i: Int, own: Boolean, color: Color, picked: Boolean, text: TextMeasurer) {
    val at = Offset(plot.x(band.freq).coerceIn(12.dp.toPx(), size.width - 12.dp.toPx()), plot.y(band.gain))
    val faint = if (band.on) 1f else 0.4f
    if (!own) drawLine(color.copy(alpha = color.alpha * 0.55f), Offset(at.x, plot.y(0.0)), at, 3.dp.toPx(), StrokeCap.Round)
    if (picked) drawCircle(color.copy(alpha = 0.28f), 19.dp.toPx(), at)
    drawCircle(Color(0xFF11121A), (if (own) 11 else 9).dp.toPx(), at)
    if (picked) drawCircle(Color.White, (if (own) 10 else 8).dp.toPx(), at)
    else drawCircle(Color.White.copy(alpha = 0.9f * faint), (if (own) 9 else 7).dp.toPx(), at, style = Stroke(1.75.dp.toPx()))
    if (own) label(text, "${i + 1}", at.x, at.y, if (picked) NUMBER_ON else NUMBER)
}

private val NUMBER = TextStyle(color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
private val NUMBER_ON = NUMBER.copy(color = Color(0xFF11121A))

/** the song behind the bands, with what they do to it */
@Composable
private fun HeardNow(curve: DoubleArray, room: Room, modifier: Modifier) {
    val levels = remember { FloatArray(AudioSpectrumBus.BAND_COUNT) }
    val wave = remember { FloatArray(AudioSpectrumBus.WAVE_COUNT) }
    var frame by remember { mutableLongStateOf(0L) }
    val soft = remember { FloatArray(AudioSpectrumBus.BAND_COUNT) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { now ->
            val dt = if (last == 0L) 0.016f else (now - last) / 1e9f
            last = now
            val heard = AudioSpectrumBus.sampleFrame(true, now / 1e9f, dt, levels, wave).isLive
            for (i in soft.indices) soft[i] += ((if (heard) levels[i] else 0f) - soft[i]) * (dt * 14f).coerceAtMost(1f)
            frame = now
        }
    }
    val now = rememberUpdatedState(curve)
    val color = SoulSyncColors.Accent
    Canvas(modifier) {
        if (frame == 0L) return@Canvas
        val plot = EqPlot(size.width, size.height, SIDE.toPx(), room.span)
        fun y(high: Float) = size.height * (1 - high * 0.82f)
        // it runs out to both edges: cut off where the meter's tones end, it looked broken
        val path = Path().apply { moveTo(0f, size.height); lineTo(0f, y(soft.first() * 0.7f)) }
        for (i in soft.indices) {
            val hz = 40.0 * 400.0.pow(i / (soft.size - 1.0))
            // the meter's whole height is 68 db
            val up = now.value[(i * (TONES.size - 1) / (soft.size - 1))] / 68
            val high = if (soft[i] < 0.02f) 0f else (soft[i] + up.toFloat()).coerceIn(0f, 1f)
            path.lineTo(plot.x(hz), y(high))
        }
        path.lineTo(size.width, y(soft.last() * 0.7f))
        path.lineTo(size.width, size.height)
        path.close()
        drawPath(path, Brush.verticalGradient(listOf(color.copy(alpha = 0.34f), color.copy(alpha = 0.05f))))
    }
}

// ── a finger ────────────────────────────────────────────────────────────────

@Composable
private fun Modifier.bandTouch(eq: MusicEqualizer, setting: EqSetting, hand: EqHand, room: Room): Modifier {
    if (LocalIsTv.current) return this
    val now = rememberUpdatedState(setting)
    val feel = rememberFeel()
    return pointerInput(eq, setting.curve != null) { drags(eq, { now.value }, hand, room, feel) }
}

private suspend fun PointerInputScope.drags(eq: MusicEqualizer, setting: () -> EqSetting, hand: EqHand, room: Room, feel: Feel) {
    var tapped = -1
    var tappedAt = 0L
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        val own = setting().curve != null
        val plot = EqPlot(size.width.toFloat(), size.height.toFloat(), SIDE.toPx(), room.span)
        val bands = setting().bands()
        val i = if (own) plot.band(bands, down.position.x, down.position.y, hand.picked, 24.dp.toPx()) else plot.slider(down.position.x)
        hand.picked = i
        if (i < 0) return@awaitEachGesture
        // twice on the same one: back to nothing
        val twice = i == tapped && down.uptimeMillis - tappedAt < 350
        val start = bands[i]
        var x = plot.x(start.freq)
        var gain = start.gain
        var q = start.q
        val most = if (own) minOf(plot.span, EqBand.MOST_DB) else EqSliders.MOST_DB.toDouble()
        var moved = 0f
        feel.tick()
        try {
            while (true) {
                val event = awaitPointerEvent()
                val finger = event.changes.firstOrNull { it.id == down.id }
                if (finger == null || !finger.pressed) break
                val by = finger.positionChange()
                moved += by.getDistance()
                event.changes.forEach { it.consume() }
                // a tap that trembles is a tap
                if (moved < viewConfiguration.touchSlop / 2) continue
                hand.moving = true
                val was = gain
                gain = (gain - plot.db(by.y)).coerceIn(-most, most)
                x += by.x
                if (own && event.changes.count { it.pressed } > 1) q = (q / event.calculateZoom()).coerceIn(EqBand.WIDEST, EqBand.NARROWEST)
                if (sign(was) != sign(gain)) feel.tick()
                eq.moveBand(i, gain, plot.hz(x).takeIf { own }, q.takeIf { own }, kept = false)
            }
        } finally {
            if (hand.moving) eq.keep()
            hand.moving = false
        }
        if (twice && moved < viewConfiguration.touchSlop / 2) {
            feel.grab()
            eq.moveBand(i, 0.0)
            tapped = -1
        } else {
            tapped = if (moved < viewConfiguration.touchSlop / 2) i else -1
            tappedAt = down.uptimeMillis
        }
    }
}

/** one of the ten, or one of a curve's own */
internal fun MusicEqualizer.moveBand(i: Int, gain: Double, hz: Double? = null, q: Double? = null, kept: Boolean = true) {
    if (now.curve == null) slide(i, gain.toFloat(), kept)
    else editBand(i, kept) { it.copy(gain = Math.round(gain * 10) / 10.0, freq = hz?.let(::threeDigits)?.coerceIn(20.0, 20_000.0) ?: it.freq, q = q ?: it.q) }
}

internal fun MusicEqualizer.editBand(i: Int, kept: Boolean = true, next: (EqBand) -> EqBand) =
    edit(kept) { c -> c.copy(filters = c.filters.mapIndexed { n, b -> if (n == i) next(b) else b }) }

/** 1234.5 is no more than 1230 to an ear */
internal fun threeDigits(hz: Double): Double = java.math.BigDecimal(hz).round(java.math.MathContext(3)).toDouble()

// ── a remote ────────────────────────────────────────────────────────────────

/** OK takes hold of the bands: left and right go to the next one, up and down turn it. OK or Back lets go */
@Composable
private fun Modifier.bandKeys(eq: MusicEqualizer, setting: EqSetting, hand: EqHand): Modifier {
    if (!LocalIsTv.current) return this
    val now = rememberUpdatedState(setting)
    return onFocusChanged { if (!it.isFocused) hand.moving = false }
        .onPreviewKeyEvent { ev -> hand.moving && turned(eq, now.value, hand, ev.nativeKeyEvent.keyCode, ev.type == KeyEventType.KeyDown) }
        // a ring: the fill of a button made the whole graph white
        .tvArtFocus(RoundedCornerShape(20.dp))
        .clickable {
            hand.moving = !hand.moving
            if (hand.moving && hand.picked !in now.value.bands().indices) hand.picked = 0
        }
}

private fun turned(eq: MusicEqualizer, setting: EqSetting, hand: EqHand, key: Int, down: Boolean): Boolean {
    val bands = setting.bands()
    val order = bands.indices.sortedBy { bands[it].freq }
    val at = order.indexOf(hand.picked)
    when (key) {
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT ->
            if (down) hand.picked = order.getOrNull(at + if (key == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1) ?: hand.picked
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
            val band = bands.getOrNull(hand.picked) ?: return true
            if (down) eq.moveBand(hand.picked, band.gain + if (key == KeyEvent.KEYCODE_DPAD_UP) 0.5 else -0.5, kept = false) else eq.keep()
        }
        // its end too, or the window behind takes it for its own
        KeyEvent.KEYCODE_BACK -> if (!down) hand.moving = false
        else -> return false
    }
    return true
}
