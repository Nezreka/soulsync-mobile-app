package net.ssync.app.player.skins

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import net.ssync.player.skins.VuNeedle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal fun Modifier.drawWithContentThen(then: ContentDrawScope.() -> Unit): Modifier = drawWithContent {
    drawContent()
    then()
}

internal fun Color.lighter(k: Float): Color = lerp(this, Color.White.copy(alpha = alpha), k)
internal fun Color.darker(k: Float): Color = lerp(this, Color.Black.copy(alpha = alpha), k)

internal fun polar(center: Offset, radius: Float, angle: Float): Offset = Offset(center.x + radius * cos(angle), center.y + radius * sin(angle))

/** a soft shadow under something round, [reach] times its size */
internal fun DrawScope.shade(center: Offset, radius: Float, strength: Float = 0.5f, reach: Float = 1.14f) {
    val r = radius * reach
    drawCircle(Brush.radialGradient(0.80f to Color.Black.copy(alpha = strength), 1f to Color.Transparent, center = center, radius = r), r, center)
}

/** a screw head */
internal fun DrawScope.screw(at: Offset, r: Float, metal: Color, turn: Float) {
    drawCircle(metal.darker(0.35f), r, at)
    drawCircle(Brush.linearGradient(listOf(metal.lighter(0.35f), metal.darker(0.15f)), at - Offset(r, r), at + Offset(r, r)), r * 0.86f, at)
    drawLine(metal.darker(0.6f), polar(at, r * 0.7f, turn), polar(at, -r * 0.7f, turn), r * 0.24f, StrokeCap.Round)
}

/** where a needle at 0 and at 1 points: 45 degrees to either side of straight up */
private const val VU_FROM = (-PI / 2 - PI / 4).toFloat()
private const val VU_SWEEP = (PI / 2).toFloat()

/**
 * one vu meter in [box]: the printed scale (its marks are where a real one has
 * them), the red end, and the needle at [level], 0 to 1.
 */
internal fun DrawScope.vuMeter(box: Rect, level: Float, face: Color, mark: Color, needle: Color, text: TextMeasurer, style: TextStyle, name: String) {
    val r = CornerRadius(box.height * 0.07f)
    drawRoundRect(Brush.verticalGradient(listOf(face.lighter(0.16f), face, face.darker(0.14f)), box.top, box.bottom), box.topLeft, box.size, r)
    // on a narrow face the scale is smaller, its ends stay on it
    val reach = minOf(box.height * 0.80f, (box.width / 2 - box.height * 0.08f) / (1.16f * cos(PI.toFloat() / 4)))
    val low = box.bottom + box.height * 0.10f - (box.height * 0.80f - reach) * 0.4f
    // a tall face has room to spare above the scale: the dial goes up, and the dark cover a real one has goes below it
    val lift = ((low - reach * 1.22f - box.top - box.height * 0.13f) * 0.5f).takeIf { it > box.height * 0.1f } ?: 0f
    val hub = Offset(box.center.x, low - lift)
    fun at(k: Double) = VU_FROM + VU_SWEEP * k.toFloat()
    val arc = Rect(hub, reach)
    val deg = 180f / PI.toFloat()
    val zero = at(VuNeedle.ZERO_AT)
    val line = box.height * 0.016f
    drawArc(mark, at(0.0) * deg, (zero - at(0.0)) * deg, false, arc.topLeft, arc.size, style = Stroke(line))
    drawArc(needle, zero * deg, (at(1.0) - zero) * deg, false, arc.topLeft, arc.size, style = Stroke(line * 3.2f))
    for (db in VuNeedle.MARKS) {
        val a = at(VuNeedle.mark(db))
        val c = if (db >= 0) needle else mark
        drawLine(c, polar(hub, reach, a), polar(hub, reach * 1.07f, a), line * 1.2f)
        val label = text.measure(if (db > 0) "+$db" else "${kotlin.math.abs(db)}", style.copy(color = c, fontSize = (box.height * 0.075f).toSp()))
        val p = polar(hub, reach * 1.16f, a)
        drawText(label, topLeft = Offset(p.x - label.size.width / 2f, p.y - label.size.height / 2f))
    }
    // on a tall face the dial is small, and so is what's drawn inside it: the letters were half behind the cap
    val big = if (lift > 0f) reach / 0.80f else box.height
    val cap = big * 0.17f
    val vu = text.measure("VU", style.copy(color = mark, fontSize = (big * 0.13f).toSp()))
    drawText(vu, topLeft = Offset(box.center.x - vu.size.width / 2f, if (lift > 0f) hub.y - reach + big * 0.12f else maxOf(box.top + box.height * 0.52f, hub.y - reach + box.height * 0.12f)))
    val side = text.measure(name, style.copy(color = mark.copy(alpha = mark.alpha * 0.7f), fontSize = (box.height * 0.075f).toSp()))
    if (lift == 0f) drawText(side, topLeft = Offset(box.left + box.width * 0.05f, box.bottom - side.size.height - box.height * 0.05f))
    drawContextClip(box) {
        val a = at(level.toDouble())
        val from = polar(hub, reach * 0.16f, a)
        val to = polar(hub, reach * 1.04f, a)
        val fall = Offset(box.width * 0.012f, box.height * 0.02f)
        drawLine(Color.Black.copy(alpha = 0.22f), from + fall, to + fall, box.height * 0.018f, StrokeCap.Round)
        drawLine(needle, from, to, box.height * 0.014f, StrokeCap.Round)
        drawCircle(mark.darker(0.2f), cap, hub)
        if (lift > 0f) {
            // the cap sits on the cover
            val top = minOf(box.bottom - lift, hub.y + cap * 0.4f)
            val tall = box.bottom - top
            clipPath(Path().apply { addRoundRect(RoundRect(box, r)) }) { drawRect(mark.darker(0.2f), Offset(box.left, top), Size(box.width, tall)) }
            val on = text.measure(name, style.copy(color = face.copy(alpha = face.alpha * 0.75f), fontSize = (box.height * 0.075f).toSp()))
            drawText(on, topLeft = Offset(box.left + box.width * 0.05f, top + (tall - on.size.height) / 2f))
        }
    }
    // glass
    drawRoundRect(Brush.linearGradient(0f to Color.White.copy(alpha = 0.20f), 0.38f to Color.White.copy(alpha = 0.03f), 1f to Color.Transparent, start = box.topLeft, end = box.bottomRight), box.topLeft, box.size, r)
    drawRoundRect(Color.Black.copy(alpha = 0.35f), box.topLeft, box.size, r, style = Stroke(line * 1.4f))
}

internal inline fun DrawScope.drawContextClip(box: Rect, draw: DrawScope.() -> Unit) {
    drawContext.canvas.save()
    drawContext.canvas.clipRect(box.left, box.top, box.right, box.bottom)
    draw()
    drawContext.canvas.restore()
}

internal fun Rect.size() = Size(width, height)
