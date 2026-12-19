package net.ssync.app.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Customize controls: the pad over the game, every control yours to move.
 * Drag one to move it, pinch to resize it, tap one for its size, turbo and
 * hide. The bar says how, holds how the pad feels for every console
 * (see-through, the haptic tick, floating sticks, diagonals), the controls
 * you hid or that start hidden to bring back, and a reset. Every change is
 * kept the moment it's made, for this console and this way up.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PadEditor(
    /** the planner's pad for this window, with the optional controls you turned on */
    base: PadPlan,
    full: PadLayout,
    consoleName: String,
    custom: PadCustom,
    feel: PadFeel,
    onCustom: (PadCustom) -> Unit,
    onFeel: (PadFeel) -> Unit,
    onDone: () -> Unit,
) {
    val density = LocalDensity.current.density
    val ink = remember(density) { PadInk(density) }
    var selected by remember { mutableStateOf<String?>(null) }
    var barTop by remember { mutableStateOf(true) }
    val plan = remember(base, custom) { base.customized(custom) }
    val customNow by rememberUpdatedState(custom)
    val planNow by rememberUpdatedState(plan)
    val selectedNow by rememberUpdatedState(selected)

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(base) {
                    editGestures(
                        density = density,
                        plan = { planNow },
                        selected = { selectedNow },
                        onSelect = { selected = it },
                        onMove = { id, center ->
                            val p = planNow
                            val snapped = snapCenter(center / density, p)
                            val (fx, fy) = p.shareOf(snapped)
                            onCustom(customNow.with(id) { it.copy(fx = fx, fy = fy) })
                        },
                        onScale = { id, k ->
                            onCustom(customNow.with(id) { it.copy(scale = (it.scale * k).coerceIn(PadCustom.MIN_SCALE, PadCustom.MAX_SCALE)) })
                        },
                    )
                },
        ) {
            val regs = plan.regions.map { it.scaled(density) }
            // the safe area's middle line, the line a control snaps to
            val mid = plan.safe.center.x * density
            drawLine(
                Color.White.copy(alpha = 0.12f), Offset(mid, plan.safe.top * density), Offset(mid, plan.safe.bottom * density),
                strokeWidth = 1f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * density, 6f * density)),
            )
            drawPadControls(regs, plan.style, PadPressed(), feel.opacity.coerceAtLeast(0.8f), ink, custom.turbo)
            for (r in regs) {
                val on = r.id == selected
                drawRoundRect(
                    if (on) SoulSyncColors.Accent else Color.White.copy(alpha = 0.35f),
                    topLeft = Offset(r.bounds.left - 4f * density, r.bounds.top - 4f * density),
                    size = androidx.compose.ui.geometry.Size(r.bounds.width + 8f * density, r.bounds.height + 8f * density),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f * density),
                    style = Stroke(
                        width = (if (on) 2.5f else 1f) * density,
                        pathEffect = if (on) null else PathEffect.dashPathEffect(floatArrayOf(5f * density, 5f * density)),
                    ),
                )
            }
        }

        Column(
            Modifier
                .align(if (barTop) Alignment.TopCenter else Alignment.BottomCenter)
                .padding(10.dp)
                .widthIn(max = 480.dp)
                .heightIn(max = 300.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xEE14161E))
                .clickable(enabled = false) {}
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // the title and Done stay put; what's under them scrolls
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Customize controls · $consoleName", color = Color.White, fontSize = 15.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                )
                BarChip(if (barTop) "Bar down" else "Bar up") { barTop = !barTop }
                Spacer(Modifier.width(6.dp))
                BarChip("Done", strong = true, onClick = onDone)
            }
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val sel = selected?.let { id -> plan.regions.firstOrNull { it.id == id } }
            if (sel != null) {
                SelectedTools(sel, custom, onCustom) { selected = null }
            } else {
                Text(
                    "Drag a control to move it, pinch to resize it. Tap one for its size, turbo and hide.",
                    color = SoulSyncColors.TextSecondary, fontSize = 12.sp,
                )
                FeelTools(feel, onFeel)
                val hidden = base.regions.filter { custom.tweak(it.id).hidden }
                val extras = full.optional - custom.shown
                if (hidden.isNotEmpty() || extras.isNotEmpty()) {
                    Text("Tap to bring back", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (r in hidden) BarChip(r.title()) { onCustom(custom.with(r.id) { it.copy(hidden = false) }) }
                        for (id in extras.sorted()) BarChip(optionalName(id, full)) { onCustom(custom.copy(shown = custom.shown + id)) }
                    }
                }
                if (custom.shown.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (id in custom.shown.sorted()) BarChip("Remove ${optionalName(id, full)}") {
                            onCustom(custom.copy(shown = custom.shown - id, tweaks = custom.tweaks - id))
                        }
                    }
                }
                ResetChip(enabled = !custom.isDefault) { onCustom(PadCustom()) }
            }
            }
        }
    }
}

/** an optional control's name, with whose it is (a PS1's sticks are the DualShock's) */
private fun optionalName(id: String, full: PadLayout): String {
    val name = when (id) {
        ID_LSTICK -> "Left stick"
        ID_RSTICK -> "Right stick"
        else -> id
    }
    return if (full.style == PadStyle.PlayStation) "$name (DualShock)" else name
}

/** the selected control: its size, turbo, hide, and back to where the planner put it */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedTools(r: Region, custom: PadCustom, onCustom: (PadCustom) -> Unit, onClose: () -> Unit) {
    val t = custom.tweak(r.id)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(r.title(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text("${(t.scale * 100).roundToInt()}%", color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
    }
    Slider(
        value = t.scale,
        onValueChange = { v -> onCustom(custom.with(r.id) { it.copy(scale = v) }) },
        valueRange = PadCustom.MIN_SCALE..PadCustom.MAX_SCALE,
        colors = SliderDefaults.colors(thumbColor = SoulSyncColors.Accent, activeTrackColor = SoulSyncColors.Accent),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "${r.title()} size" },
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val turboable = r is Region.Button && r.kind != Region.Kind.System
        if (turboable) BarChip(if (t.turbo) "Turbo on" else "Turbo off", strong = t.turbo) { onCustom(custom.with(r.id) { it.copy(turbo = !it.turbo) }) }
        BarChip("Hide") {
            onCustom(custom.with(r.id) { it.copy(hidden = true) })
            onClose()
        }
        if (!t.isDefault) BarChip("Put it back") { onCustom(custom.copy(tweaks = custom.tweaks - r.id)) }
        BarChip("Close", onClick = onClose)
    }
}

/** how the pad feels, for every console */
@Composable
private fun FeelTools(feel: PadFeel, onFeel: (PadFeel) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("See-through", color = Color.White, fontSize = 13.sp, modifier = Modifier.width(96.dp))
        Slider(
            value = feel.opacity,
            onValueChange = { onFeel(feel.copy(opacity = it)) },
            valueRange = 0.15f..1f,
            colors = SliderDefaults.colors(thumbColor = SoulSyncColors.Accent, activeTrackColor = SoulSyncColors.Accent),
            modifier = Modifier.weight(1f).semantics { contentDescription = "Touch controls opacity" },
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Vibration", color = Color.White, fontSize = 13.sp, modifier = Modifier.width(90.dp))
        for ((v, label) in listOf(0 to "Off", 1 to "Light", 2 to "Firm")) {
            BarChip(label, strong = feel.haptics == v) { onFeel(feel.copy(haptics = v)) }
        }
    }
    SwitchRow("Floating sticks", "A stick centres where your thumb lands", feel.floatingSticks) { onFeel(feel.copy(floatingSticks = it)) }
    SwitchRow("D-pad diagonals", "Off for games that want four ways only", feel.dpadDiagonals) { onFeel(feel.copy(dpadDiagonals = it)) }
}

@Composable
private fun SwitchRow(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onChange(!on) }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 13.sp)
            Text(detail, color = SoulSyncColors.TextSecondary, fontSize = 11.sp)
        }
        Switch(
            checked = on, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = SoulSyncColors.Accent, checkedThumbColor = Color.White, uncheckedThumbColor = Color.White.copy(alpha = 0.7f), uncheckedTrackColor = Color.White.copy(alpha = 0.12f)),
        )
    }
}

/** reset asks once more: a second tap within three seconds */
@Composable
private fun ResetChip(enabled: Boolean, onReset: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) {
        if (armed) {
            delay(3000)
            armed = false
        }
    }
    if (enabled) {
        BarChip(if (armed) "Tap again to reset this layout" else "Reset this layout", strong = armed) {
            if (armed) {
                armed = false
                onReset()
            } else {
                armed = true
            }
        }
    }
}

@Composable
private fun BarChip(label: String, strong: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (strong) SoulSyncColors.Accent else Color.White.copy(alpha = 0.1f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (strong) Color(0xFF0B0D14) else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** a dragged centre on a 4 dp grid, and onto the middle line when it's close (dp) */
internal fun snapCenter(c: Offset, plan: PadPlan): Offset {
    val mid = plan.safe.center.x
    val x = if (abs(c.x - mid) < 8f) mid else (c.x / 4f).roundToInt() * 4f
    val y = (c.y / 4f).roundToInt() * 4f
    return Offset(x, y)
}

/**
 * the editor's touches: a finger down on a control picks it and drags it,
 * a second finger pinches it bigger or smaller, a tap off every control
 * lets go of the one picked (px in, the plan in dp)
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.editGestures(
    density: Float,
    plan: () -> PadPlan,
    selected: () -> String?,
    onSelect: (String?) -> Unit,
    onMove: (String, Offset) -> Unit,
    onScale: (String, Float) -> Unit,
) {
    awaitPointerEventScope {
        while (true) {
            val down = awaitPointerEvent().changes.firstOrNull { it.pressed && !it.previousPressed } ?: continue
            val regs = plan().regions.map { it.scaled(density) }
            val hit = hitRegion(regs, down.position)
            val id = hit?.id ?: selected()
            onSelect(hit?.id)
            if (hit == null) continue
            // where in the control the finger took it, so it doesn't jump to the finger
            val grab = down.position - hit.center
            var lastSpread = 0f
            while (true) {
                val ev = awaitPointerEvent()
                val pressed = ev.changes.filter { it.pressed }
                if (pressed.isEmpty()) break
                if (pressed.size >= 2) {
                    val spread = hypot(pressed[0].position.x - pressed[1].position.x, pressed[0].position.y - pressed[1].position.y)
                    if (lastSpread > 0f && spread > 0f) onScale(id!!, spread / lastSpread)
                    lastSpread = spread
                } else {
                    lastSpread = 0f
                    val p = pressed[0]
                    if (p.id == down.id) onMove(id!!, p.position - grab)
                }
                ev.changes.forEach { it.consume() }
            }
        }
    }
}
