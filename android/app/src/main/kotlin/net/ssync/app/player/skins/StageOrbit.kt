package net.ssync.app.player.skins

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.player.AudioSpectrumBus
import net.ssync.player.skins.Ring
import net.ssync.player.skins.SnowField
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

private const val RING = 0.395f

/** a round cover with the song as a ring around it, and what you hear as rays. drag the ring to go somewhere */
@Composable
internal fun OrbitStage(scene: SkinScene, clock: SkinClock, modifier: Modifier) {
    val held = remember { Held() }
    val bands = remember { FloatArray(AudioSpectrumBus.BAND_COUNT) }
    val trace = remember { FloatArray(AudioSpectrumBus.WAVE_COUNT) }
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(1f).ringDrag(scene, held), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                clock.frame
                if (scene.live && clock.pace > 0f) AudioSpectrumBus.sampleFrame(true, clock.turned, 0.016f, bands, trace)
                rays(bands, clock.pace, scene.look.accent)
                ring(held.at ?: scene.progress(), scene.look, held.at != null)
            }
            SceneArt(
                scene,
                Modifier.fillMaxSize(0.66f).shadow(20.dp, CircleShape).clip(CircleShape)
                    .tap(scene.touch, if (scene.playing) "Pause" else "Play") { scene.onPlay(!scene.playing) },
                maxPx = 720,
            )
        }
    }
}

@Composable
private fun Modifier.ringDrag(scene: SkinScene, held: Held): Modifier {
    val now by rememberUpdatedState(scene)
    val feel = rememberFeel()
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val c = Offset(size.width / 2f, size.height / 2f)
            fun on(p: Offset) = Ring.progress((p.x - c.x).toDouble(), (p.y - c.y).toDouble()).toFloat()
            if (!now.live || abs((down.position - c).getDistance() - size.width * RING) > 26.dp.toPx()) return@awaitEachGesture
            down.consume()
            feel.grab()
            var at = on(down.position)
            held.at = at
            drag(down.id) { change ->
                change.consume()
                at = Ring.drag(at.toDouble(), on(change.position).toDouble()).toFloat()
                held.at = at
            }
            held.at = null
            now.onSeek(at)
        }
    }
}

private fun DrawScope.rays(bands: FloatArray, pace: Float, color: Color) {
    val n = 96
    val inner = size.width * (RING + 0.026f)
    val room = size.width * (0.5f - RING - 0.03f)
    for (i in 0 until n) {
        // bass at the top on both sides, treble at the bottom
        val side = if (i < n / 2) i else n - 1 - i
        val v = bands[(side * 2 * bands.size / n).coerceAtMost(bands.size - 1)] * pace
        val a = -PI.toFloat() / 2 + (i + 0.5f) * 2 * PI.toFloat() / n
        drawLine(color.copy(alpha = 0.30f + 0.70f * v), polar(center, inner, a), polar(center, inner + room * (0.06f + 0.94f * v), a), size.width * 0.0085f, StrokeCap.Round)
    }
}

private fun DrawScope.ring(at: Float, look: SkinLook, held: Boolean) {
    val r = size.width * RING
    val box = Offset(center.x - r, center.y - r)
    val wide = size.width * 0.014f
    drawCircle(look.faint, r, style = Stroke(wide))
    drawArc(look.accent, -90f, 360f * at, false, box, Size(r * 2, r * 2), style = Stroke(wide, cap = StrokeCap.Round))
    val knob = polar(center, r, Ring.angle(at.toDouble()).toFloat())
    drawCircle(look.accent.copy(alpha = 0.3f), size.width * if (held) 0.045f else 0f, knob)
    drawCircle(look.ink, size.width * 0.021f, knob)
}

/** the title as big as it fits, filling with colour as the song goes on */
@Composable
internal fun TypeStage(scene: SkinScene, modifier: Modifier) {
    val look = scene.look
    val text = rememberTextMeasurer(cacheSize = 4)
    BoxWithConstraints(modifier.tap(scene.touch, "Visuals", scene.onTap), contentAlignment = Alignment.CenterStart) {
        val small = maxHeight < 260.dp
        Column(Modifier.fillMaxSize()) {
            Canvas(Modifier.weight(1f).fillMaxWidth()) {
                val style = TextStyle(fontFamily = look.font, fontWeight = if (look.skin.font == "mono") FontWeight.Bold else FontWeight.Black)
                val laid = biggest(text, scene.title, style, size)
                val top = Offset(0f, (size.height - laid.size.height) / 2f)
                drawText(laid, look.ink.copy(alpha = 0.26f), top)
                drawText(laid, look.accent, top, filled(laid, scene.progress()))
            }
            Row(Modifier.fillMaxWidth().height(if (small) 40.dp else 64.dp), verticalAlignment = Alignment.CenterVertically) {
                val shape = RoundedCornerShape(look.skin.corner.dp)
                SceneArt(scene, Modifier.size(if (small) 40.dp else 64.dp).clip(shape), maxPx = 240)
                Spacer(Modifier.width(14.dp))
                Text(scene.artist, color = look.ink, fontFamily = look.font, fontWeight = FontWeight.Bold, fontSize = if (small) 13.sp else 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun DrawScope.drawText(laid: TextLayoutResult, color: Color, at: Offset, part: Path? = null) {
    if (part == null) return drawText(laid, color, at)
    drawContext.canvas.save()
    drawContext.canvas.translate(at.x, at.y)
    drawContext.canvas.clipPath(part)
    drawText(laid, color)
    drawContext.canvas.restore()
}

/** the biggest letters that keep every word whole and the title inside */
private fun DrawScope.biggest(text: TextMeasurer, title: String, style: TextStyle, room: Size): TextLayoutResult {
    val wide = Constraints(maxWidth = room.width.toInt().coerceAtLeast(1))
    val longest = title.split(' ').maxByOrNull { it.length }.orEmpty()
    fun lay(sp: Float) = text.measure(title, style.copy(fontSize = sp.sp, lineHeight = (sp * 0.98f).sp), constraints = wide, skipCache = true)
    var low = 14f
    var high = 150f
    repeat(9) {
        val sp = (low + high) / 2
        val word = text.measure(longest, style.copy(fontSize = sp.sp), maxLines = 1, softWrap = false, skipCache = true).size.width
        if (word <= room.width && lay(sp).size.height <= room.height) low = sp else high = sp
    }
    // a very long word or title is allowed to break at the smallest size
    return lay(low)
}

/** the part of the title that has played: whole lines, then into the next */
private fun filled(laid: TextLayoutResult, progress: Float): Path = Path().apply {
    val lines = laid.lineCount
    val total = (0 until lines).sumOf { (laid.getLineRight(it) - laid.getLineLeft(it)).toDouble() }.toFloat()
    var left = total * progress.coerceIn(0f, 1f)
    for (i in 0 until lines) {
        val wide = laid.getLineRight(i) - laid.getLineLeft(i)
        val take = minOf(left, wide)
        if (take > 0f) addRect(androidx.compose.ui.geometry.Rect(laid.getLineLeft(i), laid.getLineTop(i), laid.getLineLeft(i) + take, laid.getLineBottom(i)))
        left -= take
        if (left <= 0f) break
    }
}

/** the cover in a snow globe. shake the phone, or stir it with a finger */
@Composable
internal fun GlobeStage(scene: SkinScene, clock: SkinClock, modifier: Modifier) {
    val look = scene.look
    val snow = remember { SnowField() }
    var frame by remember { mutableFloatStateOf(0f) }
    val tilt = rememberTilt(scene.live) { x, y -> snow.stir(x, y) }
    if (scene.live) {
        LaunchedEffect(Unit) {
            var last = 0L
            while (true) withFrameNanos { now ->
                if (last != 0L) snow.step((now - last) / 1e9f, tilt.x, tilt.y, ((clock.left.at + clock.right.at) / 2).toFloat() * clock.pace)
                last = now
                frame = (frame + 1f) % 10_000f
            }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.aspectRatio(0.90f).tap(scene.touch, "Visuals", scene.onTap).stirred(snow, scene.live), contentAlignment = Alignment.TopCenter) {
            val wide = maxWidth
            Canvas(Modifier.fillMaxSize()) { globeBase(look.part("base", "#4A2F1C")) }
            Box(Modifier.size(wide * 0.92f), contentAlignment = Alignment.Center) {
                SceneArt(scene, Modifier.fillMaxSize(0.97f).clip(CircleShape))
                Canvas(Modifier.fillMaxSize()) {
                    frame
                    glass(snow, look.part("snow", "#FFFFFF"))
                }
            }
            Text(
                scene.title,
                color = look.on(look.part("base", "#4A2F1C"), Color(0xFFF3DFA8)),
                fontFamily = SkinLook.family("script"),
                fontWeight = FontWeight.Bold,
                fontSize = (wide.value * 0.056f).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.52f).height(wide * 0.105f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Modifier.stirred(snow: SnowField, on: Boolean): Modifier = if (!on) this else pointerInput(snow) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        // up and down stirs. sideways stays the page's swipe
        var last = down.position
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            val by = change.position - last
            last = change.position
            if (hypot(by.x, by.y) > 1f) snow.stir(by.x / size.width * 1.6f, by.y / size.width * 1.6f)
        }
    }
}

private fun DrawScope.globeBase(wood: Color) {
    val w = size.width
    val h = size.height
    val top = h * 0.78f
    val base = Path().apply {
        moveTo(w * 0.25f, top)
        lineTo(w * 0.75f, top)
        lineTo(w * 0.84f, h * 0.985f)
        lineTo(w * 0.16f, h * 0.985f)
        close()
    }
    drawOval(Color.Black.copy(alpha = 0.35f), Offset(w * 0.12f, h * 0.955f), Size(w * 0.76f, h * 0.045f))
    drawPath(base, Brush.horizontalGradient(listOf(wood.darker(0.3f), wood.lighter(0.18f), wood, wood.darker(0.4f)), w * 0.16f, w * 0.84f))
    drawRoundRect(Color(0xFFC9A24A), Offset(w * 0.17f, h * 0.955f), Size(w * 0.66f, h * 0.012f), CornerRadius(4f))
}

private fun DrawScope.glass(snow: SnowField, white: Color) {
    val r = size.width / 2
    drawCircle(Brush.radialGradient(0.62f to Color.Transparent, 0.90f to Color.Black.copy(alpha = 0.20f), 1f to Color.Black.copy(alpha = 0.52f)), r * 0.97f)
    for (i in 0 until snow.count) {
        drawCircle(white.copy(alpha = 0.55f + 0.30f * snow.size[i]), r * 0.0105f * snow.size[i], Offset(center.x + snow.x[i] * r * 0.95f, center.y + snow.y[i] * r * 0.95f))
    }
    drawCircle(Color.White.copy(alpha = 0.34f), r * 0.975f, style = Stroke(1.6.dp.toPx()))
    val lamp = Offset(center.x - r * 0.42f, center.y - r * 0.50f)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.46f), Color.Transparent), lamp, r * 0.40f), r * 0.40f, lamp)
    drawArc(Color.White.copy(alpha = 0.26f), 20f, 56f, false, Offset(center.x - r * 0.86f, center.y - r * 0.86f), Size(r * 1.72f, r * 1.72f), style = Stroke(r * 0.028f, cap = StrokeCap.Round))
}
