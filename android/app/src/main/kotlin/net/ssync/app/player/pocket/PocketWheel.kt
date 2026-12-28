package net.ssync.app.player.pocket

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.app.player.skins.OK
import net.ssync.app.player.skins.SkinLook
import net.ssync.player.pocket.PocketRemote
import net.ssync.player.pocket.Wheel

private const val INNER = 0.38f

/** what the wheel does to the player */
internal interface WheelHands {
    /** [steps] on, clockwise is more. [gear]: rows a step is worth in a list that long */
    fun turned(steps: Int, gear: (Int) -> Int)
    fun pressed(key: Wheel.Key)

    /** half a second and still down. true: that was it, letting go does no more */
    fun held(key: Wheel.Key): Boolean

    /** still down after that, four times a second */
    fun heldOn(key: Wheel.Key)
}

/** a tv's remote on the wheel: its arrows are the four keys, or they turn it. the wheel shows which */
@Stable
internal class WheelRemote(private val hands: PocketHands) {
    var key by mutableStateOf<Wheel.Key?>(null); private set
    /** how far it was turned, in steps, and when */
    var turned by mutableIntStateOf(0); private set
    var spin by mutableStateOf(false)
    private var spent = false

    /** true: it was one of ours */
    fun on(ev: KeyEvent): Boolean {
        val arrow = when (ev.key) {
            Key.DirectionUp -> PocketRemote.Arrow.UP
            Key.DirectionDown -> PocketRemote.Arrow.DOWN
            Key.DirectionLeft -> PocketRemote.Arrow.LEFT
            Key.DirectionRight -> PocketRemote.Arrow.RIGHT
            in OK -> PocketRemote.Arrow.OK
            else -> return false
        }
        val down = ev.type == KeyEventType.KeyDown
        val times = ev.nativeKeyEvent.repeatCount
        // a key that went down on one page doesn't do the next one's thing
        val does = PocketRemote.does(arrow, hands.place)
        if (does.steps != 0 && key == null) {
            if (down) {
                turned += does.steps
                spin = true
                hands.turned(does.steps) { rows -> PocketRemote.gear(times, rows) }
            }
            return true
        }
        if (down && times == 0) { key = does.key; spent = false }
        val now = key ?: return true
        when {
            // ten times a second or more. half a second is a long one, like with a finger
            down && times > 0 && !spent -> if (ev.nativeKeyEvent.eventTime - ev.nativeKeyEvent.downTime >= 500L) spent = hands.held(now)
            down && spent && times % 5 == 0 -> hands.heldOn(now)
            !down -> { key = null; if (!spent) hands.pressed(now) }
        }
        return true
    }

    fun left() { key = null; spin = false }
}

/** the wheel: round for up and down, four keys on the ring and one in the middle */
@Composable
internal fun PocketWheel(look: SkinLook, side: Dp, off: Boolean, hands: WheelHands, playing: Boolean, remote: WheelRemote? = null) {
    val act by rememberUpdatedState(hands)
    var under by remember { mutableStateOf<Wheel.Key?>(null) }
    var thumb by remember { mutableStateOf<Offset?>(null) }
    val ring = look.part("wheel", "#E9EAEC")
    val middle = look.part("key", "#D5D7DB")
    val words = look.on(ring, look.part("signs", "#7C8088"))
    if (remote != null) LaunchedEffect(remote.turned) { delay(500); remote.spin = false }
    Box(Modifier.size(side), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.fillMaxSize().then(
                if (off) Modifier else Modifier.pointerInput(Unit) {
                    val wheel = Wheel(INNER)
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val r = size.width / 2f
                        if (!wheel.down(down.position.x - r, down.position.y - r, r)) return@awaitEachGesture
                        down.consume()
                        under = wheel.key
                        thumb = down.position
                        val key = wheel.key!!
                        val began = down.uptimeMillis
                        var waits = true
                        var on = false
                        try {
                            while (true) {
                                // a held key comes with no event of its own
                                val event = try {
                                    if (on) withTimeout(250L) { awaitPointerEvent() }
                                    else if (waits && wheel.key != null) withTimeout((began + 500L - android.os.SystemClock.uptimeMillis()).coerceAtLeast(1L)) { awaitPointerEvent() }
                                    else awaitPointerEvent()
                                } catch (_: PointerEventTimeoutCancellationException) {
                                    if (on) act.heldOn(key)
                                    else {
                                        waits = false
                                        on = !wheel.rolls && act.held(key)
                                        if (on) wheel.spent()
                                    }
                                    continue
                                }
                                val finger = event.changes.firstOrNull { it.id == down.id } ?: break
                                finger.consume()
                                if (!finger.pressed) break
                                thumb = finger.position
                                if (on) continue
                                val steps = wheel.move(finger.position.x - r, finger.position.y - r, finger.uptimeMillis)
                                if (steps != 0) { under = null; act.turned(steps, wheel::gear) }
                            }
                            wheel.up()?.let { act.pressed(it) }
                        } finally {
                            wheel.up()
                            under = null
                            thumb = null
                        }
                    }
                },
            ),
        ) {
            wheel(ring, middle, look.part("body", "#F4F5F7"), under ?: remote?.key)
            // where a thumb would be
            if (remote?.spin == true) {
                val a = (remote.turned * 0.42f) - 1.57f
                val r = size.minDimension / 2 * (1 + INNER) / 2
                val at = center + Offset(kotlin.math.cos(a) * r, kotlin.math.sin(a) * r)
                drawCircle(Brush.radialGradient(listOf(words.copy(alpha = 0.55f), Color.Transparent), at, side.toPx() * 0.13f), side.toPx() * 0.13f, at)
            }
            thumb?.takeIf { under != Wheel.Key.PICK }?.let { drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.13f), Color.Transparent), it, side.toPx() * 0.11f), side.toPx() * 0.11f, it) }
        }
        val at = side * ((1 + INNER) / 4)
        Text("MENU", Modifier.offset(y = -at), color = words, fontSize = (side.value * 0.056f).sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, maxLines = 1)
        Icon(Icons.Default.SkipNext, null, Modifier.offset(x = at).size(side * 0.13f), words)
        Icon(Icons.Default.SkipPrevious, null, Modifier.offset(x = -at).size(side * 0.13f), words)
        Box(Modifier.offset(y = at), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.PlayArrow, null, Modifier.offset(x = -side * 0.035f).size(side * 0.11f), words)
            Icon(Icons.Default.Pause, null, Modifier.offset(x = side * 0.042f).size(side * 0.1f), words)
        }
        // for who can't see it, and drawn by nobody
        Spoken("Menu", Modifier.offset(y = -at), side) { act.pressed(Wheel.Key.MENU) }
        Spoken("Next", Modifier.offset(x = at), side) { act.pressed(Wheel.Key.NEXT) }
        Spoken("Previous", Modifier.offset(x = -at), side) { act.pressed(Wheel.Key.PREVIOUS) }
        Spoken(if (playing) "Pause" else "Play", Modifier.offset(y = at), side) { act.pressed(Wheel.Key.PLAY) }
        Spoken("Select", Modifier, side) { act.pressed(Wheel.Key.PICK) }
    }
}

@Composable
private fun Spoken(name: String, modifier: Modifier, side: Dp, act: () -> Unit) = Box(modifier.size(side * 0.2f).semantics { contentDescription = name; role = Role.Button; onClick { act(); true } })

private fun DrawScope.wheel(ring: Color, middle: Color, body: Color, under: Wheel.Key?) {
    val r = size.minDimension / 2
    val c = center
    // a groove around it, light from above
    drawCircle(Brush.verticalGradient(listOf(lerp(body, Color.Black, 0.28f), lerp(body, Color.White, 0.5f)), c.y - r, c.y + r), r, c)
    drawCircle(Brush.verticalGradient(listOf(lerp(ring, Color.Black, 0.05f), ring, lerp(ring, Color.White, 0.22f)), c.y - r, c.y + r), r * 0.988f, c)
    if (under != null && under != Wheel.Key.PICK) {
        val from = when (under) { Wheel.Key.NEXT -> -45f; Wheel.Key.PLAY -> 45f; Wheel.Key.PREVIOUS -> 135f; else -> 225f }
        val wide = r * (0.985f - INNER)
        drawArc(Color.Black.copy(alpha = 0.07f), from, 90f, false, Offset(c.x - r + wide / 2, c.y - r + wide / 2), androidx.compose.ui.geometry.Size(2 * r - wide, 2 * r - wide), style = Stroke(wide))
    }
    val inside = r * INNER
    drawCircle(Brush.verticalGradient(listOf(lerp(ring, Color.White, 0.5f), lerp(ring, Color.Black, 0.2f)), c.y - inside, c.y + inside), inside * 1.025f, c)
    val pressed = under == Wheel.Key.PICK
    val light = lerp(middle, Color.White, if (pressed) 0f else 0.3f)
    val dark = lerp(middle, Color.Black, if (pressed) 0.16f else 0.07f)
    drawCircle(Brush.verticalGradient(if (pressed) listOf(dark, middle) else listOf(light, dark), c.y - inside, c.y + inside), inside, c)
}
