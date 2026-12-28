package net.ssync.app.player.skins

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import net.ssync.app.player.formatTimeMs
import kotlin.math.PI

/** two big needles, one a side, moving with what you hear */
@Composable
internal fun MetersStage(scene: SkinScene, clock: SkinClock, modifier: Modifier) {
    val look = scene.look
    val text = rememberTextMeasurer(cacheSize = 32)
    val style = remember { TextStyle(fontFamily = SkinLook.family("condensed"), fontWeight = FontWeight.Bold) }
    val face = look.part("face", "#F6EBCB")
    val mark = look.on(face, look.part("mark", "#2B2116"))
    val needle = look.part("needle", "#B3261E")
    val case = look.part("case", "#2A1A10")
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val stacked = maxHeight > maxWidth * 0.86f
        val tall = if (stacked) minOf(maxHeight, maxWidth * 1.24f) else minOf(maxHeight, maxWidth * 0.40f)
        Canvas(Modifier.width(maxWidth).height(tall).tap(scene.touch, "Visuals", scene.onTap)) {
            clock.frame
            val r = CornerRadius(size.width * 0.05f)
            drawRoundRect(Brush.verticalGradient(listOf(case.lighter(0.12f), case, case.darker(0.3f))), cornerRadius = r)
            drawRoundRect(Color.White.copy(alpha = 0.10f), cornerRadius = r, style = Stroke(1.dp.toPx()))
            val pad = size.width * 0.045f
            val first: Rect
            val second: Rect
            if (stacked) {
                val h = (size.height - pad * 3) / 2
                first = Rect(Offset(pad, pad), Size(size.width - pad * 2, h))
                second = first.translate(0f, h + pad)
            } else {
                val w = (size.width - pad * 3) / 2
                first = Rect(Offset(pad, pad), Size(w, size.height - pad * 2))
                second = first.translate(w + pad, 0f)
            }
            vuMeter(first, clock.left.at.toFloat(), face, mark, needle, text, style, "LEFT")
            vuMeter(second, clock.right.at.toFloat(), face, mark, needle, text, style, "RIGHT")
        }
    }
}

/** a turn of the tuning knob is this much of the song */
private const val KNOB_MS = 30_000f

private class Dial(s: Size) {
    val glass = Rect(s.width * 0.05f, s.height * 0.09f, s.width * 0.95f, s.height * 0.56f)
    val from = glass.left + glass.width * 0.07f
    val to = glass.right - glass.width * 0.07f
    val knob = Offset(s.width * 0.80f, s.height * 0.785f)
    val knobR = minOf(s.height * 0.155f, s.width * 0.14f)
    val eye = Offset(s.width * 0.22f, s.height * 0.785f)
    fun x(p: Float) = from + (to - from) * p
    fun at(x: Float) = ((x - from) / (to - from)).coerceIn(0f, 1f)
}

/** a radio whose dial is the song: drag along the glass or turn the knob to go somewhere. the eye closes with the loudness */
@Composable
internal fun TunerStage(scene: SkinScene, clock: SkinClock, modifier: Modifier) {
    val look = scene.look
    val held = remember { Held() }
    val knob = remember { Turning() }
    val text = rememberTextMeasurer(cacheSize = 24)
    val face = look.part("face", "#F2D9A0")
    val mark = look.on(face, look.part("mark", "#3A2413"))
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val tall = minOf(maxHeight, maxWidth * 0.86f)
        Canvas(
            Modifier
                .width(maxWidth).height(tall)
                .tap(scene.touch, "Visuals", scene.onTap)
                .tunable(scene, held)
                .windable(scene, held, knob, perTurnMs = KNOB_MS) { s -> Dial(s).let { listOf(it.knob to it.knobR * 1.25f) } },
        ) {
            clock.frame
            val at = held.at ?: scene.progress()
            val d = Dial(size)
            radioCase(look.part("case", "#24150C"))
            dialFace(d, face, if (scene.playing || !scene.live) 1f else 0.55f)
            dialScale(d, mark, scene, text)
            val x = d.x(at)
            val needle = look.part("needle", "#D6402B")
            drawLine(needle.copy(alpha = 0.35f), Offset(x, d.glass.top + d.glass.height * 0.10f), Offset(x, d.glass.bottom - d.glass.height * 0.10f), size.width * 0.018f, StrokeCap.Round)
            drawLine(needle, Offset(x, d.glass.top + d.glass.height * 0.07f), Offset(x, d.glass.bottom - d.glass.height * 0.07f), size.width * 0.006f, StrokeCap.Round)
            drawRoundRect(Brush.linearGradient(0f to Color.White.copy(alpha = 0.24f), 0.36f to Color.Transparent, start = d.glass.topLeft, end = d.glass.bottomRight), d.glass.topLeft, d.glass.size, CornerRadius(size.width * 0.02f))
            magicEye(d, ((clock.left.at + clock.right.at) / 2).toFloat())
            tuningKnob(d, at * scene.durationMs / KNOB_MS * 2 * PI.toFloat(), look.part("case", "#24150C"))
        }
    }
}

@Composable
private fun Modifier.tunable(scene: SkinScene, held: Held): Modifier {
    val now by rememberUpdatedState(scene)
    val feel = rememberFeel()
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val d = Dial(Size(size.width.toFloat(), size.height.toFloat()))
            if (!now.live || !d.glass.contains(down.position)) return@awaitEachGesture
            down.consume()
            feel.grab()
            held.at = d.at(down.position.x)
            drag(down.id) { change ->
                change.consume()
                held.at = d.at(change.position.x)
            }
            held.at?.let(now.onSeek)
            held.at = null
        }
    }
}

private fun DrawScope.radioCase(case: Color) {
    val r = CornerRadius(size.width * 0.06f)
    drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(0f, size.height * 0.014f), size, r)
    drawRoundRect(Brush.verticalGradient(listOf(case.lighter(0.16f), case, case.darker(0.32f))), cornerRadius = r)
    drawRoundRect(case.lighter(0.4f).copy(alpha = 0.35f), cornerRadius = r, style = Stroke(1.2.dp.toPx()))
}

private fun DrawScope.dialFace(d: Dial, face: Color, lit: Float) {
    val r = CornerRadius(size.width * 0.02f)
    drawRoundRect(face.darker(1f - 0.92f * lit), d.glass.topLeft, d.glass.size, r)
    // a lamp behind the glass
    drawRoundRect(Brush.radialGradient(listOf(face.lighter(0.45f).copy(alpha = lit), face.copy(alpha = 0f)), d.glass.center, d.glass.width * 0.56f), d.glass.topLeft, d.glass.size, r)
    drawRoundRect(Color.Black.copy(alpha = 0.5f), d.glass.topLeft, d.glass.size, r, style = Stroke(size.width * 0.008f))
}

/** minutes where a radio has its stations, and the song's loudness as the band between them */
private fun DrawScope.dialScale(d: Dial, mark: Color, scene: SkinScene, text: TextMeasurer) {
    val top = d.glass.top + d.glass.height * 0.30f
    val base = d.glass.top + d.glass.height * 0.80f
    val style = TextStyle(color = mark, fontFamily = SkinLook.family("condensed"), fontWeight = FontWeight.Bold, fontSize = (d.glass.height * 0.105f).toSp())
    val seconds = (scene.durationMs / 1000f).takeIf { it > 0 } ?: 240f
    val step = listOf(10, 15, 30, 60, 120, 300, 600, 1800, 3600).firstOrNull { seconds / it <= 9 } ?: 7200
    var s = 0
    while (s <= seconds) {
        val x = d.x(s / seconds)
        drawLine(mark, Offset(x, top), Offset(x, top + d.glass.height * 0.13f), size.width * 0.005f)
        if (s % (step * 2) == 0) {
            val label = text.measure(formatTimeMs(s * 1000L), style)
            drawText(label, topLeft = Offset((x - label.size.width / 2f).coerceIn(d.glass.left + 4f, d.glass.right - label.size.width - 4f), d.glass.top + d.glass.height * 0.08f))
        }
        for (i in 1 until 5) {
            val f = (s + step * i / 5f) / seconds
            if (f <= 1f) drawLine(mark.copy(alpha = mark.alpha * 0.55f), Offset(d.x(f), top), Offset(d.x(f), top + d.glass.height * 0.07f), size.width * 0.003f)
        }
        s += step
    }
    drawLine(mark, Offset(d.from, top), Offset(d.to, top), size.width * 0.004f)
    val bars = scene.wave.ifEmpty { List(56) { 0.3f } }
    val wide = (d.to - d.from) / bars.size
    bars.forEachIndexed { i, v ->
        val h = d.glass.height * 0.26f * v
        drawRect(mark.copy(alpha = mark.alpha * 0.32f), Offset(d.from + i * wide, base - h), Size(wide * 0.62f, h))
    }
}

/** the green tube old radios had: the shadow in it narrows as the sound gets louder */
private fun DrawScope.magicEye(d: Dial, level: Float) {
    val r = d.knobR * 0.86f
    drawCircle(Color(0xFF0A0A0A), r * 1.16f, d.eye)
    drawCircle(Color(0xFF06140C), r, d.eye)
    val dark = 150f - 138f * level.coerceIn(0f, 1f)
    val green = Color(0xFF4BFF9A)
    val box = Rect(d.eye, r * 0.92f)
    drawArc(Brush.radialGradient(listOf(green.copy(alpha = 0.95f), green.copy(alpha = 0.55f)), d.eye, r), 90f + dark / 2, 360f - dark, true, box.topLeft, box.size)
    drawCircle(Color(0xFF050505), r * 0.34f, d.eye)
    drawCircle(Color.White.copy(alpha = 0.10f), r, d.eye, style = Stroke(1.4.dp.toPx()))
}

private fun DrawScope.tuningKnob(d: Dial, turn: Float, case: Color) {
    val r = d.knobR
    shade(d.knob, r, 0.5f)
    drawCircle(Brush.linearGradient(listOf(case.lighter(0.55f), case.darker(0.2f)), d.knob - Offset(r, r), d.knob + Offset(r, r)), r, d.knob)
    for (i in 0 until 36) {
        val a = turn + i * PI.toFloat() / 18
        drawLine(Color.Black.copy(alpha = 0.30f), polar(d.knob, r * 0.90f, a), polar(d.knob, r * 0.99f, a), r * 0.035f)
    }
    drawCircle(Brush.linearGradient(listOf(case.lighter(0.38f), case.darker(0.05f)), d.knob - Offset(r, r), d.knob + Offset(r, r)), r * 0.80f, d.knob)
    val a = turn - PI.toFloat() / 2
    drawLine(Color.White.copy(alpha = 0.85f), polar(d.knob, r * 0.48f, a), polar(d.knob, r * 0.72f, a), r * 0.07f, StrokeCap.Round)
}
