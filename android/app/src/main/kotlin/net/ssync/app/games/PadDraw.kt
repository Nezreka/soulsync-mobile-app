package net.ssync.app.games

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import net.ssync.app.games.GameInput.Companion.RETRO_DOWN
import net.ssync.app.games.GameInput.Companion.RETRO_LEFT
import net.ssync.app.games.GameInput.Companion.RETRO_RIGHT
import net.ssync.app.games.GameInput.Companion.RETRO_UP
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * How the pad looks: each control drawn as the console's own, with some
 * depth (a shadow under it, light on its top edge), sunk and lit while
 * it's pressed. PlayStation's shapes are drawn, not typed, so they look
 * the same on every phone's font. [opacity] is the player's see-through
 * setting, applied to everything.
 */
internal class PadInk(density: Float) {
    val px = density
    val paint = android.graphics.Paint().apply {
        isAntiAlias = true
        textAlign = android.graphics.Paint.Align.CENTER
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
    }
}

/** what's held right now, for the pressed look */
internal data class PadPressed(
    val regions: Set<Region> = emptySet(),
    val dpad: Int = 0,
    /** each stick's knob, -1..1, by right */
    val knobs: Map<Boolean, Offset> = emptyMap(),
    /** a floating stick's centre while a thumb holds it, by right (px) */
    val anchors: Map<Boolean, Offset> = emptyMap(),
    /** sticks just clicked (L3 / R3), by right */
    val clicked: Set<Boolean> = emptySet(),
)

internal fun DrawScope.drawPadControls(
    regs: List<Region>,
    style: PadStyle,
    pressed: PadPressed,
    opacity: Float,
    ink: PadInk,
    turbo: Set<String> = emptySet(),
) {
    for (r in regs) {
        val on = r in pressed.regions
        when (r) {
            is Region.Button -> when (r.kind) {
                Region.Kind.Face -> drawFace(r, style, on, opacity, ink)
                Region.Kind.Bumper, Region.Kind.Trigger -> drawShoulder(r, on, opacity, ink)
                Region.Kind.System -> drawSystem(r, style, on, opacity, ink)
            }
            is Region.Dpad -> drawCross(r, style, pressed.dpad, opacity, ink)
            is Region.Stick -> drawStick(r, on, pressed.knobs[r.right] ?: Offset.Zero, pressed.anchors[r.right], r.right in pressed.clicked, opacity, ink)
            is Region.CButton -> drawCButton(r, on, opacity, ink)
        }
        if (r.id in turbo) drawTurboBadge(r, opacity, ink)
    }
}

private fun Color.lighter(k: Float) = lerp(this, Color.White, k)
private fun Color.darker(k: Float) = lerp(this, Color.Black, k)

/** the soft shadow a control casts on the picture: it reads on a bright game */
private fun DrawScope.shadow(center: Offset, radius: Float, opacity: Float, ink: PadInk) {
    drawCircle(
        Brush.radialGradient(
            listOf(Color.Black.copy(alpha = 0.45f * opacity), Color.Transparent),
            center + Offset(0f, 2.5f * ink.px), radius * 1.22f,
        ),
        radius * 1.22f, center + Offset(0f, 2.5f * ink.px),
    )
}

/** a convex cap: light from the top left, darker to its edge */
private fun capBrush(base: Color, center: Offset, radius: Float, on: Boolean, opacity: Float): Brush {
    val a = opacity * (if (on) 0.98f else 0.72f)
    val top = if (on) base.darker(0.12f) else base.lighter(0.32f)
    val edge = if (on) base.darker(0.35f) else base.darker(0.22f)
    return Brush.radialGradient(
        listOf(top.copy(alpha = a), base.copy(alpha = a), edge.copy(alpha = a)),
        center + Offset(-radius * 0.3f, -radius * 0.35f), radius * 1.6f,
    )
}

private fun DrawScope.glow(center: Offset, radius: Float, tint: Color, opacity: Float) {
    drawCircle(
        Brush.radialGradient(listOf(tint.copy(alpha = 0.55f * opacity), Color.Transparent), center, radius * 1.55f),
        radius * 1.55f, center,
    )
}

private fun DrawScope.label(text: String, at: Offset, size: Float, color: Color, ink: PadInk) {
    ink.paint.textSize = size
    ink.paint.color = android.graphics.Color.argb(
        (color.alpha * 255).toInt(), (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt(),
    )
    drawContext.canvas.nativeCanvas.drawText(text, at.x, at.y + size * 0.36f, ink.paint)
}

private fun DrawScope.drawFace(r: Region.Button, style: PadStyle, on: Boolean, opacity: Float, ink: PadInk) {
    val base = Color(r.color)
    val k = if (on) 0.92f else 1f
    val rad = r.radius * k
    val c = r.center
    val tint = r.ink?.let { Color(it) } ?: base
    if (on) glow(c, r.radius, tint, opacity) else shadow(c, r.radius, opacity, ink)
    when (r.shape) {
        FaceShape.Round -> {
            drawCircle(capBrush(base, c, rad, on, opacity), rad, c)
            drawCircle(Color.White.copy(alpha = opacity * (if (on) 0.5f else 0.28f)), rad, c, style = Stroke(1.4f * ink.px))
        }
        // GameCube's X and Y: a bean curled round A, X upright on its right, Y lying on top
        FaceShape.KidneyRight, FaceShape.KidneyTop -> {
            val upright = r.shape == FaceShape.KidneyRight
            val long = rad * 1.25f
            val thick = rad * 0.82f
            val size = if (upright) Size(thick * 2f, long * 2f) else Size(long * 2f, thick * 2f)
            val tl = Offset(c.x - size.width / 2f, c.y - size.height / 2f)
            rotate(if (upright) -12f else 12f, c) {
                drawRoundRect(capBrush(base, c, long, on, opacity), tl, size, CornerRadius(thick))
                drawRoundRect(Color.White.copy(alpha = opacity * 0.3f), tl, size, CornerRadius(thick), style = Stroke(1.4f * ink.px))
            }
        }
    }
    val letterInk = when {
        r.ink != null -> Color(r.ink).copy(alpha = opacity.coerceIn(0.55f, 1f))
        base.luminance() > 0.55f -> Color(0xFF15171F).copy(alpha = opacity.coerceIn(0.55f, 1f))
        else -> Color.White.copy(alpha = opacity.coerceIn(0.55f, 1f))
    }
    if (style == PadStyle.PlayStation && r.label in PS_SYMBOLS) {
        drawPsSymbol(r.label, c, rad * 0.46f, letterInk, rad * 0.14f)
    } else {
        val size = rad * (if (r.label.length > 2) 0.5f else 0.8f)
        label(r.label, c, size, letterInk, ink)
    }
}

private val PS_SYMBOLS = setOf("△", "○", "✕", "□")

/** PlayStation's four shapes, as lines */
private fun DrawScope.drawPsSymbol(symbol: String, c: Offset, s: Float, color: Color, w: Float) {
    val stroke = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (symbol) {
        "△" -> drawPath(Path().apply {
            moveTo(c.x, c.y - s); lineTo(c.x + s * 0.95f, c.y + s * 0.68f); lineTo(c.x - s * 0.95f, c.y + s * 0.68f); close()
        }, color, style = stroke)
        "○" -> drawCircle(color, s * 0.92f, c, style = stroke)
        "✕" -> {
            drawLine(color, Offset(c.x - s * 0.8f, c.y - s * 0.8f), Offset(c.x + s * 0.8f, c.y + s * 0.8f), w, StrokeCap.Round)
            drawLine(color, Offset(c.x + s * 0.8f, c.y - s * 0.8f), Offset(c.x - s * 0.8f, c.y + s * 0.8f), w, StrokeCap.Round)
        }
        "□" -> drawRect(color, Offset(c.x - s * 0.78f, c.y - s * 0.78f), Size(s * 1.56f, s * 1.56f), style = stroke)
    }
}

/**
 * a bumper you press is a slim pill along the pad's top edge; a trigger you
 * pull is a tall dome, darker, with grip ridges across it, so the two read
 * apart at a glance (L1 against L2, LB against LT)
 */
private fun DrawScope.drawShoulder(r: Region.Button, on: Boolean, opacity: Float, ink: PadInk) {
    val trigger = r.kind == Region.Kind.Trigger
    val base = if (trigger) Color(0xFF2A2C34) else Color(0xFF41444F)
    val k = if (on) 0.94f else 1f
    val hw = r.halfWidth * k
    val c = r.center
    // the bumper's pill is thinner than its touch area; the trigger fills it
    val hh = r.radius * k * (if (trigger) 1f else 0.72f)
    val tl = Offset(c.x - hw, c.y - hh)
    val size = Size(hw * 2f, hh * 2f)
    val shape = Path().apply {
        if (trigger) {
            addRoundRect(
                RoundRect(
                    tl.x, tl.y, tl.x + size.width, tl.y + size.height,
                    topLeftCornerRadius = CornerRadius(hw * 0.7f, hh * 1.1f),
                    topRightCornerRadius = CornerRadius(hw * 0.7f, hh * 1.1f),
                    bottomRightCornerRadius = CornerRadius(hh * 0.25f),
                    bottomLeftCornerRadius = CornerRadius(hh * 0.25f),
                ),
            )
        } else {
            addRoundRect(RoundRect(tl.x, tl.y, tl.x + size.width, tl.y + size.height, CornerRadius(hh)))
        }
    }
    if (on) glow(c, r.radius * 1.3f, Color.White, opacity * 0.6f) else shadow(c, r.radius * 1.2f, opacity, ink)
    drawPath(
        shape,
        Brush.verticalGradient(
            listOf(base.lighter(if (on) 0.05f else 0.3f).copy(alpha = opacity * 0.88f), base.darker(0.3f).copy(alpha = opacity * 0.88f)),
            tl.y, tl.y + size.height,
        ),
    )
    if (trigger) {
        // grip ridges across the lower half, under the label
        clipPath(shape) {
            for (i in 0 until 3) {
                val y = c.y + hh * (0.38f + i * 0.2f)
                drawLine(
                    Color.Black.copy(alpha = opacity * 0.35f), Offset(c.x - hw * 0.62f, y), Offset(c.x + hw * 0.62f, y),
                    strokeWidth = 1.4f * ink.px,
                )
                drawLine(
                    Color.White.copy(alpha = opacity * 0.1f), Offset(c.x - hw * 0.62f, y + 1.2f * ink.px), Offset(c.x + hw * 0.62f, y + 1.2f * ink.px),
                    strokeWidth = 1f * ink.px,
                )
            }
        }
    }
    drawPath(shape, Color.White.copy(alpha = opacity * (if (on) 0.55f else 0.3f)), style = Stroke(1.3f * ink.px))
    val labelAt = if (trigger) Offset(c.x, c.y - hh * 0.18f) else c
    label(r.label, labelAt, (if (trigger) hh * 0.62f else hh * 0.95f), Color.White.copy(alpha = opacity.coerceIn(0.55f, 1f)), ink)
}

/** Select / Start: Nintendo's small slanted rubber pills, everyone else's flat ones */
private fun DrawScope.drawSystem(r: Region.Button, style: PadStyle, on: Boolean, opacity: Float, ink: PadInk) {
    val slanted = style == PadStyle.Famicom || style == PadStyle.GameBoy || style == PadStyle.Snes
    val base = if (style == PadStyle.Snes || style == PadStyle.GameBoy) Color(0xFF8E8A9C) else Color(0xFF2E3038)
    val c = r.center
    val hw = r.halfWidth * (if (on) 0.94f else 1f)
    val hh = r.radius * (if (slanted) 0.62f else 0.86f)
    val tl = Offset(c.x - hw, c.y - hh)
    val size = Size(hw * 2f, hh * 2f)
    rotate(if (slanted) -18f else 0f, c) {
        drawRoundRect(Color.Black.copy(alpha = opacity * 0.35f), tl + Offset(0f, 2f * ink.px), size, CornerRadius(hh))
        drawRoundRect(
            Brush.verticalGradient(
                listOf(base.lighter(if (on) 0.0f else 0.25f).copy(alpha = opacity * 0.88f), base.darker(0.2f).copy(alpha = opacity * 0.88f)),
                tl.y, tl.y + size.height,
            ),
            tl, size, CornerRadius(hh),
        )
        drawRoundRect(Color.White.copy(alpha = opacity * (if (on) 0.6f else 0.28f)), tl, size, CornerRadius(hh), style = Stroke(1.2f * ink.px))
        label(r.label.uppercase(), c, hh * (if (r.label.length > 5) 0.72f else 0.85f), Color.White.copy(alpha = opacity.coerceIn(0.55f, 1f)), ink)
    }
}

/** the cross: a solid body with an arrow on each arm and a dimple in the middle, the pressed arms lit */
private fun DrawScope.drawCross(r: Region.Dpad, style: PadStyle, bits: Int, opacity: Float, ink: PadInk) {
    val c = r.center
    val arm = r.radius * 0.36f
    val len = r.radius
    val body = when (style) {
        PadStyle.Snes, PadStyle.GameBoy -> Color(0xFF55525E)
        PadStyle.GameCube -> Color(0xFF6B6F7A)
        else -> Color(0xFF26282F)
    }
    val corner = CornerRadius(arm * 0.35f)
    val cross = Path().apply {
        addRoundRect(RoundRect(c.x - arm, c.y - len, c.x + arm, c.y + len, corner))
        addRoundRect(RoundRect(c.x - len, c.y - arm, c.x + len, c.y + arm, corner))
    }
    drawPath(cross, Color.Black.copy(alpha = opacity * 0.4f), style = Stroke(5f * ink.px))
    drawPath(
        cross,
        Brush.radialGradient(
            listOf(body.lighter(0.3f).copy(alpha = opacity * 0.82f), body.copy(alpha = opacity * 0.82f), body.darker(0.3f).copy(alpha = opacity * 0.82f)),
            c + Offset(-len * 0.2f, -len * 0.25f), len * 1.5f,
        ),
    )
    val lit = Color.White.copy(alpha = opacity * 0.55f)
    val armLen = len - arm
    fun litArm(bit: Int, tl: Offset, size: Size) {
        if ((bits and (1 shl bit)) != 0) drawRoundRect(lit, tl, size, corner)
    }
    litArm(RETRO_UP, Offset(c.x - arm, c.y - len), Size(arm * 2, armLen))
    litArm(RETRO_DOWN, Offset(c.x - arm, c.y + arm), Size(arm * 2, armLen))
    litArm(RETRO_LEFT, Offset(c.x - len, c.y - arm), Size(armLen, arm * 2))
    litArm(RETRO_RIGHT, Offset(c.x + arm, c.y - arm), Size(armLen, arm * 2))
    drawPath(cross, Color.White.copy(alpha = opacity * 0.26f), style = Stroke(1.3f * ink.px))
    // an arrow pressed into each arm, and the dimple
    val arrow = Color.White.copy(alpha = opacity * 0.5f)
    val tip = len - arm * 0.45f
    val a = arm * 0.42f
    for (k in 0 until 4) {
        val ang = k * PI.toFloat() / 2f
        val dir = Offset(cos(ang), sin(ang))
        val side = Offset(-dir.y, dir.x)
        val t = c + dir * tip
        val b = c + dir * (tip - a * 1.2f)
        drawPath(Path().apply {
            moveTo(t.x, t.y); lineTo(b.x + side.x * a, b.y + side.y * a); lineTo(b.x - side.x * a, b.y - side.y * a); close()
        }, arrow)
    }
    drawCircle(Color.Black.copy(alpha = opacity * 0.28f), arm * 0.55f, c)
}

/** a stick: its gate (eight sided on N64 and GameCube) and the cap where your thumb has it */
private fun DrawScope.drawStick(r: Region.Stick, on: Boolean, knob: Offset, anchor: Offset?, clicked: Boolean, opacity: Float, ink: PadInk) {
    val c = anchor ?: r.center
    val gateFill = Color.Black.copy(alpha = opacity * (if (on) 0.42f else 0.3f))
    val gateLine = Color.White.copy(alpha = opacity * (if (on) 0.6f else 0.32f))
    if (r.octagon) {
        val gate = Path().apply {
            for (k in 0 until 8) {
                val ang = (k * 45f + 22.5f) * PI.toFloat() / 180f
                val p = c + Offset(cos(ang), sin(ang)) * r.radius
                if (k == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
            }
            close()
        }
        drawPath(gate, gateFill)
        drawPath(gate, gateLine, style = Stroke(1.5f * ink.px))
    } else {
        drawCircle(gateFill, r.radius, c)
        drawCircle(gateLine, r.radius, c, style = Stroke(1.5f * ink.px))
    }
    val capR = r.radius * (if (r.yellow) 0.4f else 0.46f)
    val at = c + Offset(knob.x * r.radius * 0.58f, knob.y * r.radius * 0.58f)
    val base = if (r.yellow) Color(YELLOW) else Color(0xFF3B3E48)
    shadow(at, capR, opacity, ink)
    if (clicked) glow(at, capR, Color.White, opacity)
    drawCircle(capBrush(base, at, capR, on && !clicked, opacity.coerceAtLeast(0.45f)), capR, at)
    // the grip rings
    val ring = Color.White.copy(alpha = opacity * 0.2f)
    drawCircle(ring, capR * 0.72f, at, style = Stroke(1.2f * ink.px))
    drawCircle(ring, capR * 0.45f, at, style = Stroke(1.2f * ink.px))
    drawCircle(Color.White.copy(alpha = opacity * (if (on) 0.6f else 0.35f)), capR, at, style = Stroke(1.3f * ink.px))
}

/** N64's yellow C buttons, an arrow on each */
private fun DrawScope.drawCButton(r: Region.CButton, on: Boolean, opacity: Float, ink: PadInk) {
    val c = r.center
    val rad = r.radius * (if (on) 0.92f else 1f)
    if (on) glow(c, r.radius, Color(YELLOW), opacity) else shadow(c, r.radius, opacity, ink)
    drawCircle(capBrush(Color(YELLOW), c, rad, on, opacity), rad, c)
    drawCircle(Color.White.copy(alpha = opacity * 0.3f), rad, c, style = Stroke(1.2f * ink.px))
    val dir = when {
        r.axis == 3 && r.value < 0 -> Offset(0f, -1f)
        r.axis == 3 -> Offset(0f, 1f)
        r.value < 0 -> Offset(-1f, 0f)
        else -> Offset(1f, 0f)
    }
    val side = Offset(-dir.y, dir.x)
    val s = rad * 0.42f
    val t = c + dir * s
    val b = c - dir * (s * 0.6f)
    drawPath(Path().apply {
        moveTo(t.x, t.y); lineTo(b.x + side.x * s, b.y + side.y * s); lineTo(b.x - side.x * s, b.y - side.y * s); close()
    }, Color(0xFF3A2A00).copy(alpha = opacity.coerceIn(0.5f, 1f)))
}

/** a small T on a turbo button */
private fun DrawScope.drawTurboBadge(r: Region, opacity: Float, ink: PadInk) {
    val at = Offset(r.center.x + r.halfWidth * 0.72f, r.center.y - r.radius * 0.72f)
    val br = 7f * ink.px
    drawCircle(Color(0xFFFF7A1A).copy(alpha = opacity.coerceAtLeast(0.6f)), br, at)
    label("T", at, br * 1.25f, Color.White, ink)
}
