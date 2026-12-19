package net.ssync.app.games

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay
import net.ssync.app.games.GameInput.Companion.RETRO_DOWN
import net.ssync.app.games.GameInput.Companion.RETRO_LEFT
import net.ssync.app.games.GameInput.Companion.RETRO_RIGHT
import net.ssync.app.games.GameInput.Companion.RETRO_UP

/**
 * The on-screen controller for a phone with no controller: each console's
 * whole pad (PadConsoles.kt), laid out for the window (PadPlan.kt) or where
 * you put it (PadCustom.kt), drawn as the console's own (PadDraw.kt). Each
 * button sends the RetroPad bit that console's core reads for it, so a
 * touch press is the same as the console's own button. Multi-touch: hold a
 * direction and press two buttons at once, or roll a thumb onto two.
 */

/** the dpad's bits for a finger at [p]: 8 ways (or 4 without [diagonals]), the middle dead */
internal fun dpadBits(region: Region.Dpad, p: Offset, diagonals: Boolean = true): Int {
    val dx = p.x - region.center.x
    val dy = p.y - region.center.y
    val dead = region.radius * 0.22f
    if (!diagonals) {
        if (kotlin.math.abs(dx) < dead && kotlin.math.abs(dy) < dead) return 0
        return if (kotlin.math.abs(dx) >= kotlin.math.abs(dy)) {
            1 shl (if (dx < 0) RETRO_LEFT else RETRO_RIGHT)
        } else {
            1 shl (if (dy < 0) RETRO_UP else RETRO_DOWN)
        }
    }
    var bits = 0
    if (dx < -dead && kotlin.math.abs(dy) < -dx * 2.4f) bits = bits or (1 shl RETRO_LEFT)
    if (dx > dead && kotlin.math.abs(dy) < dx * 2.4f) bits = bits or (1 shl RETRO_RIGHT)
    if (dy < -dead && kotlin.math.abs(dx) < -dy * 2.4f) bits = bits or (1 shl RETRO_UP)
    if (dy > dead && kotlin.math.abs(dx) < dy * 2.4f) bits = bits or (1 shl RETRO_DOWN)
    return bits
}

/**
 * the face buttons a thumb at [p] presses: the one under it, and a
 * neighbour too when the thumb is on the gap between them (B and Y at once
 * on a SNES pad, as a thumb rolls across the real buttons)
 */
internal fun faceButtonsAt(regions: List<Region>, p: Offset, hit: Region.Button): List<Region.Button> {
    if (hit.kind != Region.Kind.Face) return listOf(hit)
    val others = regions.filterIsInstance<Region.Button>().filter {
        it !== hit && it.kind == Region.Kind.Face && it.edgeDistance(p) <= it.radius * 0.16f
    }
    return listOf(hit) + others
}

/** a quick touch on a stick, barely moved: it's pressed down (L3 / R3) */
internal fun isStickTap(heldMs: Long, travel: Float, radius: Float): Boolean = heldMs in 1..230 && travel < radius * 0.22f

/** turbo presses and releases a held button this many times a second */
internal const val TURBO_HZ = 15

/**
 * The pad, drawn and touched where [plan] puts it (dp; this box fills the
 * window). Every finger is its own: hold the stick and press two buttons at
 * once. A tick on each press and each new dpad direction (as firm as
 * [PadFeel.haptics] says); a pressed control sinks and lights up.
 */
@Composable
internal fun TouchPad(
    plan: PadPlan,
    input: GameInput,
    modifier: Modifier = Modifier,
    feel: PadFeel = PadFeel(),
    turbo: Set<String> = emptySet(),
) {
    val view = LocalView.current
    val density = LocalDensity.current.density
    val regs = remember(plan, density) { plan.regions.map { it.scaled(density) } }
    var pressed by remember { mutableStateOf(PadPressed()) }
    val ink = remember(density) { PadInk(density) }
    val engine = remember(input) { PadEngine(input) }
    // turbo and a stick click's short press run on the clock, not on touches
    LaunchedEffect(engine) {
        while (true) {
            delay(1000L / (2 * TURBO_HZ))
            engine.tick(android.os.SystemClock.uptimeMillis())
            val clicked = engine.clickedSticks(android.os.SystemClock.uptimeMillis())
            if (clicked != pressed.clicked) pressed = pressed.copy(clicked = clicked)
        }
    }
    DisposableEffect(engine) { onDispose { engine.release() } }
    val haptic: () -> Unit = remember(view, feel.haptics) {
        {
            when (feel.haptics) {
                1 -> view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                2 -> view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                else -> Unit
            }
        }
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(regs, feel, turbo) {
                trackFingers(regs, engine, feel, turbo, haptic) { pressed = it.copy(clicked = pressed.clicked) }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawPadControls(regs, plan.style, pressed, feel.opacity, ink, turbo)
        }
    }
}

/**
 * what the touch pad sends: the buttons held, the turbo ones beating on
 * and off, a stick click's short press, and the sticks. One writer of
 * [GameInput.touchMask], from the touch loop and the clock alike
 */
internal class PadEngine(private val input: GameInput) {
    @Volatile private var held = 0
    @Volatile private var turboHeld = 0
    @Volatile private var phase = true
    /** a stick click's bit and when its press ends (uptime ms) */
    private val pulses = java.util.concurrent.ConcurrentHashMap<Int, Long>()

    fun set(held: Int, turboHeld: Int, axes: IntArray?) {
        // a turbo button starts pressed, the moment it's touched
        if (turboHeld and this.turboHeld.inv() != 0) phase = true
        this.held = held
        this.turboHeld = turboHeld
        val wasAxes = input.touchAxes
        input.touchAxes = axes
        push(changed = !(wasAxes contentEquals axes))
    }

    fun click(bit: Int, now: Long) {
        pulses[bit] = now + 90L
        push(changed = false)
    }

    fun clickedSticks(now: Long): Set<Boolean> = buildSet {
        if ((pulses[GameInput.RETRO_L3] ?: 0L) > now) add(false)
        if ((pulses[GameInput.RETRO_R3] ?: 0L) > now) add(true)
    }

    fun tick(now: Long) {
        pulses.entries.removeIf { it.value <= now }
        if (turboHeld != 0) phase = !phase
        push(changed = false)
    }

    fun release() {
        held = 0; turboHeld = 0; pulses.clear()
        input.touchMask.set(0)
        input.touchAxes = null
        input.touched()
    }

    private fun push(changed: Boolean) {
        var mask = held or (if (phase) turboHeld else 0)
        for (bit in pulses.keys) mask = mask or (1 shl bit)
        val was = input.touchMask.getAndSet(mask)
        if (was != mask || changed) input.touched()
    }
}

/** where a thumb on a stick began, and how far it has gone */
private class StickTouch(val stick: Region.Stick, val anchor: Offset, val downAt: Long) {
    var travel = 0f
}

/** every finger on the pad, to the bits and axes the game reads */
private suspend fun PointerInputScope.trackFingers(
    regs: List<Region>,
    engine: PadEngine,
    feel: PadFeel,
    turbo: Set<String>,
    haptic: () -> Unit,
    onPressed: (PadPressed) -> Unit,
) {
    // a finger that started on a stick keeps it until it lifts, wherever it goes
    val sticks = mutableMapOf<PointerId, StickTouch>()
    var lastDpad = 0
    var lastHeld = emptySet<Region>()
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            val now = android.os.SystemClock.uptimeMillis()
            var mask = 0
            var turboMask = 0
            var dpad = 0
            val axes = intArrayOf(0, 0, 0, 0)
            var axesTouched = false
            val knobs = mutableMapOf<Boolean, Offset>()
            val anchors = mutableMapOf<Boolean, Offset>()
            val held = mutableSetOf<Region>()
            for (c in event.changes) {
                val p = c.position
                if (!c.pressed) {
                    sticks.remove(c.id)?.let { st ->
                        if (st.stick.clicks && isStickTap(now - st.downAt, st.travel, st.stick.radius)) {
                            engine.click(stickClickBit(st.stick.right), now)
                            haptic()
                        }
                    }
                    continue
                }
                var owned = sticks[c.id]
                if (owned == null && !c.previousPressed) {
                    val hit = hitRegion(regs, p)
                    if (hit is Region.Stick) {
                        val anchor = if (feel.floatingSticks) p else hit.center
                        owned = StickTouch(hit, anchor, now).also { sticks[c.id] = it }
                    }
                }
                if (owned != null) {
                    val st = owned.stick
                    val dx = ((p.x - owned.anchor.x) / st.radius).coerceIn(-1f, 1f)
                    val dy = ((p.y - owned.anchor.y) / st.radius).coerceIn(-1f, 1f)
                    owned.travel = maxOf(owned.travel, kotlin.math.hypot(p.x - owned.anchor.x, p.y - owned.anchor.y))
                    val base = if (st.right) 2 else 0
                    axes[base] = GameInput.quantize(dx)
                    axes[base + 1] = GameInput.quantize(dy)
                    axesTouched = true
                    knobs[st.right] = Offset(dx, dy)
                    if (feel.floatingSticks) anchors[st.right] = owned.anchor
                    held += st
                    c.consume()
                    continue
                }
                when (val hit = hitRegion(regs, p)) {
                    is Region.Button -> for (b in faceButtonsAt(regs, p, hit)) {
                        if (b.id in turbo) turboMask = turboMask or (1 shl b.bit) else mask = mask or (1 shl b.bit)
                        held += b
                    }
                    is Region.Dpad -> {
                        dpad = dpad or dpadBits(hit, p, feel.dpadDiagonals)
                        held += hit
                    }
                    is Region.CButton -> {
                        axes[hit.axis] = hit.value
                        axesTouched = true
                        held += hit
                    }
                    else -> Unit
                }
                c.consume()
            }
            // a new press, or a new dpad direction, ticks
            val newPress = held.any { (it is Region.Button || it is Region.CButton) && it !in lastHeld }
            if (newPress || (dpad and lastDpad.inv()) != 0) haptic()
            lastDpad = dpad
            lastHeld = held
            engine.set(mask or dpad, turboMask, if (axesTouched) axes else null)
            onPressed(PadPressed(held, dpad, knobs, anchors))
        }
    }
}
