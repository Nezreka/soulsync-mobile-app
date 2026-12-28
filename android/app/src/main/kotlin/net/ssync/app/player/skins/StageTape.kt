package net.ssync.app.player.skins

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.player.skins.TapeReels
import kotlin.math.PI
import kotlin.math.atan2

/** one whole turn of a reel by finger is this much of the song */
private const val WIND_MS = 8_000f

/**
 * turn a reel with a finger to wind the tape. it only takes a finger that
 * starts on a reel, so a swipe beside one still turns the page.
 */
@Composable
internal fun Modifier.windable(scene: SkinScene, held: Held, turn: Turning, perTurnMs: Float = WIND_MS, reels: (Size) -> List<Pair<Offset, Float>>): Modifier {
    val now by rememberUpdatedState(scene)
    val feel = rememberFeel()
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!now.live || now.durationMs <= 0L) return@awaitEachGesture
            val on = reels(Size(size.width.toFloat(), size.height.toFloat())).firstOrNull { (c, r) -> (down.position - c).getDistance() <= r } ?: return@awaitEachGesture
            var way = down.position
            var place = now.progress()
            var moved = false
            var knock = 0f
            drag(down.id) { change ->
                if (!moved && (change.position - down.position).getDistance() < viewConfiguration.touchSlop) return@drag
                if (!moved) feel.grab()
                moved = true
                change.consume()
                val by = turned(way - on.first, change.position - on.first)
                way = change.position
                turn.angle += by
                place = (place + by / (2 * PI.toFloat()) * perTurnMs / now.durationMs).coerceIn(0f, 1f)
                held.at = place
                knock += kotlin.math.abs(by)
                if (knock > PI.toFloat() / 4) {
                    knock = 0f
                    feel.tick()
                }
            }
            held.at = null
            if (moved) now.onSeek(place)
        }
    }
}

private fun turned(from: Offset, to: Offset): Float {
    val d = atan2(to.y, to.x) - atan2(from.y, from.x)
    return when {
        d > PI -> d - 2 * PI.toFloat()
        d < -PI -> d + 2 * PI.toFloat()
        else -> d
    }
}

/** two meters side by side, real left and right */
@Composable
internal fun MeterPair(scene: SkinScene, clock: SkinClock, modifier: Modifier, face: Color, mark: Color, needle: Color) {
    val text = rememberTextMeasurer(cacheSize = 32)
    val style = remember { TextStyle(fontFamily = SkinLook.family("condensed"), fontWeight = FontWeight.Bold) }
    val ink = scene.look.on(face, mark)
    Canvas(modifier) {
        clock.frame
        val gap = size.width * 0.03f
        val wide = (size.width - gap) / 2
        vuMeter(Rect(Offset.Zero, Size(wide, size.height)), clock.left.at.toFloat(), face, ink, needle, text, style, "LEFT")
        vuMeter(Rect(Offset(wide + gap, 0f), Size(wide, size.height)), clock.right.at.toFloat(), face, ink, needle, text, style, "RIGHT")
    }
}

/** a cassette with its two meters. the tape is where the song is, and a reel can be wound with a finger */
@Composable
internal fun CassetteStage(scene: SkinScene, clock: SkinClock, modifier: Modifier) {
    val look = scene.look
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val wide = minOf(maxWidth, maxHeight * 1.06f)
        val left = maxHeight - wide / SHELL - wide * 0.05f
        val meters = left >= wide * 0.21f
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Cassette(scene, clock, Modifier.width(wide).aspectRatio(SHELL))
            if (meters) {
                Spacer(Modifier.height(wide * 0.05f))
                MeterPair(
                    scene, clock, Modifier.width(wide).height(minOf(wide * 0.30f, left)),
                    face = look.part("label", "#E9E4D6"), mark = look.part("pen", "#24242B"), needle = look.part("lines", "#C24B2E"),
                )
            }
        }
    }
}

private const val SHELL = 1.57f

private class Shell(s: Size) {
    val w = s.width
    val h = s.height
    val label = Rect(w * 0.055f, h * 0.075f, w * 0.945f, h * 0.73f)
    val window = Rect(w * 0.235f, h * 0.36f, w * 0.765f, h * 0.60f)
    val left = Offset(w * 0.325f, h * 0.48f)
    val right = Offset(w * 0.675f, h * 0.48f)
    val hub = w * 0.047f
    val full = w * 0.148f
}

@Composable
private fun Cassette(scene: SkinScene, clock: SkinClock, modifier: Modifier) {
    val look = scene.look
    val held = remember { Held() }
    val left = remember { Turning() }
    val right = remember { Turning(0.4f) }
    val label = look.part("label", "#E9E4D6")
    val pen = look.on(label, look.part("pen", "#24242B"))
    BoxWithConstraints(
        modifier
            .tap(scene.touch, if (scene.playing) "Pause" else "Play") { scene.onPlay(!scene.playing) }
            .windable(scene, held, left) { s -> Shell(s).let { listOf(it.left to it.full, it.right to it.full) } },
    ) {
        val at = held.at ?: scene.progress()
        val wide = maxWidth
        Canvas(Modifier.fillMaxSize()) { shell(Shell(size), look) }
        Canvas(Modifier.fillMaxSize()) {
            val s = Shell(size)
            val spent = TapeReels.left(at.toDouble(), s.hub.toDouble(), s.full.toDouble()).toFloat()
            val wound = TapeReels.right(at.toDouble(), s.hub.toDouble(), s.full.toDouble()).toFloat()
            val tape = s.w * 0.13f
            window(s, look, spent, wound, left.to(clock.turned, TapeReels.speed(spent.toDouble(), tape.toDouble()).toFloat()), right.to(clock.turned, TapeReels.speed(wound.toDouble(), tape.toDouble()).toFloat()))
        }
        Column(Modifier.offset(maxWidth * 0.15f, maxHeight * 0.095f).width(maxWidth * 0.74f)) {
            Text(scene.title, color = pen, fontFamily = SkinLook.family("hand"), fontWeight = FontWeight.Bold, fontSize = (wide.value * 0.050f).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(scene.artist, color = pen.copy(alpha = 0.8f), fontFamily = SkinLook.family("hand"), fontSize = (wide.value * 0.036f).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun DrawScope.shell(s: Shell, look: SkinLook) {
    val body = look.part("shell", "#1E2024")
    val r = CornerRadius(s.w * 0.028f)
    drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(s.w * 0.006f, s.h * 0.02f), Size(s.w, s.h), r)
    drawRoundRect(Brush.verticalGradient(listOf(body.lighter(0.14f), body, body.darker(0.22f))), cornerRadius = r)
    drawRoundRect(body.lighter(0.30f).copy(alpha = 0.5f), cornerRadius = r, style = Stroke(1.2.dp.toPx()))
    val foot = Path().apply {
        moveTo(s.w * 0.20f, s.h)
        lineTo(s.w * 0.235f, s.h * 0.80f)
        lineTo(s.w * 0.765f, s.h * 0.80f)
        lineTo(s.w * 0.80f, s.h)
        close()
    }
    drawPath(foot, Brush.verticalGradient(listOf(body.lighter(0.20f), body.darker(0.05f)), s.h * 0.8f, s.h))
    drawPath(foot, body.darker(0.4f), style = Stroke(1.dp.toPx()))
    for (x in listOf(0.30f, 0.70f)) drawCircle(Color.Black.copy(alpha = 0.65f), s.w * 0.014f, Offset(s.w * x, s.h * 0.90f))
    for (x in listOf(0.41f, 0.59f)) drawRoundRect(Color.Black.copy(alpha = 0.65f), Offset(s.w * x - s.w * 0.013f, s.h * 0.88f), Size(s.w * 0.026f, s.h * 0.045f), CornerRadius(3f))
    listOf(Offset(0.03f, 0.05f), Offset(0.97f, 0.05f), Offset(0.03f, 0.95f), Offset(0.97f, 0.95f)).forEachIndexed { i, p ->
        screw(Offset(s.w * p.x, s.h * p.y), s.w * 0.014f, body.lighter(0.5f), 0.5f + i)
    }
    paperLabel(s, look)
}

private fun DrawScope.paperLabel(s: Shell, look: SkinLook) {
    val paper = look.part("label", "#E9E4D6")
    val lines = look.part("lines", "#C24B2E")
    val box = s.label
    val r = CornerRadius(s.w * 0.018f)
    drawRoundRect(Brush.verticalGradient(listOf(paper.lighter(0.10f), paper, paper.darker(0.05f)), box.top, box.bottom), box.topLeft, box.size, r)
    // the ruled lines you write on, then the coloured bands around the window
    for (y in listOf(0.235f, 0.325f)) drawLine(lines.copy(alpha = 0.45f), Offset(s.w * 0.15f, s.h * y), Offset(s.w * 0.92f, s.h * y), 1.dp.toPx())
    listOf(0.42f to 1f, 0.50f to 0.7f, 0.58f to 0.42f).forEach { (y, a) ->
        drawRect(lines.copy(alpha = a * lines.alpha), Offset(box.left, s.h * y), Size(box.width, s.h * 0.055f))
    }
    val a = Rect(Offset(s.w * 0.075f, s.h * 0.115f), Size(s.w * 0.055f, s.w * 0.055f))
    drawRoundRect(lines, a.topLeft, a.size, CornerRadius(s.w * 0.008f))
    val on = look.on(lines, paper)
    val m = a.center
    val k = a.width * 0.30f
    drawPath(
        Path().apply {
            moveTo(m.x - k, m.y + k)
            lineTo(m.x, m.y - k)
            lineTo(m.x + k, m.y + k)
            moveTo(m.x - k * 0.55f, m.y + k * 0.25f)
            lineTo(m.x + k * 0.55f, m.y + k * 0.25f)
        },
        on, style = Stroke(a.width * 0.11f, cap = StrokeCap.Round),
    )
}

private fun DrawScope.window(s: Shell, look: SkinLook, spent: Float, wound: Float, a: Float, b: Float) {
    val glass = look.part("window", "#0B0C0E")
    val reel = look.part("reel", "#F1EFEA")
    val r = CornerRadius(s.w * 0.02f)
    drawRoundRect(glass, s.window.topLeft, s.window.size, r)
    drawContextClip(s.window) {
        for ((c, wide) in listOf(s.left to spent, s.right to wound)) {
            drawCircle(Color(0xFF3B2417), wide, c)
            var ring = wide
            while (ring > s.hub * 1.25f) {
                drawCircle(Color.White.copy(alpha = 0.055f), ring, c, style = Stroke(s.w * 0.0022f))
                ring -= s.w * 0.007f
            }
        }
    }
    hub(s.left, s.hub, reel, a)
    hub(s.right, s.hub, reel, b)
    drawRoundRect(Brush.linearGradient(0f to Color.White.copy(alpha = 0.18f), 0.4f to Color.Transparent, start = s.window.topLeft, end = s.window.bottomRight), s.window.topLeft, s.window.size, r)
    drawRoundRect(Color.Black.copy(alpha = 0.45f), s.window.topLeft, s.window.size, r, style = Stroke(1.4.dp.toPx()))
}

/** the hole a pencil fits in, with its six teeth */
private fun DrawScope.hub(c: Offset, r: Float, color: Color, turn: Float) {
    drawCircle(color.darker(0.25f), r * 1.16f, c)
    drawCircle(color, r * 1.08f, c)
    drawCircle(Color(0xFF0A0A0B), r * 0.72f, c)
    for (i in 0 until 6) {
        val a = turn + i * PI.toFloat() / 3
        drawLine(color, polar(c, r * 0.80f, a), polar(c, r * 0.46f, a), r * 0.20f, StrokeCap.Butt)
    }
}

/** a studio machine: two big reels, the heads, the meters */
@Composable
internal fun ReelStage(scene: SkinScene, clock: SkinClock, modifier: Modifier) {
    val look = scene.look
    val held = remember { Held() }
    val left = remember { Turning() }
    val right = remember { Turning(0.7f) }
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .aspectRatio(0.98f)
                .tap(scene.touch, if (scene.playing) "Pause" else "Play") { scene.onPlay(!scene.playing) }
                .windable(scene, held, left) { s -> listOf(Offset(s.width * 0.26f, s.width * 0.265f) to s.width * 0.23f, Offset(s.width * 0.74f, s.width * 0.265f) to s.width * 0.23f) },
        ) {
            val at = held.at ?: scene.progress()
            Canvas(Modifier.fillMaxSize()) {
                machine(look)
                val r = size.width * 0.23f
                val hub = r * 0.34f
                val spent = TapeReels.left(at.toDouble(), hub.toDouble(), r * 0.94).toFloat()
                val wound = TapeReels.right(at.toDouble(), hub.toDouble(), r * 0.94).toFloat()
                val a = Offset(size.width * 0.26f, size.width * 0.265f)
                val b = Offset(size.width * 0.74f, size.width * 0.265f)
                tapePath(look, a, b, spent, wound)
                val run = size.width * 0.19f
                bigReel(a, r, hub, spent, left.to(clock.turned, TapeReels.speed(spent.toDouble(), run.toDouble()).toFloat()), look)
                bigReel(b, r, hub, wound, right.to(clock.turned, TapeReels.speed(wound.toDouble(), run.toDouble()).toFloat()), look)
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                MeterPair(
                    scene, clock, Modifier.offset(maxWidth * 0.06f, maxHeight * 0.685f).width(maxWidth * 0.88f).height(maxHeight * 0.265f),
                    face = look.part("face", "#F4EBCF"), mark = look.part("mark", "#26221B"), needle = look.part("needle", "#D6402B"),
                )
            }
        }
    }
}

private fun DrawScope.machine(look: SkinLook) {
    val plate = look.part("plate", "#A9ADB3")
    val r = CornerRadius(size.width * 0.045f)
    drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(0f, size.height * 0.012f), size, r)
    drawRoundRect(Brush.linearGradient(listOf(plate.lighter(0.18f), plate, plate.darker(0.18f))), cornerRadius = r)
    // brushed metal
    var y = 0f
    while (y < size.height) {
        drawLine(Color.White.copy(alpha = 0.025f), Offset(size.width * 0.012f, y), Offset(size.width * 0.988f, y), 1f)
        y += size.height * 0.011f
    }
    drawRoundRect(plate.lighter(0.4f).copy(alpha = 0.4f), cornerRadius = r, style = Stroke(1.dp.toPx()))
    listOf(0.035f to 0.035f, 0.965f to 0.035f, 0.035f to 0.965f, 0.965f to 0.965f).forEachIndexed { i, (x, v) ->
        screw(Offset(size.width * x, size.height * v), size.width * 0.012f, plate.lighter(0.3f), i * 0.8f)
    }
}

/** the tape from reel to reel, over the rollers and past the heads */
private fun DrawScope.tapePath(look: SkinLook, a: Offset, b: Offset, spent: Float, wound: Float) {
    val w = size.width
    val tape = look.part("tape", "#4A2C1C")
    val metal = look.part("reel", "#E3E5E8")
    val y = w * 0.585f
    val from = Offset(w * 0.20f, y)
    val to = Offset(w * 0.80f, y)
    val line = w * 0.008f
    drawLine(tape, a + Offset(-spent * 0.92f, spent * 0.38f), from - Offset(w * 0.018f, 0f), line)
    drawLine(tape, from + Offset(0f, w * 0.018f), to + Offset(0f, w * 0.018f), line)
    drawLine(tape, b + Offset(wound * 0.92f, wound * 0.38f), to + Offset(w * 0.018f, 0f), line)
    for (p in listOf(from, to)) {
        drawCircle(metal.darker(0.45f), w * 0.022f, p)
        drawCircle(metal, w * 0.014f, p)
    }
    val heads = Rect(Offset(w * 0.36f, w * 0.545f), Size(w * 0.28f, w * 0.062f))
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF3A3C41), Color(0xFF17181A)), heads.top, heads.bottom), heads.topLeft, heads.size, CornerRadius(w * 0.012f))
    for (i in 0..2) drawRoundRect(metal.darker(0.12f), Offset(heads.left + heads.width * (0.12f + i * 0.29f), heads.top + heads.height * 0.30f), Size(heads.width * 0.18f, heads.height * 0.70f), CornerRadius(w * 0.004f))
}

private fun DrawScope.bigReel(c: Offset, r: Float, hub: Float, tape: Float, turn: Float, look: SkinLook) {
    val metal = look.part("reel", "#E3E5E8")
    shade(c, r, 0.40f)
    drawCircle(metal.darker(0.55f).copy(alpha = 0.55f), r, c)
    drawCircle(look.part("tape", "#4A2C1C"), tape, c)
    var ring = tape
    while (ring > hub) {
        drawCircle(Color.White.copy(alpha = 0.05f), ring, c, style = Stroke(1f))
        ring -= r * 0.035f
    }
    // three arms and a rim, the tape shows between them
    val flange = Path().apply {
        fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
        addOval(Rect(c, r))
        for (i in 0 until 3) {
            val a = turn + i * 2 * PI.toFloat() / 3
            addPath(opening(c, r * 0.90f, hub * 1.20f, a, 0.80f))
        }
    }
    drawPath(flange, Brush.linearGradient(listOf(metal.lighter(0.25f), metal, metal.darker(0.28f)), c - Offset(r, r), c + Offset(r, r)))
    drawCircle(metal.darker(0.35f), r, c, style = Stroke(r * 0.014f))
    drawCircle(Brush.linearGradient(listOf(metal.lighter(0.3f), metal.darker(0.35f)), c - Offset(hub, hub), c + Offset(hub, hub)), hub * 0.74f, c)
    drawCircle(Color(0xFF101113), hub * 0.26f, c)
    for (i in 0 until 3) {
        val a = turn + i * 2 * PI.toFloat() / 3 + 1.05f
        drawLine(Color(0xFF101113), polar(c, hub * 0.26f, a), polar(c, hub * 0.46f, a), hub * 0.12f, StrokeCap.Round)
    }
}

/** the hole between two arms of a reel: a slice of the ring from [inner] to [outer], [half] radians to each side of [a] */
private fun opening(c: Offset, outer: Float, inner: Float, a: Float, half: Float) = Path().apply {
    val deg = 180f / PI.toFloat()
    // the arms are the same width all along, so the slice narrows towards the hub
    val near = half * 0.62f
    arcTo(Rect(c, outer), (a - half) * deg, 2 * half * deg, true)
    arcTo(Rect(c, inner), (a + near) * deg, -2 * near * deg, false)
    close()
}
