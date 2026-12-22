package net.ssync.app.games

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import kotlin.math.roundToInt

/** the menu's rows for a PC: the keyboard closes the menu and stays up until it's closed */
@Composable
internal fun PcMenuItems(pc: PcControls, close: () -> Unit) {
    MenuItem("Keyboard", null) { pc.setKeyboard(true); close() }
    MenuItem(if (pc.mouseMode) "Mouse mode: on" else "Mouse mode: off", null) { pc.setMouse(!pc.mouseMode); close() }
}

/** said once when mouse mode comes on */
internal fun mouseHint(isTv: Boolean, hasPad: Boolean): String = when {
    hasPad -> "Mouse mode: left stick moves, right trigger clicks, left trigger right-clicks, right stick scrolls, Y opens the keyboard. Turn it off in the menu for games."
    isTv -> "Mouse mode: the arrows move, OK clicks, hold OK to right-click, rewind and fast forward scroll. The keyboard is in the menu."
    else -> "Mouse mode: drag to move, tap to click, two fingers to scroll or right-click, hold to drag."
}

/** the same, short, for the menu's line */
internal fun mouseHelp(hasPad: Boolean): String =
    if (hasPad) "Left stick moves, right trigger clicks, right stick scrolls. Turn it off for games."
    else "The remote's arrows move the pointer, OK clicks, hold OK to right-click."

/** the PC's keyboard over the picture, driven by a controller, a remote or a finger */
@Composable
internal fun PcKeyboardPanel(pc: PcControls, hasPad: Boolean, modifier: Modifier = Modifier) {
    val kb = pc.keyboard
    val isTv = LocalIsTv.current
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .padding(if (isTv) 22.dp else 8.dp)
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xF0101219))
            .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
            // the picture under it doesn't get the finger
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        kb.rows.forEachIndexed { r, keys ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                keys.forEachIndexed { c, k ->
                    KeyFace(
                        k, shift = kb.shift, picked = (isTv || hasPad) && kb.row == r && kb.column == c,
                        lit = (k.vk == PcKeyboard.CAPS && kb.locked) || (k.mod == Vk.MOD_SHIFT && kb.shift) || (k.mod != 0 && kb.waiting and k.mod != 0),
                        modifier = Modifier.weight(k.width),
                    ) { kb.touch(r, c) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (hasPad) "A types · X deletes · Y space · LB shift · RB symbols · Start enter · B closes"
                else if (isTv) "OK types · Back closes"
                else "",
                color = SoulSyncColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, modifier = Modifier.weight(1f),
            )
            if (!isTv) {
                SmallAction(if (kb.atTop) "Move down" else "Move up") { kb.atTop = !kb.atTop }
                SmallAction("Close") { pc.setKeyboard(false) }
            }
        }
    }
}

@Composable
private fun SmallAction(label: String, onClick: () -> Unit) {
    Text(
        label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).pointerInput(label) { detectTapGestures { onClick() } }
            .semantics { role = Role.Button }.padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun KeyFace(key: PcKey, shift: Boolean, picked: Boolean, lit: Boolean, modifier: Modifier, onPress: () -> Unit) {
    val word = key.label.length > 1
    val label = if (shift && key.up != null) key.up else key.label
    Box(
        modifier
            .height(if (LocalIsTv.current) 40.dp else 42.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(
                when {
                    picked -> Color.White
                    lit -> SoulSyncColors.Accent
                    word -> Color.White.copy(alpha = 0.07f)
                    else -> Color.White.copy(alpha = 0.14f)
                },
            )
            // on the way down, as a keyboard types
            .pointerInput(key, onPress) { awaitEachGesture { awaitFirstDown().consume(); onPress() } }
            .semantics { role = Role.Button; contentDescription = key.label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, color = if (picked) Color(0xFF0B0D14) else Color.White,
            fontSize = if (!word) 18.sp else if (LocalIsTv.current) 12.5.sp else 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
        )
    }
}

/**
 * A phone's screen as the PC's trackpad: drag moves, a tap clicks, two fingers
 * scroll or right-click, and a finger held still picks something up to drag.
 */
@Composable
internal fun PcTrackpad(pc: PcControls) {
    Box(
        Modifier.fillMaxSize().pointerInput(pc) {
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = true)
                var moved = 0f
                var most = 1
                var dragging = false
                var restX = 0f
                var restY = 0f
                val started = first.uptimeMillis
                try {
                    while (true) {
                        val still = !dragging && most == 1 && moved < viewConfiguration.touchSlop
                        val e = if (still) {
                            withTimeoutOrNull(HOLD_MS) { awaitPointerEvent(PointerEventPass.Main) }
                        } else awaitPointerEvent(PointerEventPass.Main)
                        if (e == null) { // held still: it's picked up
                            dragging = true
                            pc.button(PcControls.LEFT, true)
                            continue
                        }
                        val down = e.changes.filter { it.pressed }
                        most = maxOf(most, down.size)
                        if (down.isEmpty()) {
                            val quick = e.changes.first().uptimeMillis - started < TAP_MS
                            if (!dragging && moved < viewConfiguration.touchSlop && quick) {
                                pc.click(if (most >= 2) PcControls.RIGHT else PcControls.LEFT)
                            }
                            break
                        }
                        val d = down.first().positionChange()
                        moved += d.getDistance()
                        if (down.size >= 2) {
                            restX += d.x * 2.4f
                            restY += d.y * 2.4f
                            val sx = restX.toInt()
                            val sy = restY.toInt()
                            restX -= sx
                            restY -= sy
                            if (moved >= viewConfiguration.touchSlop) pc.wheel(-sx, sy)
                        } else if (moved >= viewConfiguration.touchSlop || dragging) {
                            // quicker the faster it goes, as a trackpad is
                            val gain = (0.7f + d.getDistance() / 14f).coerceAtMost(2.6f)
                            pc.move((d.x * gain).roundToInt(), (d.y * gain).roundToInt())
                        }
                        e.changes.forEach { it.consume() }
                    }
                } finally {
                    if (dragging) pc.button(PcControls.LEFT, false)
                }
            }
        },
    )
}

private const val HOLD_MS = 420L
private const val TAP_MS = 350L

/** where the picture is, for a mouse that isn't captured */
internal fun PcControls.sees(at: androidx.compose.ui.layout.LayoutCoordinates) {
    val b = at.boundsInWindow()
    picture = intArrayOf(b.left.toInt(), b.top.toInt(), b.width.toInt(), b.height.toInt())
}

internal fun releaseMouse(window: android.view.Window?) {
    window?.decorView?.takeIf { it.hasPointerCapture() }?.releasePointerCapture()
}

/**
 * A PC being played: a connected mouse is the PC's own while the menu is
 * closed (captured, so a game can be turned with it for as long as it moves),
 * and mouse mode explains itself when it comes on.
 */
@Composable
internal fun PcSession(pc: PcControls, menuOpen: Boolean, isTv: Boolean, hasPad: Boolean, startWithMouse: Boolean, say: (String) -> Unit) {
    val window = (LocalContext.current as? android.app.Activity)?.window
    LaunchedEffect(Unit) {
        if (startWithMouse && !PcControls.mouseConnected()) pc.setMouse(true)
    }
    LaunchedEffect(pc.mouseMode) { if (pc.mouseMode) say(mouseHint(isTv, hasPad)) }
    LaunchedEffect(menuOpen) {
        if (menuOpen) return@LaunchedEffect releaseMouse(window)
        while (true) { // it comes and goes, and another window takes the capture away
            val view = window?.decorView
            if (view != null && !view.hasPointerCapture() && view.hasWindowFocus() && PcControls.mouseConnected()) view.requestPointerCapture()
            delay(1000)
        }
    }
}
