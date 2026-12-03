package net.ssync.app.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.ssync.player.StarMath

/** the star gold, the same as the outside scores' star */
internal val StarGold = Color(0xFFFBBF24)
private val StarEmpty = Color.White.copy(alpha = 0.22f)

/** the five-point star, drawn to fit a square of [s] */
private fun starPath(s: Float): Path {
    // the web's star (viewBox 24): M12 2.6l2.9 6.1 6.6.8-4.9 4.6 1.3 6.6L12 17.4l-5.9 3.3 1.3-6.6-4.9-4.6 6.6-.8z
    val k = s / 24f
    val pts = listOf(
        12f to 2.6f, 14.9f to 8.7f, 21.5f to 9.5f, 16.6f to 14.1f, 17.9f to 20.7f,
        12f to 17.4f, 6.1f to 20.7f, 7.4f to 14.1f, 2.5f to 9.5f, 9.1f to 8.7f,
    )
    return Path().apply {
        pts.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * k, y * k) else lineTo(x * k, y * k) }
        close()
    }
}

private fun DrawScope.drawStar(left: Float, size: Float, fill: Double, color: Color, outline: Boolean) {
    val path = starPath(size)
    translate(left = left) {
        if (outline && fill <= 0.0) {
            drawPath(path, Color.White.copy(alpha = 0.42f), style = Stroke(width = size * 0.07f))
        } else {
            drawPath(path, StarEmpty)
        }
        if (fill > 0.0) {
            clipRect(right = (size * fill).toFloat()) { drawPath(path, color) }
        }
    }
}

/** five stars with halves, for reading (a review, a list row) */
@Composable
internal fun StarsDisplay(value: Double?, size: Dp = 14.dp, gap: Dp = 2.dp, color: Color = StarGold, modifier: Modifier = Modifier) {
    val label = StarMath.label(value)
    Canvas(
        modifier
            .size(width = size * 5 + gap * 4, height = size)
            .semantics { contentDescription = label },
    ) {
        val s = size.toPx()
        val g = gap.toPx()
        for (i in 0 until 5) drawStar(i * (s + g), s, StarMath.fill(value, i), color, outline = false)
    }
}

/**
 * the stars you set. a tap on a star's left half gives the half, its right
 * half the whole star; a drag slides across; tapping the rating you gave
 * takes it back. on a tv the focused row takes left and right, a half star
 * a press (left on an empty row lets focus move on). [onChange] gets every
 * step, so the caller can draw it at once and save once it settles
 */
@Composable
internal fun StarPicker(
    value: Double?,
    onChange: (Double?) -> Unit,
    size: Dp = 28.dp,
    gap: Dp = 6.dp,
    enabled: Boolean = true,
    label: String = "Your rating",
    modifier: Modifier = Modifier,
    onFocus: ((Boolean) -> Unit)? = null,
) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    var focused by remember { mutableStateOf(false) }
    // a drag shows where it'll land before the finger lifts
    var dragging by remember { mutableStateOf<Double?>(null) }
    val shown = dragging ?: value
    val desc = "$label, ${StarMath.label(value)}"
    val totalW = size * 5 + gap * 4
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .then(if (focused) Modifier.background(Color.White.copy(alpha = 0.10f)).border(2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(50)) else Modifier)
            .onFocusChanged {
                focused = it.isFocused
                onFocus?.invoke(it.isFocused)
            }
            .onPreviewKeyEvent { e ->
                if (!enabled || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val right = when (e.key) {
                    Key.DirectionRight -> true
                    Key.DirectionLeft -> false
                    else -> return@onPreviewKeyEvent false
                }
                val r = StarMath.key(current, right)
                if (r.consumed) change(r.value)
                r.consumed
            }
            .focusable(enabled)
            .semantics {
                contentDescription = desc
                stateDescription = StarMath.label(value)
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Canvas(
            Modifier
                .size(width = totalW, height = size)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { p -> change(StarMath.tap(current, StarMath.pointToStars(p.x, this.size.width.toFloat()))) }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { p -> dragging = StarMath.pointToStars(p.x, this.size.width.toFloat()) },
                        onDragEnd = {
                            dragging?.let { change(it) }
                            dragging = null
                        },
                        onDragCancel = { dragging = null },
                    ) { ch, _ -> dragging = StarMath.pointToStars(ch.position.x, this.size.width.toFloat()) }
                },
        ) {
            val s = size.toPx()
            val g = gap.toPx()
            for (i in 0 until 5) drawStar(i * (s + g), s, StarMath.fill(shown, i), StarGold, outline = true)
        }
    }
}
