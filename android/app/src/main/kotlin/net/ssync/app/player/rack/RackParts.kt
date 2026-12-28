package net.ssync.app.player.rack

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import net.ssync.app.player.skins.SkinLook
import net.ssync.app.player.skins.rememberFeel
import net.ssync.app.player.skins.remote
import net.ssync.app.player.skins.screw
import net.ssync.app.player.skins.shade

/** what the stack is made of */
@Immutable
internal class RackLook(look: SkinLook) {
    val metal = look.part("metal", "#C9CCD1")
    val glow = look.part("glow", "#5CF0D2")
    val warn = look.part("warn", "#FF7A4D")
    val wood = look.part("wood", "#5A3820")
    val face = look.part("face", "#F4E6BE")
    val mark = look.on(face, look.part("mark", "#2A1F16"))
    val needle = look.part("needle", "#C9301E")
    val key = look.part("key", "#D9DCE0")
    val ink = look.on(metal, look.part("print", "#2B2E34"))
    val keyInk = look.on(key, look.part("print", "#2B2E34"))
    val glass = Color(0xFF05080A)
}

internal val LocalRack = staticCompositionLocalOf<RackLook> { error("no rack here") }

@Composable
internal fun Print(text: String, modifier: Modifier = Modifier, size: Float = 8.5f, color: Color = LocalRack.current.ink) =
    Text(text, modifier, color = color, fontSize = size.sp, lineHeight = (size + 1).sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp, maxLines = 1, softWrap = false)

/** one device of the stack: a brushed plate with a screw in each corner */
@Composable
internal fun Plate(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val r = LocalRack.current
    Box(
        modifier.drawWithCache {
            val d = 1.dp.toPx()
            val fine = java.util.Random(7)
            // the lines a brush left, the same every time
            val lines = FloatArray((size.height / d).toInt().coerceAtLeast(1)) { fine.nextFloat() * 0.07f }
            onDrawBehind {
                drawRect(Color.Black.copy(alpha = 0.5f), Offset(0f, size.height), Size(size.width, 2 * d))
                drawRect(Brush.verticalGradient(listOf(lerp(r.metal, Color.White, 0.22f), r.metal, lerp(r.metal, Color.Black, 0.13f))))
                for (i in lines.indices) drawRect(if (i % 2 == 0) Color.White.copy(alpha = lines[i]) else Color.Black.copy(alpha = lines[i]), Offset(0f, i * d), Size(size.width, d))
                drawRect(Brush.horizontalGradient(0f to Color.White.copy(alpha = 0.12f), 0.3f to Color.Transparent, 0.62f to Color.White.copy(alpha = 0.16f), 1f to Color.Black.copy(alpha = 0.08f)))
                drawRect(Color.White.copy(alpha = 0.5f), size = Size(size.width, d))
                drawRect(Color.Black.copy(alpha = 0.4f), Offset(0f, size.height - d), Size(size.width, d))
                for ((i, at) in listOf(Offset(7 * d, 7 * d), Offset(size.width - 7 * d, 7 * d), Offset(7 * d, size.height - 7 * d), Offset(size.width - 7 * d, size.height - 7 * d)).withIndex()) screw(at, 3.2f * d, r.metal, 0.6f + i * 1.1f)
            }
        }.padding(horizontal = 14.dp, vertical = 8.dp),
        content = content,
    )
}

/** a key that goes down a little. [on]: its lamp */
@Composable
internal fun RackKey(label: String, icon: ImageVector?, modifier: Modifier, on: Boolean? = null, print: String? = null, faint: Boolean = false, onClick: () -> Unit) {
    val r = LocalRack.current
    val feel = rememberFeel()
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    Box(
        modifier.drawBehind {
            val d = 1.dp.toPx()
            val c = CornerRadius(3 * d, 3 * d)
            drawRoundRect(Color.Black.copy(alpha = 0.55f), Offset(-d, -d), Size(size.width + 2 * d, size.height + 2 * d), c)
            val top = if (down) d else 0f
            drawRoundRect(Brush.verticalGradient(if (down) listOf(lerp(r.key, Color.Black, 0.16f), r.key) else listOf(lerp(r.key, Color.White, 0.5f), r.key, lerp(r.key, Color.Black, 0.18f))), Offset(0f, top), Size(size.width, size.height - top), c)
            if (on != null) {
                val at = Offset(size.width - 6 * d, 6 * d)
                if (on) drawCircle(r.glow.copy(alpha = 0.35f), 4.5f * d, at)
                drawCircle(if (on) r.glow else lerp(r.glow, Color.Black, 0.75f), 2 * d, at)
            }
        }.semantics { contentDescription = label; if (on != null) stateDescription = if (on) "On" else "Off" }
            .clickable(touch, null, role = Role.Button) { feel.tick(); onClick() },
        contentAlignment = Alignment.Center,
    ) {
        val ink = r.keyInk.copy(alpha = if (faint) 0.35f else 1f)
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), ink)
        if (print != null) Print(print, color = ink)
    }
}

private const val FROM = 135f
private const val SWEEP = 270f

/**
 * a knob from seven o'clock round to five. a finger takes it round, or up and
 * down: a small one can't be turned any other way. [middle]: it clicks there
 */
@Composable
internal fun RackKnob(label: String, at: Float, side: Dp, modifier: Modifier = Modifier, middle: Boolean = false, says: (Float) -> String = { "${(it * 100).roundToInt()}" }, onDone: () -> Unit = {}, onTurn: (Float) -> Unit) {
    val r = LocalRack.current
    val feel = rememberFeel()
    val now by rememberUpdatedState(at)
    val turn by rememberUpdatedState(onTurn)
    val done by rememberUpdatedState(onDone)
    var held by remember { mutableStateOf(false) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(side)
                .semantics { contentDescription = label; stateDescription = says(now); progressBarRangeInfo = ProgressBarRangeInfo(now, 0f..1f); setProgress { turn(it.coerceIn(0f, 1f)); done(); true } }
                .remote(grabs = true, onHeld = { held = it; if (!it) done() }) { by -> feel.tick(); turn((now + by / 40f).coerceIn(0f, 1f)) }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        held = true
                        val c = Offset(size.width / 2f, size.height / 2f)
                        var v = now
                        var last = down.position
                        var step = (v * 40).roundToInt()
                        val far = hypot(down.position.x - c.x, down.position.y - c.y)
                        // on the rim of a big one it goes round with the finger
                        val round = far > size.width * 0.24f && size.width > 72.dp.toPx()
                        drag(down.id) { ch ->
                            ch.consume()
                            val p = ch.position
                            v = if (round) {
                                var by = atan2(p.y - c.y, p.x - c.x) - atan2(last.y - c.y, last.x - c.x)
                                if (by > PI) by -= (2 * PI).toFloat()
                                if (by < -PI) by += (2 * PI).toFloat()
                                v + by / (SWEEP * PI.toFloat() / 180)
                            } else v + ((p.x - last.x) - (p.y - last.y)) / 170.dp.toPx()
                            v = v.coerceIn(0f, 1f)
                            last = p
                            val s = (v * 40).roundToInt()
                            if (s != step) { step = s; feel.tick() }
                            turn(if (middle && kotlin.math.abs(v - 0.5f) < 0.02f) 0.5f else v)
                        }
                        held = false
                        done()
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) { knob(r, at, middle) }
            if (held) Print(says(at), Modifier.align(Alignment.TopCenter).offset(y = (-13).dp).drawBehind { drawRoundRect(Color.Black.copy(alpha = 0.8f), Offset(-6f, -3f), Size(size.width + 12f, size.height + 6f), CornerRadius(6f)) }, 10f, Color.White)
        }
        Print(label.uppercase(), Modifier.padding(top = 2.dp), if (side > 72.dp) 9f else 7.5f)
    }
}

private fun DrawScope.knob(r: RackLook, at: Float, middle: Boolean) {
    val R = size.minDimension / 2
    // marks round it, lit as far as it's turned
    val n = if (R > 36.dp.toPx()) 31 else 11
    for (i in 0 until n) {
        val k = i / (n - 1f)
        val a = (FROM + SWEEP * k) * PI.toFloat() / 180
        val lit = if (middle) (k in minOf(at, 0.5f) - 0.01f..maxOf(at, 0.5f) + 0.01f) else k <= at + 0.005f && at > 0.004f
        val way = Offset(cos(a), sin(a))
        drawLine(if (lit) lerp(r.glow, r.ink, 0.15f) else r.ink.copy(alpha = 0.45f), center + way * (R * 0.89f), center + way * (R * 0.99f), R * 0.045f)
    }
    val k = R * 0.8f
    shade(center, k, 0.55f)
    drawCircle(Brush.verticalGradient(listOf(lerp(r.key, Color.White, 0.55f), lerp(r.key, Color.Black, 0.4f)), center.y - k, center.y + k), k, center)
    val turn = (FROM + SWEEP * at) * PI.toFloat() / 180
    for (i in 0 until 40) { val a = turn + i * PI.toFloat() / 20; val w = Offset(cos(a), sin(a)); drawLine(Color.Black.copy(alpha = 0.25f), center + w * (k * 0.9f), center + w * (k * 0.99f), k * 0.035f) }
    val f = k * 0.82f
    // turned metal: the light stands still while it goes round. where a sweep
    // meets itself is a thin bright line, so that's where it's brightest
    rotate(47f) { drawCircle(Brush.sweepGradient(0f to lerp(r.key, Color.White, 0.7f), 0.14f to lerp(r.key, Color.Black, 0.1f), 0.37f to lerp(r.key, Color.Black, 0.2f), 0.5f to lerp(r.key, Color.White, 0.6f), 0.65f to lerp(r.key, Color.Black, 0.1f), 0.87f to lerp(r.key, Color.Black, 0.12f), 1f to lerp(r.key, Color.White, 0.7f), center = center), f, center) }
    drawCircle(Color.Black.copy(alpha = 0.25f), f, center, style = Stroke(R * 0.015f))
    val way = Offset(cos(turn), sin(turn))
    drawLine(r.needle, center + way * (f * 0.5f), center + way * (f * 0.93f), R * 0.065f)
}
