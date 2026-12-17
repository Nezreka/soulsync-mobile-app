package net.ssync.app.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import net.ssync.app.games.GameInput.Companion.RETRO_A
import net.ssync.app.games.GameInput.Companion.RETRO_B
import net.ssync.app.games.GameInput.Companion.RETRO_DOWN
import net.ssync.app.games.GameInput.Companion.RETRO_L
import net.ssync.app.games.GameInput.Companion.RETRO_L2
import net.ssync.app.games.GameInput.Companion.RETRO_LEFT
import net.ssync.app.games.GameInput.Companion.RETRO_R
import net.ssync.app.games.GameInput.Companion.RETRO_R2
import net.ssync.app.games.GameInput.Companion.RETRO_RIGHT
import net.ssync.app.games.GameInput.Companion.RETRO_SELECT
import net.ssync.app.games.GameInput.Companion.RETRO_START
import net.ssync.app.games.GameInput.Companion.RETRO_UP
import net.ssync.app.games.GameInput.Companion.RETRO_X
import net.ssync.app.games.GameInput.Companion.RETRO_Y
import kotlin.math.hypot
import kotlin.math.min

/**
 * The on-screen controller for a phone with no controller: each console's
 * own buttons, laid out as on its pad and named as on it (SNES's coloured
 * A B X Y, PlayStation's shapes, Genesis's A B C, N64's C buttons...).
 * Each button sends the RetroPad bit that console's core reads for it
 * (fceumm, snes9x, mupen64plus-next, genesis plus gx, swanstation, dolphin,
 * flycast, beetle saturn...), so a touch press is the same as the console's
 * own button. Multi-touch: hold a direction and press two buttons at once.
 */

/** one face button: its label, its RetroPad bit, where it sits in the right cluster */
data class PadButton(val label: String, val bit: Int, val dx: Float, val dy: Float, val color: Long = 0xFFE8E8EE, val big: Boolean = false)

/** a stick sends axes: left stick 0/1, right stick 2/3 (N64's C buttons, GameCube's C stick) */
data class PadLayout(
    val dpad: Boolean = true,
    val leftStick: Boolean = false,
    /** small buttons that move the right stick fully (N64's C buttons) */
    val cButtons: Boolean = false,
    val faces: List<PadButton>,
    val shoulderLeft: List<Pair<String, Int>> = emptyList(),
    val shoulderRight: List<Pair<String, Int>> = emptyList(),
    val select: String? = "Select",
    val start: String? = "Start",
)

private const val RED = 0xFFE5484D
private const val YELLOW = 0xFFF5C451
private const val BLUE = 0xFF4C8DF6
private const val GREEN = 0xFF3FB27F
private const val PS_GREEN = 0xFF4FD1A5
private const val PS_RED = 0xFFF26B78
private const val PS_PINK = 0xFFE58FD0
private const val PS_BLUE = 0xFF7BA7F7

fun padLayoutFor(system: String): PadLayout = when (system.lowercase()) {
    "nes", "gb", "gbc" -> PadLayout(
        faces = listOf(PadButton("B", RETRO_B, -0.6f, 0.15f, RED), PadButton("A", RETRO_A, 0.6f, -0.15f, RED)),
    )
    "gba" -> PadLayout(
        faces = listOf(PadButton("B", RETRO_B, -0.6f, 0.15f), PadButton("A", RETRO_A, 0.6f, -0.15f)),
        shoulderLeft = listOf("L" to RETRO_L), shoulderRight = listOf("R" to RETRO_R),
    )
    "snes", "nds" -> PadLayout(
        faces = listOf(
            PadButton("X", RETRO_X, 0f, -0.75f, BLUE), PadButton("A", RETRO_A, 0.75f, 0f, RED),
            PadButton("B", RETRO_B, 0f, 0.75f, YELLOW), PadButton("Y", RETRO_Y, -0.75f, 0f, GREEN),
        ),
        shoulderLeft = listOf("L" to RETRO_L), shoulderRight = listOf("R" to RETRO_R),
    )
    "sms" -> PadLayout(
        faces = listOf(PadButton("1", RETRO_B, -0.6f, 0.1f), PadButton("2", RETRO_A, 0.6f, -0.1f)),
        select = null, start = "Pause",
    )
    "gg" -> PadLayout(
        faces = listOf(PadButton("1", RETRO_B, -0.6f, 0.1f), PadButton("2", RETRO_A, 0.6f, -0.1f)),
        select = null,
    )
    // genesis plus gx: RetroPad Y = A, B = B, A = C, L = X, X = Y, R = Z, Select = Mode
    "genesis", "segacd" -> PadLayout(
        faces = listOf(
            PadButton("A", RETRO_Y, -0.85f, 0.35f), PadButton("B", RETRO_B, 0f, 0.35f), PadButton("C", RETRO_A, 0.85f, 0.35f),
            PadButton("X", RETRO_L, -0.85f, -0.5f), PadButton("Y", RETRO_X, 0f, -0.5f), PadButton("Z", RETRO_R, 0.85f, -0.5f),
        ),
        select = "Mode",
    )
    // beetle saturn: B = A, A = B, R2 = C, Y = X, X = Y, L2 = Z
    "saturn" -> PadLayout(
        faces = listOf(
            PadButton("A", RETRO_B, -0.85f, 0.35f), PadButton("B", RETRO_A, 0f, 0.35f), PadButton("C", RETRO_R2, 0.85f, 0.35f),
            PadButton("X", RETRO_Y, -0.85f, -0.5f), PadButton("Y", RETRO_X, 0f, -0.5f), PadButton("Z", RETRO_L2, 0.85f, -0.5f),
        ),
        shoulderLeft = listOf("L" to RETRO_L), shoulderRight = listOf("R" to RETRO_R),
        select = null,
    )
    // beetle pce fast: A = I, B = II, Start = Run
    "pce" -> PadLayout(
        faces = listOf(PadButton("II", RETRO_B, -0.6f, 0.1f), PadButton("I", RETRO_A, 0.6f, -0.1f)),
        start = "Run",
    )
    "atari2600" -> PadLayout(
        faces = listOf(PadButton("Fire", RETRO_B, 0f, 0f, RED, big = true)),
        select = "Select", start = "Reset",
    )
    // mupen64plus-next: B = A, Y = B, L2 = Z, the right stick = C buttons
    "n64" -> PadLayout(
        dpad = false, leftStick = true, cButtons = true,
        faces = listOf(PadButton("A", RETRO_B, -0.35f, 0.55f, BLUE, big = true), PadButton("B", RETRO_Y, -0.95f, 0.05f, GREEN)),
        shoulderLeft = listOf("L" to RETRO_L, "Z" to RETRO_L2), shoulderRight = listOf("R" to RETRO_R),
        select = null,
    )
    "psx", "ps2", "ps3" -> PadLayout(
        leftStick = system != "psx",
        faces = listOf(
            PadButton("△", RETRO_X, 0f, -0.75f, PS_GREEN), PadButton("○", RETRO_A, 0.75f, 0f, PS_RED),
            PadButton("✕", RETRO_B, 0f, 0.75f, PS_BLUE), PadButton("□", RETRO_Y, -0.75f, 0f, PS_PINK),
        ),
        shoulderLeft = listOf("L1" to RETRO_L, "L2" to RETRO_L2), shoulderRight = listOf("R1" to RETRO_R, "R2" to RETRO_R2),
    )
    "psp" -> PadLayout(
        leftStick = true,
        faces = listOf(
            PadButton("△", RETRO_X, 0f, -0.75f, PS_GREEN), PadButton("○", RETRO_A, 0.75f, 0f, PS_RED),
            PadButton("✕", RETRO_B, 0f, 0.75f, PS_BLUE), PadButton("□", RETRO_Y, -0.75f, 0f, PS_PINK),
        ),
        shoulderLeft = listOf("L" to RETRO_L), shoulderRight = listOf("R" to RETRO_R),
    )
    // dolphin: B = A, Y = B, A = X, X = Y, R = Z, L2 / R2 = the triggers
    "gc" -> PadLayout(
        dpad = false, leftStick = true,
        faces = listOf(
            PadButton("A", RETRO_B, 0f, 0.1f, GREEN, big = true), PadButton("B", RETRO_Y, -0.85f, 0.6f, RED),
            PadButton("X", RETRO_A, 0.85f, -0.2f), PadButton("Y", RETRO_X, -0.15f, -0.85f),
        ),
        shoulderLeft = listOf("L" to RETRO_L2), shoulderRight = listOf("Z" to RETRO_R, "R" to RETRO_R2),
        select = null,
    )
    // rpcs3 / xemu / xenia take the RetroPad by position: A bottom, B right,
    // X left, Y top, LB / RB the shoulders, LT / RT the triggers
    "xbox", "xbox360" -> PadLayout(
        leftStick = true,
        faces = listOf(
            PadButton("Y", RETRO_X, 0f, -0.75f, YELLOW), PadButton("B", RETRO_A, 0.75f, 0f, RED),
            PadButton("A", RETRO_B, 0f, 0.75f, GREEN), PadButton("X", RETRO_Y, -0.75f, 0f, BLUE),
        ),
        shoulderLeft = listOf("LB" to RETRO_L, "LT" to RETRO_L2), shoulderRight = listOf("RB" to RETRO_R, "RT" to RETRO_R2),
        select = "Back",
    )
    // flycast: B = A, A = B, Y = X, X = Y, L2 / R2 = the triggers
    "dc" -> PadLayout(
        leftStick = true,
        faces = listOf(
            PadButton("Y", RETRO_X, 0f, -0.75f, YELLOW), PadButton("B", RETRO_A, 0.75f, 0f, BLUE),
            PadButton("A", RETRO_B, 0f, 0.75f, RED), PadButton("X", RETRO_Y, -0.75f, 0f, GREEN),
        ),
        shoulderLeft = listOf("L" to RETRO_L2), shoulderRight = listOf("R" to RETRO_R2),
        select = null,
    )
    else -> PadLayout(
        faces = listOf(
            PadButton("X", RETRO_X, 0f, -0.75f), PadButton("A", RETRO_A, 0.75f, 0f),
            PadButton("B", RETRO_B, 0f, 0.75f), PadButton("Y", RETRO_Y, -0.75f, 0f),
        ),
        shoulderLeft = listOf("L" to RETRO_L), shoulderRight = listOf("R" to RETRO_R),
    )
}

/** a place on screen a finger can be: a button (a bit), a dpad, a stick or a C button */
private sealed interface Region {
    val center: Offset
    val radius: Float
    data class Button(val bit: Int, val label: String, override val center: Offset, override val radius: Float, val color: Long, val pill: Boolean = false) : Region
    data class Dpad(override val center: Offset, override val radius: Float) : Region
    data class Stick(val right: Boolean, override val center: Offset, override val radius: Float) : Region
    data class CButton(val label: String, val axis: Int, val value: Int, override val center: Offset, override val radius: Float) : Region
}

private fun regions(layout: PadLayout, size: Size, density: Float): List<Region> {
    val w = size.width
    val h = size.height
    val unit = min(h * 0.11f, 64f * density)
    val out = mutableListOf<Region>()
    val leftCenter = Offset(unit * 2.4f, h - unit * 2.6f)
    val rightCenter = Offset(w - unit * 2.5f, h - unit * 2.6f)
    if (layout.leftStick) {
        val stickCenter = if (layout.dpad) Offset(leftCenter.x + unit * 0.4f, leftCenter.y - unit * 2.2f) else leftCenter
        out += Region.Stick(false, stickCenter, unit * 1.25f)
    }
    if (layout.dpad) out += Region.Dpad(leftCenter, unit * 1.45f)
    for (b in layout.faces) {
        val r = if (b.big) unit * 0.72f else unit * 0.56f
        out += Region.Button(b.bit, b.label, Offset(rightCenter.x + b.dx * unit * 1.25f, rightCenter.y + b.dy * unit * 1.25f), r, b.color)
    }
    if (layout.cButtons) {
        // N64's yellow C buttons, above the face buttons: each moves the right stick all the way
        val c = Offset(rightCenter.x + unit * 0.9f, rightCenter.y - unit * 2.1f)
        val d = unit * 0.62f
        out += Region.CButton("C▲", 3, -32767, Offset(c.x, c.y - d), unit * 0.38f)
        out += Region.CButton("C▼", 3, 32767, Offset(c.x, c.y + d), unit * 0.38f)
        out += Region.CButton("C◀", 2, -32767, Offset(c.x - d, c.y), unit * 0.38f)
        out += Region.CButton("C▶", 2, 32767, Offset(c.x + d, c.y), unit * 0.38f)
    }
    layout.shoulderLeft.forEachIndexed { i, (label, bit) ->
        out += Region.Button(bit, label, Offset(unit * (1.3f + i * 2.0f), unit * 0.95f), unit * 0.55f, 0xFFDADAE2, pill = true)
    }
    layout.shoulderRight.forEachIndexed { i, (label, bit) ->
        out += Region.Button(bit, label, Offset(w - unit * (1.3f + i * 2.0f), unit * 0.95f), unit * 0.55f, 0xFFDADAE2, pill = true)
    }
    val mid = w / 2f
    layout.select?.let { out += Region.Button(RETRO_SELECT, it, Offset(mid - unit * 1.1f, h - unit * 0.7f), unit * 0.42f, 0xFFB8B8C4, pill = true) }
    layout.start?.let { out += Region.Button(RETRO_START, it, Offset(mid + unit * 1.1f, h - unit * 0.7f), unit * 0.42f, 0xFFB8B8C4, pill = true) }
    return out
}

/** the dpad's bits for a finger at [p]: 8 ways, the middle dead */
private fun dpadBits(region: Region.Dpad, p: Offset): Int {
    val dx = p.x - region.center.x
    val dy = p.y - region.center.y
    val dead = region.radius * 0.22f
    var bits = 0
    if (dx < -dead && kotlin.math.abs(dy) < -dx * 2.4f) bits = bits or (1 shl RETRO_LEFT)
    if (dx > dead && kotlin.math.abs(dy) < dx * 2.4f) bits = bits or (1 shl RETRO_RIGHT)
    if (dy < -dead && kotlin.math.abs(dx) < -dy * 2.4f) bits = bits or (1 shl RETRO_UP)
    if (dy > dead && kotlin.math.abs(dx) < dy * 2.4f) bits = bits or (1 shl RETRO_DOWN)
    return bits
}

@Composable
fun TouchPad(layout: PadLayout, input: GameInput, modifier: Modifier = Modifier, opacity: Float = 0.55f) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current.density
    // what each finger holds, for drawing the pressed state
    val held = remember { mutableStateMapOf<PointerId, Region>() }
    val stickAt = remember { mutableStateMapOf<Boolean, Offset>() }
    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(layout) {
                val regs = regions(layout, Size(size.width.toFloat(), size.height.toFloat()), density)
                // a finger that started on a stick keeps it until it lifts, wherever it goes
                val stickOwner = mutableMapOf<PointerId, Region.Stick>()
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        var mask = 0
                        val axes = intArrayOf(0, 0, 0, 0)
                        var axesTouched = false
                        val now = mutableMapOf<PointerId, Region>()
                        for (c in event.changes) {
                            if (!c.pressed) {
                                stickOwner.remove(c.id)
                                continue
                            }
                            val p = c.position
                            val owned = stickOwner[c.id]
                            val hit: Region? = owned ?: regs
                                .filter { hypot(p.x - it.center.x, p.y - it.center.y) <= it.radius * (if (it is Region.Stick) 1.5f else 1.25f) }
                                .minByOrNull { hypot(p.x - it.center.x, p.y - it.center.y) - it.radius }
                            when (hit) {
                                is Region.Button -> mask = mask or (1 shl hit.bit)
                                is Region.Dpad -> mask = mask or dpadBits(hit, p)
                                is Region.Stick -> {
                                    if (owned == null && event.type == PointerEventType.Press) stickOwner[c.id] = hit
                                    val dx = ((p.x - hit.center.x) / hit.radius).coerceIn(-1f, 1f)
                                    val dy = ((p.y - hit.center.y) / hit.radius).coerceIn(-1f, 1f)
                                    val base = if (hit.right) 2 else 0
                                    axes[base] = GameInput.quantize(dx)
                                    axes[base + 1] = GameInput.quantize(dy)
                                    axesTouched = true
                                    stickAt[hit.right] = Offset(dx, dy)
                                }
                                is Region.CButton -> {
                                    axes[hit.axis] = hit.value
                                    axesTouched = true
                                }
                                null -> Unit
                            }
                            if (hit != null) {
                                now[c.id] = hit
                                if (held[c.id] != hit && hit !is Region.Stick) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                            c.consume()
                        }
                        if (stickOwner.isEmpty()) stickAt.clear()
                        held.keys.retainAll(now.keys)
                        held.putAll(now)
                        val was = input.touchMask.getAndSet(mask)
                        val wasAxes = input.touchAxes
                        input.touchAxes = if (axesTouched) axes else null
                        if (was != mask || !(wasAxes contentEquals input.touchAxes)) input.touched()
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val regs = regions(layout, size, density)
            val pressed = held.values.toSet()
            val paint = android.graphics.Paint().apply {
                isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            for (r in regs) {
                val on = r in pressed
                when (r) {
                    is Region.Button -> {
                        val fill = Color(r.color).copy(alpha = opacity * (if (on) 0.95f else 0.35f))
                        if (r.pill) {
                            drawRoundRect(
                                fill,
                                topLeft = Offset(r.center.x - r.radius * 1.5f, r.center.y - r.radius * 0.62f),
                                size = Size(r.radius * 3f, r.radius * 1.24f),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r.radius),
                            )
                        } else {
                            drawCircle(fill, r.radius, r.center)
                            drawCircle(Color.White.copy(alpha = opacity * 0.5f), r.radius, r.center, style = Stroke(2f * density))
                        }
                        paint.color = android.graphics.Color.argb((255 * opacity.coerceIn(0.35f, 1f)).toInt(), 255, 255, 255)
                        paint.textSize = r.radius * (if (r.pill) 0.62f else 0.78f)
                        drawContext.canvas.nativeCanvas.drawText(r.label, r.center.x, r.center.y + paint.textSize * 0.36f, paint)
                    }
                    is Region.Dpad -> {
                        val arm = r.radius * 0.36f
                        val fill = Color.White.copy(alpha = opacity * 0.3f)
                        drawRoundRect(fill, Offset(r.center.x - arm, r.center.y - r.radius), Size(arm * 2, r.radius * 2), androidx.compose.ui.geometry.CornerRadius(arm * 0.4f))
                        drawRoundRect(fill, Offset(r.center.x - r.radius, r.center.y - arm), Size(r.radius * 2, arm * 2), androidx.compose.ui.geometry.CornerRadius(arm * 0.4f))
                        if (on) drawCircle(Color.White.copy(alpha = opacity * 0.4f), arm * 1.1f, r.center)
                    }
                    is Region.Stick -> {
                        drawCircle(Color.White.copy(alpha = opacity * 0.18f), r.radius, r.center)
                        drawCircle(Color.White.copy(alpha = opacity * 0.4f), r.radius, r.center, style = Stroke(2f * density))
                        val k = stickAt[r.right] ?: Offset.Zero
                        drawCircle(Color.White.copy(alpha = opacity * 0.75f), r.radius * 0.42f, Offset(r.center.x + k.x * r.radius * 0.6f, r.center.y + k.y * r.radius * 0.6f))
                    }
                    is Region.CButton -> {
                        drawCircle(Color(YELLOW).copy(alpha = opacity * (if (on) 0.95f else 0.4f)), r.radius, r.center)
                        paint.color = android.graphics.Color.BLACK
                        paint.textSize = r.radius * 0.7f
                        drawContext.canvas.nativeCanvas.drawText(r.label.drop(1), r.center.x, r.center.y + paint.textSize * 0.36f, paint)
                    }
                }
            }
        }
    }
}
