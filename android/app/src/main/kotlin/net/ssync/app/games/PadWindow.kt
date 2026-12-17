package net.ssync.app.games

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.View
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

/**
 * The real window around the game, for the pad's plan (PadPlan.kt): where
 * the game's box sits in the window, what the cutout and the home gesture
 * take, and a fold's hinge, live as the phone folds, unfolds and turns.
 */
internal data class PadFrame(
    val originX: Float = 0f,
    val originY: Float = 0f,
    val insets: PadInsets = PadInsets(),
) {
    companion object {
        /** the box at [coords] in [view]'s window: its origin, and the insets that reach into it (px) */
        fun of(coords: LayoutCoordinates, view: View): PadFrame {
            val o = coords.positionInWindow()
            val root = view.rootView
            // the bars are hidden while a game plays, so only what never moves counts:
            // the camera cutout and the home gesture strip
            val i = ViewCompat.getRootWindowInsets(view)
                ?.getInsets(WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.mandatorySystemGestures())
            val w = coords.size.width
            val h = coords.size.height
            val insets = if (i == null) {
                PadInsets()
            } else {
                PadInsets(
                    left = (i.left - o.x).coerceAtLeast(0f),
                    top = (i.top - o.y).coerceAtLeast(0f),
                    right = (i.right - (root.width - (o.x + w))).coerceAtLeast(0f),
                    bottom = (i.bottom - (root.height - (o.y + h))).coerceAtLeast(0f),
                )
            }
            return PadFrame(o.x, o.y, insets)
        }
    }
}

/** the space the pad plans for, in dp, from the box's size and its [frame] (px) */
internal fun padSpace(
    widthDp: Float,
    heightDp: Float,
    frame: PadFrame,
    fold: FoldingFeature?,
    density: Float,
    frameAspect: Float,
    scale: Float,
): PadSpace {
    val ins = frame.insets
    val hinge = fold?.let {
        val b = it.bounds
        PadHinge(
            bounds = Rect(
                (b.left - frame.originX) / density,
                (b.top - frame.originY) / density,
                (b.right - frame.originX) / density,
                (b.bottom - frame.originY) / density,
            ),
            horizontal = it.orientation == FoldingFeature.Orientation.HORIZONTAL,
            halfOpened = it.state == FoldingFeature.State.HALF_OPENED,
        )
    }
    return PadSpace(
        width = widthDp,
        height = heightDp,
        insets = PadInsets(ins.left / density, ins.top / density, ins.right / density, ins.bottom / density),
        hinge = hinge,
        frameAspect = frameAspect,
        scale = scale,
    )
}

/** the fold's hinge while the window has one (unfolded, or half open), else null */
@Composable
internal fun rememberFold(activity: Activity?): State<FoldingFeature?> = produceState<FoldingFeature?>(null, activity) {
    if (activity == null) return@produceState
    WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info ->
        value = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
    }
}

/** a fold phone, folded or not: it has a hinge sensor (android 11 on) */
internal fun isFoldable(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        context.packageManager.hasSystemFeature("android.hardware.sensor.hinge_angle")

/** a box at [r] (dp) in its parent */
internal fun Modifier.placedAt(r: Rect): Modifier =
    offset(r.left.dp, r.top.dp).size(r.width.coerceAtLeast(0f).dp, r.height.coerceAtLeast(0f).dp)
