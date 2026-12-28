package net.ssync.app.player

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** the end of a row fades while there's more to come. cut off clean between two tabs it
 *  looked like the last season */
internal fun Modifier.fadesWhileMore(more: () -> Boolean): Modifier = this
    .ownLayerWhile(more)
    .drawWithContent {
        drawContent()
        if (more()) {
            val from = size.width - 56.dp.toPx()
            drawRect(
                Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = from, endX = size.width),
                topLeft = Offset(from, 0f),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/** a list fades at the edge it goes on past: a line cut through the middle of its letters
 *  looked broken. [on] is false while the remote stands in it, a faded line is hard to pick */
internal fun Modifier.fadesUpAndDown(list: ScrollableState, on: () -> Boolean = { true }, edge: Dp = 26.dp): Modifier = this
    .ownLayerWhile { on() && (list.canScrollBackward || list.canScrollForward) }
    .drawWithContent {
        drawContent()
        if (!on()) return@drawWithContent
        val deep = edge.toPx().coerceAtMost(size.height / 2)
        if (list.canScrollBackward) {
            drawRect(
                Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = deep),
                size = Size(size.width, deep),
                blendMode = BlendMode.DstIn,
            )
        }
        if (list.canScrollForward) {
            drawRect(
                Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - deep, endY = size.height),
                topLeft = Offset(0f, size.height - deep),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/** the fade takes away what's drawn under it, so it needs a layer of its own */
private fun Modifier.ownLayerWhile(fades: () -> Boolean): Modifier =
    graphicsLayer { compositingStrategy = if (fades()) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
