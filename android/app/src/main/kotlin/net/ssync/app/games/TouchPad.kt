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
import androidx.compose.runtime.rememberUpdatedState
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
    // read as they are at each touch. the touches themselves carry on: started
    // over (the window or the picture changing shape), they let go of a held stick
    val regsNow = rememberUpdatedState(regs)
    val feelNow = rememberUpdatedState(feel)
    val turboNow = rememberUpdatedState(turbo)
    val haptic: () -> Unit = remember(view, feel.haptics) {
        {
            when (feel.haptics) {
                1 -> view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                2 -> view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                else -> Unit
            }
        }
    }
    val hapticNow = rememberUpdatedState(haptic)
    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(engine) {
                trackFingers({ regsNow.value }, engine, { feelNow.value }, { turboNow.value }, { hapticNow.value() }) {
                    pressed = it.copy(clicked = pressed.clicked)
                }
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

/** where a thumb on a stick began ([from]), what it's measured against ([anchor]), and how far it has gone */
internal class StickTouch(val stick: Region.Stick, val anchor: Offset, val from: Offset, val downAt: Long) {
    var travel = 0f
        private set

    fun at(p: Offset): Offset {
        travel = maxOf(travel, (p - from).getDistance())
        return Offset(((p.x - anchor.x) / stick.radius).coerceIn(-1f, 1f), ((p.y - anchor.y) / stick.radius).coerceIn(-1f, 1f))
    }
}

/**
 * the fingers a stick or the d-pad has: each keeps its own until it lifts,
 * wherever it goes, and whatever happens to the layout meanwhile
 */
internal class PadFingers {
    private val sticks = mutableMapOf<PointerId, StickTouch>()
    private val dpads = mutableSetOf<PointerId>()

    fun down(id: PointerId, hit: Region?, p: Offset, now: Long, floating: Boolean) {
        if (hit is Region.Stick) sticks[id] = StickTouch(hit, if (floating) p else hit.center, p, now)
        if (hit is Region.Dpad) dpads += id
    }

    fun stick(id: PointerId): StickTouch? = sticks[id]

    /** what a finger is on: the d-pad it came down on, else whatever is under it */
    fun under(id: PointerId, regs: List<Region>, p: Offset): Region? =
        (if (id in dpads) regs.firstOrNull { it is Region.Dpad } else null) ?: hitRegion(regs, p)

    fun up(id: PointerId): StickTouch? {
        dpads -= id
        return sticks.remove(id)
    }
}

/** every finger on the pad, to the bits and axes the game reads */
private suspend fun PointerInputScope.trackFingers(
    regsNow: () -> List<Region>,
    engine: PadEngine,
    feelNow: () -> PadFeel,
    turboNow: () -> Set<String>,
    haptic: () -> Unit,
    onPressed: (PadPressed) -> Unit,
) {
    val fingers = PadFingers()
    var lastDpad = 0
    var lastHeld = emptySet<String>()
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            val now = android.os.SystemClock.uptimeMillis()
            val regs = regsNow()
            val feel = feelNow()
            val turbo = turboNow()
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
                    fingers.up(c.id)?.let { st ->
                        if (st.stick.clicks && isStickTap(now - st.downAt, st.travel, st.stick.radius)) {
                            engine.click(stickClickBit(st.stick.right), now)
                            haptic()
                        }
                    }
                    continue
                }
                if (!c.previousPressed) fingers.down(c.id, hitRegion(regs, p), p, now, feel.floatingSticks)
                val owned = fingers.stick(c.id)
                if (owned != null) {
                    val st = owned.stick
                    val tilt = owned.at(p)
                    val base = if (st.right) 2 else 0
                    axes[base] = GameInput.quantize(tilt.x)
                    axes[base + 1] = GameInput.quantize(tilt.y)
                    axesTouched = true
                    knobs[st.right] = tilt
                    if (feel.floatingSticks) anchors[st.right] = owned.anchor
                    held += regs.firstOrNull { it.id == st.id } ?: st
                    c.consume()
                    continue
                }
                when (val hit = fingers.under(c.id, regs, p)) {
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
            val newPress = held.any { (it is Region.Button || it is Region.CButton) && it.id !in lastHeld }
            if (newPress || (dpad and lastDpad.inv()) != 0) haptic()
            lastDpad = dpad
            lastHeld = held.mapTo(HashSet()) { it.id }
            engine.set(mask or dpad, turboMask, if (axesTouched) axes else null)
            onPressed(PadPressed(held, dpad, knobs, anchors))
        }
    }
}
