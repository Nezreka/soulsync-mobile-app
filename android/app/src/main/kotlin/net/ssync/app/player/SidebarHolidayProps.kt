package net.ssync.app.player

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.ssync.app.R
import net.ssync.player.HolidayId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * holiday decorations attached to the sidebar's own furniture, matching
 * webui/src/shell/sidebar-holiday.ts and webui/static/sidebar-weather.css:
 * - header: tint glow, halloween cobweb, christmas santa sleigh (at night)
 * - divider: halloween spider on silk, christmas ornaments, new year garland, lunar lanterns
 * - card (bottom edge): spill light, halloween pumpkins with candle, thanksgiving turkey,
 *   christmas snowcap and tree with twinkling lights
 *
 * every prop is non-clickable and non-focusable so touches and d-pad pass straight through.
 */

private data class HolidayTint(val primary: Color, val secondary: Color)

private fun holidayTint(id: HolidayId): HolidayTint = when (id) {
    HolidayId.HALLOWEEN -> HolidayTint(Color(255, 138, 48), Color(150, 96, 220))
    HolidayId.THANKSGIVING -> HolidayTint(Color(236, 160, 80), Color(196, 98, 52))
    HolidayId.CHRISTMAS -> HolidayTint(Color(255, 206, 130), Color(214, 72, 72))
    HolidayId.NEW_YEAR -> HolidayTint(Color(246, 214, 150), Color(214, 222, 240))
    HolidayId.LUNAR_NEW_YEAR -> HolidayTint(Color(240, 72, 56), Color(255, 196, 90))
}

/** dims unlit art at night (brightness 0.78, saturate 0.9) so lit glows stand out */
private val NIGHT_DIM_FILTER: ColorFilter = run {
    val sat = ColorMatrix().apply { setToSaturation(0.9f) }
    val scale = ColorMatrix().apply { setToScale(0.78f, 0.78f, 0.78f, 1f) }
    sat.timesAssign(scale)
    ColorFilter.colorMatrix(sat)
}

/** subtle night dim for the tree (brightness 0.85) so its twinkling bulbs pop */
private val TREE_NIGHT_FILTER: ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix().apply { setToScale(0.85f, 0.85f, 0.85f, 1f) },
)

@Composable
private fun rememberMood(enabled: Boolean): Pair<SidebarHolidayMood?, Boolean> {
    val weather = SidebarSkyState.weather.value?.takeIf { enabled }
    val context = LocalContext.current
    val reduced = remember(context) { isReducedMotion(context) }
    val mood = remember(weather) { weather?.holidayMood() }
    return mood to reduced
}

/** the season's few pictures, read once: the tv's drawer is made again on every open, and read them again each time */
private val propPictures = HashMap<Int, ImageBitmap>()

@Composable
private fun propPainter(@DrawableRes id: Int): Painter {
    val picture = propPictures[id] ?: ImageBitmap.imageResource(id).also { propPictures[id] = it }
    return remember(picture) { BitmapPainter(picture) }
}

/** 0..1 through a cycle that never ends, there and back when it reverses */
internal fun sidebarCycle(ms: Long, durationMillis: Int, reverse: Boolean, offsetMillis: Int = 0): Float {
    val t = (ms - offsetMillis).coerceAtLeast(0L)
    val at = (t % durationMillis).toFloat() / durationMillis
    return if (reverse && (t / durationMillis) % 2L == 1L) 1f - at else at
}

@Composable
private fun animateCycleOrStatic(
    animate: Boolean,
    initialValue: Float,
    targetValue: Float,
    durationMillis: Int,
    repeatMode: RepeatMode = RepeatMode.Restart,
    offsetMillis: Int = 0,
    easing: androidx.compose.animation.core.Easing = LinearEasing,
): State<Float> {
    if (!animate) return remember(initialValue) { mutableFloatStateOf(initialValue) }
    return remember(initialValue, targetValue, durationMillis, repeatMode, offsetMillis, easing) {
        derivedStateOf {
            val at = easing.transform(sidebarCycle(SidebarClock.ms.longValue, durationMillis, repeatMode == RepeatMode.Reverse, offsetMillis))
            initialValue + (targetValue - initialValue) * at
        }
    }
}

/* ------------------------------------------------------------------ */
/* header anchor: holiday tint, cobweb (halloween), sleigh (christmas) */
/* ------------------------------------------------------------------ */

@Composable
internal fun SidebarHolidayHeaderProps(
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val (mood, reduced) = rememberMood(enabled)
    if (mood == null) return
    val tint = holidayTint(mood.id)
    val animate = !reduced

    // header tint glow breathing (or candle-wavering on halloween night)
    val phase = animateCycleOrStatic(
        animate = animate,
        initialValue = 0f,
        targetValue = 1f,
        durationMillis = if (mood.id == HolidayId.HALLOWEEN && mood.night) 3100 else 7000,
        repeatMode = if (mood.id == HolidayId.HALLOWEEN && mood.night) RepeatMode.Restart else RepeatMode.Reverse,
        easing = FastOutSlowInEasing,
    )

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val p = phase.value
            val alphaMul = if (mood.id == HolidayId.HALLOWEEN && mood.night) {
                when {
                    p < 0.23f -> 1f
                    p < 0.27f -> 0.86f
                    p < 0.61f -> 0.97f
                    p < 0.66f -> 0.90f
                    p < 0.83f -> 1f
                    else -> 0.88f
                }
            } else {
                0.8f + 0.2f * p
            }
            val a1 = (if (mood.moment) 0.28f else 0.20f) * alphaMul
            val a2 = (if (mood.moment) 0.18f else 0.13f) * alphaMul
            val r1 = maxOf(size.width * 1.1f, size.height * 1.2f, 1f)
            val r2 = maxOf(size.width * 0.85f, size.height * 0.9f, 1f)
            drawRect(
                brush = Brush.radialGradient(
                    0.0f to tint.primary.copy(alpha = a1),
                    0.65f to Color.Transparent,
                    center = Offset(size.width * 0.10f, size.height * 1.2f),
                    radius = r1,
                ),
            )
            drawRect(
                brush = Brush.radialGradient(
                    0.0f to tint.secondary.copy(alpha = a2),
                    0.72f to Color.Transparent,
                    center = Offset(size.width, -size.height * 0.1f),
                    radius = r2,
                ),
            )
        }

        if (mood.id == HolidayId.HALLOWEEN) {
            CobwebProp(
                night = mood.night,
                animate = animate,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .size(46.dp),
            )
        }

        if (mood.id == HolidayId.CHRISTMAS && mood.night && animate) {
            SleighProp(modifier = Modifier.matchParentSize())
        }
    }
}

private val COBWEB_SPOKES = doubleArrayOf(0.0, 16.0, 33.0, 50.0, 68.0, 90.0).map { it * PI / 180.0 }
private val COBWEB_RINGS = doubleArrayOf(11.0, 20.0, 30.0, 40.0, 51.0)

@Composable
private fun CobwebProp(night: Boolean, animate: Boolean, modifier: Modifier) {
    val breathe = animateCycleOrStatic(
        animate = animate,
        initialValue = 0.8f,
        targetValue = 1.0f,
        durationMillis = 6000,
        repeatMode = RepeatMode.Reverse,
        easing = FastOutSlowInEasing,
    )
    val webPath = remember { Path() }
    val strokeColor = if (night) Color(255, 214, 186, (0.26f * 255).roundToInt())
    else Color(226, 218, 240, (0.20f * 255).roundToInt())

    Canvas(modifier = modifier) {
        val sx = size.width / 60f
        val sy = size.height / 60f
        fun px(r: Double, a: Double): Float = (cos(a) * r).toFloat() * sx
        fun py(r: Double, a: Double): Float = (60.0 - sin(a) * r).toFloat() * sy

        webPath.rewind()
        for (a in COBWEB_SPOKES) {
            webPath.moveTo(0f, 60f * sy)
            webPath.lineTo(px(60.0, a), py(60.0, a))
        }
        for (r in COBWEB_RINGS) {
            webPath.moveTo(px(r, COBWEB_SPOKES[0]), py(r, COBWEB_SPOKES[0]))
            for (i in 1 until COBWEB_SPOKES.size) {
                val mid = (COBWEB_SPOKES[i - 1] + COBWEB_SPOKES[i]) / 2.0
                webPath.quadraticTo(
                    px(r * 0.84, mid), py(r * 0.84, mid),
                    px(r, COBWEB_SPOKES[i]), py(r, COBWEB_SPOKES[i]),
                )
            }
        }
        drawPath(
            path = webPath,
            color = strokeColor.copy(alpha = strokeColor.alpha * breathe.value),
            style = Stroke(width = (0.6f * sx).coerceAtLeast(0.75f)),
        )
    }
}

/** santa crosses the header at night, left to right, now and then (40s cycle) */
@Composable
private fun SleighProp(modifier: Modifier) {
    val p = animateCycleOrStatic(
        animate = true,
        initialValue = 0f,
        targetValue = 1f,
        durationMillis = 40_000,
        easing = LinearEasing,
    )
    BoxWithConstraints(modifier = modifier) {
        val wPx = constraints.maxWidth.toFloat()
        Image(
            painter = propPainter(R.drawable.holiday_sleigh),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            colorFilter = NIGHT_DIM_FILTER,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(66.dp)
                .graphicsLayer {
                    val v = p.value
                    if (v >= 0.28f) {
                        alpha = 0f
                    } else {
                        val u = v / 0.28f
                        alpha = 0.92f
                        translationX = (-0.45f + 1.57f * u) * wPx
                        // gentle swoop matching keyframes at 0%, 10%, 20%, 28%
                        translationY = (-8f * sin(u * PI * 2.0)).toFloat() * density
                        rotationZ = when {
                            v < 0.10f -> -4f + 2f * (v / 0.10f)
                            v < 0.20f -> -2f - 3f * ((v - 0.10f) / 0.10f)
                            else -> -5f + 1f * ((v - 0.20f) / 0.08f)
                        }
                    }
                },
        )
    }
}

/* ------------------------------------------------------------------ */
/* divider anchor: spider, ornaments, new year garland, lunar lanterns */
/* ------------------------------------------------------------------ */

/** lets hanging props measure at their full height while taking zero vertical space in the column */
private fun Modifier.zeroHeightOverlay(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    layout(placeable.width, 0) {
        placeable.placeRelative(0, 0)
    }
}

@Composable
internal fun SidebarHolidayDividerProps(
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val (mood, reduced) = rememberMood(enabled)
    if (mood == null) return
    val animate = !reduced

    when (mood.id) {
        HolidayId.HALLOWEEN -> Box(modifier = modifier.fillMaxWidth().zeroHeightOverlay()) {
            SpiderProp(
                animate = animate,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 34.dp),
            )
        }
        HolidayId.CHRISTMAS -> {
            val swayDeg = (2.2 + mood.wind * 8.0).toFloat()
            val swayMs = ((4.6 - mood.wind * 2.4) * 1000.0).roundToInt()
            // at the row's right end: on the left they hung over its icon and words
            Box(modifier = modifier.fillMaxWidth().zeroHeightOverlay()) {
                HangingProp(
                    drawableRes = R.drawable.holiday_ornament_red,
                    width = 18.dp,
                    cordHeight = 12.dp,
                    glowColor = Color(255, 236, 200),
                    glowAlpha = 0.22f,
                    night = mood.night,
                    isOrnament = true,
                    swayDeg = swayDeg,
                    swayMs = swayMs,
                    offsetMs = 0,
                    animate = animate,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 11.dp),
                )
                HangingProp(
                    drawableRes = R.drawable.holiday_ornament_blue,
                    width = 15.dp,
                    cordHeight = 5.dp,
                    glowColor = Color(255, 236, 200),
                    glowAlpha = 0.22f,
                    night = mood.night,
                    isOrnament = true,
                    swayDeg = swayDeg,
                    swayMs = swayMs,
                    offsetMs = 1700,
                    animate = animate,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 37.dp),
                )
            }
        }
        HolidayId.NEW_YEAR -> Box(modifier = modifier.fillMaxWidth().zeroHeightOverlay()) {
            GarlandProp(
                night = mood.night,
                animate = animate,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(14.dp),
            )
        }
        HolidayId.LUNAR_NEW_YEAR -> {
            val swayDeg = (2.2 + mood.wind * 8.0).toFloat()
            val swayMs = ((4.6 - mood.wind * 2.4) * 1000.0).roundToInt()
            Box(modifier = modifier.fillMaxWidth().zeroHeightOverlay()) {
                HangingProp(
                    drawableRes = R.drawable.holiday_lantern_1,
                    width = 22.dp,
                    cordHeight = 9.dp,
                    glowColor = Color(255, 92, 60),
                    glowAlpha = 0.36f,
                    night = mood.night,
                    isOrnament = false,
                    swayDeg = swayDeg,
                    swayMs = swayMs,
                    offsetMs = 0,
                    animate = animate,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 56.dp),
                )
                HangingProp(
                    drawableRes = R.drawable.holiday_lantern_2,
                    width = 20.dp,
                    cordHeight = 9.dp,
                    glowColor = Color(255, 92, 60),
                    glowAlpha = 0.36f,
                    night = mood.night,
                    isOrnament = false,
                    swayDeg = swayDeg,
                    swayMs = swayMs,
                    offsetMs = 1700,
                    animate = animate,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 24.dp),
                )
            }
        }
        HolidayId.THANKSGIVING -> Unit
    }
}

/** hangs up at the divider, lets itself down on silk, bobs, climbs back (19s cycle) */
@Composable
private fun SpiderProp(animate: Boolean, modifier: Modifier) {
    val phase = animateCycleOrStatic(
        animate = animate,
        initialValue = 0f,
        targetValue = 1f,
        durationMillis = 19_000,
        easing = LinearEasing,
    )
    val legPath = remember { Path() }

    Canvas(modifier = modifier.width(13.dp).height(58.dp)) {
        val p = phase.value
        // piecewise smoothstep matching @keyframes holiday-silk / holiday-spider-drop
        fun ease(a: Float, b: Float): Float {
            val k = ((p - a) / (b - a)).coerceIn(0f, 1f)
            return k * k * (3f - 2f * k)
        }
        val dropFraction = when {
            p < 0.34f -> 0.12f
            p < 0.48f -> 0.12f + 0.88f * ease(0.34f, 0.48f)
            p < 0.53f -> 1.0f - 0.10f * ease(0.48f, 0.53f)
            p < 0.58f -> 0.90f + 0.10f * ease(0.53f, 0.58f)
            p < 0.66f -> 1.0f
            p < 0.84f -> 1.0f - 0.88f * ease(0.66f, 0.84f)
            else -> 0.12f
        }
        val maxLen = 46.dp.toPx()
        val silkLen = maxLen * dropFraction
        val cx = size.width / 2f

        // silk thread
        drawLine(
            brush = Brush.verticalGradient(
                0f to Color(230, 224, 240, (0.08f * 255).roundToInt()),
                1f to Color(230, 224, 240, (0.42f * 255).roundToInt()),
                startY = 0f,
                endY = silkLen,
            ),
            start = Offset(cx, 0f),
            end = Offset(cx, silkLen),
            strokeWidth = 1.dp.toPx(),
        )

        // spider body & 8 jointed legs in 20x20 space scaled to 13dp
        val bodySize = 13.dp.toPx()
        val s = bodySize / 20f
        val topY = silkLen - 4.dp.toPx()
        fun lx(v: Float) = v * s
        fun ly(v: Float) = topY + v * s

        legPath.rewind()
        // left 4 legs
        legPath.moveTo(lx(8.6f), ly(9f)); legPath.lineTo(lx(4f), ly(6.4f)); legPath.lineTo(lx(1.6f), ly(9.6f))
        legPath.moveTo(lx(8.4f), ly(10.2f)); legPath.lineTo(lx(3.4f), ly(9.4f)); legPath.lineTo(lx(1f), ly(13f))
        legPath.moveTo(lx(8.6f), ly(11.2f)); legPath.lineTo(lx(4f), ly(12.6f)); legPath.lineTo(lx(2.6f), ly(16.6f))
        legPath.moveTo(lx(9f), ly(12f)); legPath.lineTo(lx(6.2f), ly(15.4f)); legPath.lineTo(lx(5.8f), ly(19f))
        // right 4 legs
        legPath.moveTo(lx(11.4f), ly(9f)); legPath.lineTo(lx(16f), ly(6.4f)); legPath.lineTo(lx(18.4f), ly(9.6f))
        legPath.moveTo(lx(11.6f), ly(10.2f)); legPath.lineTo(lx(16.6f), ly(9.4f)); legPath.lineTo(lx(19f), ly(13f))
        legPath.moveTo(lx(11.4f), ly(11.2f)); legPath.lineTo(lx(16f), ly(12.6f)); legPath.lineTo(lx(17.4f), ly(16.6f))
        legPath.moveTo(lx(11f), ly(12f)); legPath.lineTo(lx(13.8f), ly(15.4f)); legPath.lineTo(lx(14.2f), ly(19f))

        drawPath(
            path = legPath,
            color = Color(214, 196, 226, (0.55f * 255).roundToInt()),
            style = Stroke(width = 0.9f * s, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        val bodyFill = Color(0xFF15101B)
        val rim = Color(255, 176, 120, (0.5f * 255).roundToInt())
        val rimStroke = Stroke(width = 0.7f * s)
        // head
        drawOval(bodyFill, Offset(lx(8f), ly(5.8f)), Size(4f * s, 3.6f * s))
        drawOval(rim, Offset(lx(8f), ly(5.8f)), Size(4f * s, 3.6f * s), style = rimStroke)
        // abdomen
        drawOval(bodyFill, Offset(lx(6.7f), ly(8.3f)), Size(6.6f * s, 7.8f * s))
        drawOval(rim, Offset(lx(6.7f), ly(8.3f)), Size(6.6f * s, 7.8f * s), style = rimStroke)
    }
}

@Composable
private fun HangingProp(
    @DrawableRes drawableRes: Int,
    width: Dp,
    cordHeight: Dp,
    glowColor: Color,
    glowAlpha: Float,
    night: Boolean,
    isOrnament: Boolean,
    swayDeg: Float,
    swayMs: Int,
    offsetMs: Int,
    animate: Boolean,
    modifier: Modifier,
) {
    val sway = animateCycleOrStatic(
        animate = animate,
        initialValue = -swayDeg,
        targetValue = swayDeg,
        durationMillis = swayMs.coerceAtLeast(1000),
        repeatMode = RepeatMode.Reverse,
        offsetMillis = offsetMs,
        easing = FastOutSlowInEasing,
    )
    val glowPulse = animateCycleOrStatic(
        animate = animate && night,
        initialValue = 0.75f,
        targetValue = 1.0f,
        durationMillis = 3400,
        repeatMode = RepeatMode.Reverse,
        offsetMillis = offsetMs,
        easing = FastOutSlowInEasing,
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(width)
            .graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 0f)
                rotationZ = sway.value
            },
    ) {
        Canvas(modifier = Modifier.width(1.dp).height(cordHeight)) {
            drawLine(
                brush = Brush.verticalGradient(
                    0f to Color(212, 170, 90, (0.2f * 255).roundToInt()),
                    1f to Color(212, 170, 90, (0.7f * 255).roundToInt()),
                ),
                start = Offset(size.width / 2f, 0f),
                end = Offset(size.width / 2f, size.height),
                strokeWidth = 1.dp.toPx(),
            )
        }
        Box(modifier = Modifier.width(width)) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val gAlpha = glowAlpha * (if (night) glowPulse.value else 0.35f)
                val r = maxOf(size.width, size.height, 1f) * 1.1f
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to glowColor.copy(alpha = gAlpha),
                        0.55f to glowColor.copy(alpha = gAlpha * 0.35f),
                        1f to Color.Transparent,
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = r,
                    ),
                    radius = r,
                    center = Offset(size.width / 2f, size.height / 2f),
                )
            }
            Image(
                painter = propPainter(drawableRes),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                // lanterns glow on their own at night; ornaments dim slightly like other art
                colorFilter = if (night && isOrnament) NIGHT_DIM_FILTER else null,
                modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = 0.92f },
            )
        }
    }
}

private const val GARLAND_SWAGS = 3
private const val GARLAND_BULBS = 13
private val GARLAND_COLORS = arrayOf(
    Color(0xFFFFD98C) to Color(255, 206, 110), // gold
    Color(0xFFFFBF86) to Color(255, 170, 100), // warm
    Color(0xFFFFF1D2) to Color(255, 236, 190), // champagne
)

/** new year's: three swags of wire draped across the divider with 13 twinkling bulbs */
@Composable
private fun GarlandProp(night: Boolean, animate: Boolean, modifier: Modifier) {
    val phase = animateCycleOrStatic(
        animate = animate && night,
        initialValue = 0f,
        targetValue = 1f,
        durationMillis = 2800,
        easing = LinearEasing,
    )
    val wirePath = remember { Path() }

    Canvas(modifier = modifier) {
        val w = size.width
        val sy = size.height / 14f
        wirePath.rewind()
        wirePath.moveTo(0f, 1f * sy)
        for (i in 0 until GARLAND_SWAGS) {
            val x0 = i * w / GARLAND_SWAGS
            val x1 = (i + 1) * w / GARLAND_SWAGS
            wirePath.quadraticTo((x0 + x1) / 2f, 17f * sy, x1, 1f * sy)
        }
        drawPath(
            path = wirePath,
            color = Color(210, 188, 140, (0.4f * 255).roundToInt()),
            style = Stroke(width = 1.dp.toPx()),
        )

        val p = phase.value
        for (i in 0 until GARLAND_BULBS) {
            val f = (i + 0.5f) / GARLAND_BULBS
            val u = (f * GARLAND_SWAGS) % 1f
            val bx = f * w
            val by = (1f + 8f * 4f * u * (1f - u)) * sy
            val (core, halo) = GARLAND_COLORS[i % 3]
            val a = if (night) {
                val ph = (p + i * (0.61f / 2.8f)) % 1f
                twinkleCurve(ph)
            } else {
                0.6f
            }
            val glowR = 6.dp.toPx()
            drawCircle(
                brush = Brush.radialGradient(
                    0f to halo.copy(alpha = 0.7f * a),
                    1f to Color.Transparent,
                    center = Offset(bx, by + 2.dp.toPx()),
                    radius = glowR,
                ),
                radius = glowR,
                center = Offset(bx, by + 2.dp.toPx()),
            )
            drawOval(
                color = core.copy(alpha = a),
                topLeft = Offset(bx - 2.dp.toPx(), by - 1.dp.toPx()),
                size = Size(4.dp.toPx(), 6.dp.toPx()),
            )
        }
    }
}

/** matches @keyframes holiday-twinkle: 0% 1.0, 45% 0.25, 60% 0.95, 100% 1.0 */
private fun twinkleCurve(ph: Float): Float = when {
    ph < 0.45f -> 1.0f - 0.75f * (ph / 0.45f)
    ph < 0.60f -> 0.25f + 0.70f * ((ph - 0.45f) / 0.15f)
    else -> 0.95f + 0.05f * ((ph - 0.60f) / 0.40f)
}

/* ------------------------------------------------------------------ */
/* card / bottom anchor: spill light, pumpkins, turkey, snowcap + tree */
/* ------------------------------------------------------------------ */

@Composable
internal fun SidebarHolidayCardProps(
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val (mood, reduced) = rememberMood(enabled)
    if (mood == null) return
    val animate = !reduced
    val tint = holidayTint(mood.id)

    Box(modifier = modifier.fillMaxWidth().height(54.dp)) {
        SpillLightProp(
            holidayId = mood.id,
            tint = tint.primary,
            night = mood.night,
            moment = mood.moment,
            animate = animate,
            modifier = Modifier.matchParentSize(),
        )
        when (mood.id) {
            HolidayId.HALLOWEEN -> {
                PumpkinProp(
                    drawableRes = R.drawable.holiday_pumpkin_2,
                    width = 26.dp,
                    carved = false,
                    night = mood.night,
                    animate = animate,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 44.dp),
                )
                PumpkinProp(
                    drawableRes = R.drawable.holiday_pumpkin_3,
                    width = 44.dp,
                    carved = true,
                    night = mood.night,
                    animate = animate,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 6.dp),
                )
            }
            HolidayId.THANKSGIVING -> TurkeyProp(
                night = mood.night,
                animate = animate,
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            )
            HolidayId.CHRISTMAS -> {
                SnowcapProp(
                    night = mood.night,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(8.dp),
                )
                TreeProp(
                    night = mood.night,
                    animate = animate,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp),
                )
            }
            HolidayId.NEW_YEAR, HolidayId.LUNAR_NEW_YEAR -> Unit
        }
    }
}

@Composable
private fun SpillLightProp(
    holidayId: HolidayId,
    tint: Color,
    night: Boolean,
    moment: Boolean,
    animate: Boolean,
    modifier: Modifier,
) {
    val isFlame = holidayId == HolidayId.HALLOWEEN
    val phase = animateCycleOrStatic(
        animate = animate && holidayId != HolidayId.THANKSGIVING,
        initialValue = 0f,
        targetValue = 1f,
        durationMillis = if (isFlame) 2600 else 3400,
        repeatMode = if (isFlame) RepeatMode.Restart else RepeatMode.Reverse,
        easing = if (isFlame) LinearEasing else FastOutSlowInEasing,
    )

    Canvas(modifier = modifier) {
        val p = phase.value
        val flicker = if (isFlame) {
            when {
                p < 0.37f -> 1f
                p < 0.41f -> 0.70f
                p < 0.73f -> 1.15f
                else -> 0.82f
            }
        } else if (holidayId == HolidayId.THANKSGIVING) {
            1f
        } else {
            0.75f + 0.25f * p
        }
        val washBase = when {
            holidayId == HolidayId.THANKSGIVING -> 0.45f
            night -> 1.0f
            else -> 0.55f
        }
        val peak = (if (moment) 0.17f else 0.12f) * washBase * flicker
        val r = maxOf(size.width * 0.58f, size.height * 1.4f, 1f)
        drawRect(
            brush = Brush.radialGradient(
                0.0f to tint.copy(alpha = peak.coerceIn(0f, 1f)),
                0.55f to tint.copy(alpha = (peak * 0.33f).coerceIn(0f, 1f)),
                1.0f to Color.Transparent,
                center = Offset(size.width * 0.82f, size.height),
                radius = r,
            ),
            blendMode = BlendMode.Screen,
        )
        val rimBase = when {
            holidayId == HolidayId.THANKSGIVING -> 0.40f
            night -> 1.0f
            else -> 0.60f
        }
        val rimAlpha = (rimBase * flicker).coerceIn(0f, 1f)
        drawLine(
            brush = Brush.horizontalGradient(
                0.10f to Color.Transparent,
                0.74f to tint.copy(alpha = 0.50f * rimAlpha),
                0.96f to tint.copy(alpha = 0.22f * rimAlpha),
                1.00f to Color.Transparent,
            ),
            start = Offset(0f, size.height - 0.5.dp.toPx()),
            end = Offset(size.width, size.height - 0.5.dp.toPx()),
            strokeWidth = 1.dp.toPx(),
        )
    }
}

@Composable
private fun PumpkinProp(
    @DrawableRes drawableRes: Int,
    width: Dp,
    carved: Boolean,
    night: Boolean,
    animate: Boolean,
    modifier: Modifier,
) {
    val flick = animateCycleOrStatic(
        animate = animate && carved,
        initialValue = 0f,
        targetValue = 1f,
        durationMillis = 2600,
        easing = LinearEasing,
    )
    val soft = animateCycleOrStatic(
        animate = animate && carved,
        initialValue = 0.96f,
        targetValue = 1.04f,
        durationMillis = 900,
        repeatMode = RepeatMode.Reverse,
        easing = FastOutSlowInEasing,
    )

    Box(modifier = modifier.width(width)) {
        Image(
            painter = propPainter(drawableRes),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            colorFilter = if (night && !carved) NIGHT_DIM_FILTER else null,
            modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = 0.92f },
        )
        if (carved) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val p = flick.value
                val bright = when {
                    p < 0.37f -> 1f
                    p < 0.41f -> 0.82f
                    p < 0.73f -> 1.08f
                    else -> 0.90f
                }
                val op = (if (night) 1.0f else 0.5f) * bright
                val cx = size.width * 0.5f
                val cy = size.height * 0.59f
                val r = size.width * 0.36f * soft.value
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to Color(255, 196, 92).copy(alpha = (0.90f * op).coerceIn(0f, 1f)),
                        0.60f to Color(255, 128, 30).copy(alpha = (0.35f * op).coerceIn(0f, 1f)),
                        1.0f to Color.Transparent,
                        center = Offset(cx, cy),
                        radius = r.coerceAtLeast(1f),
                    ),
                    radius = r.coerceAtLeast(1f),
                    center = Offset(cx, cy),
                    blendMode = BlendMode.Screen,
                )
            }
        }
    }
}

/** the turkey struts along the bottom edge, stops to peck, turns back (28s cycle) */
@Composable
private fun TurkeyProp(night: Boolean, animate: Boolean, modifier: Modifier) {
    val strut = animateCycleOrStatic(
        animate = animate,
        initialValue = 0f,
        targetValue = 1f,
        durationMillis = 28_000,
        easing = LinearEasing,
    )
    val step = animateCycleOrStatic(
        animate = animate,
        initialValue = 0f,
        targetValue = 1f,
        durationMillis = 550,
        repeatMode = RepeatMode.Reverse,
        easing = FastOutSlowInEasing,
    )
    val filter = if (night) NIGHT_DIM_FILTER else null

    BoxWithConstraints(modifier = modifier) {
        val turkeyW = 36.dp
        val travelPx = (constraints.maxWidth - turkeyW.value * androidx.compose.ui.platform.LocalDensity.current.density)
            .coerceAtLeast(0f)

        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .width(turkeyW)
                .graphicsLayer {
                    val p = strut.value
                    fun ease(a: Float, b: Float): Float {
                        val k = ((p - a) / (b - a)).coerceIn(0f, 1f)
                        return k * k * (3f - 2f * k)
                    }
                    val frac = when {
                        p < 0.06f -> 0f
                        p < 0.38f -> ease(0.06f, 0.38f)
                        p < 0.50f -> 1f
                        p < 0.82f -> 1f - ease(0.50f, 0.82f)
                        else -> 0f
                    }
                    translationX = frac * travelPx
                    val s = step.value
                    translationY = -1.5f * s * density
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    rotationZ = -1.5f + 3.0f * s
                },
        ) {
            // faces right for 0..44% and 94..100%, faces left for 44..94%
            Image(
                painter = propPainter(R.drawable.holiday_turkey_right),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                colorFilter = filter,
                modifier = Modifier.fillMaxWidth().graphicsLayer {
                    val p = strut.value
                    alpha = if (p < 0.44f || p >= 0.94f) 0.92f else 0f
                },
            )
            Image(
                painter = propPainter(R.drawable.holiday_turkey_left),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                colorFilter = filter,
                modifier = Modifier.fillMaxWidth().graphicsLayer {
                    val p = strut.value
                    alpha = if (p >= 0.44f && p < 0.94f) 0.92f else 0f
                },
            )
        }
    }
}

/** soft snow drifts settled along the bottom edge */
@Composable
private fun SnowcapProp(night: Boolean, modifier: Modifier) {
    val snowColor = if (night) Color(196, 210, 232, (0.85f * 255).roundToInt())
    else Color(242, 247, 255, (0.90f * 255).roundToInt())

    Canvas(modifier = modifier) {
        val h = size.height
        val w = size.width
        // base 3dp snow band
        drawRect(
            color = snowColor,
            topLeft = Offset(0f, h - 3.dp.toPx()),
            size = Size(w, 3.dp.toPx()),
        )
        // small drifts repeating every 13dp
        val step1 = 13.dp.toPx()
        val r1 = 4.dp.toPx()
        var x = step1 * 0.5f
        while (x < w + r1) {
            drawCircle(color = snowColor, radius = r1, center = Offset(x, h))
            x += step1
        }
        // larger drifts repeating every 31dp
        val step2 = 31.dp.toPx()
        val r2 = 6.dp.toPx()
        x = 5.dp.toPx() + step2 * 0.5f
        while (x < w + r2) {
            drawCircle(color = snowColor, radius = r2, center = Offset(x, h))
            x += step2
        }
    }
}

private data class TreeLight(val x: Float, val y: Float, val kind: String)

private val TREE_LIGHTS = listOf(
    TreeLight(0.50f, 0.06f, "star"),
    TreeLight(0.42f, 0.24f, "gold"),
    TreeLight(0.62f, 0.29f, "red"),
    TreeLight(0.30f, 0.40f, "blue"),
    TreeLight(0.56f, 0.44f, "gold"),
    TreeLight(0.74f, 0.50f, "red"),
    TreeLight(0.38f, 0.56f, "gold"),
    TreeLight(0.24f, 0.66f, "red"),
    TreeLight(0.60f, 0.64f, "blue"),
    TreeLight(0.80f, 0.70f, "gold"),
    TreeLight(0.46f, 0.74f, "red"),
)

/** christmas tree with 11 lights twinkling out of step at night */
@Composable
private fun TreeProp(night: Boolean, animate: Boolean, modifier: Modifier) {
    val twinkle = animateCycleOrStatic(
        animate = animate && night,
        initialValue = 0f,
        targetValue = 1f,
        durationMillis = 2400,
        easing = LinearEasing,
    )
    val starGlow = animateCycleOrStatic(
        animate = animate && night,
        initialValue = 0.75f,
        targetValue = 1.0f,
        durationMillis = 3000,
        repeatMode = RepeatMode.Reverse,
        easing = FastOutSlowInEasing,
    )

    Box(modifier = modifier.width(38.dp)) {
        Image(
            painter = propPainter(R.drawable.holiday_tree),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            colorFilter = if (night) TREE_NIGHT_FILTER else null,
            modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = 0.92f },
        )
        if (night) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val p = twinkle.value
                for (i in TREE_LIGHTS.indices) {
                    val lt = TREE_LIGHTS[i]
                    val cx = lt.x * size.width
                    val cy = lt.y * size.height
                    val isStar = lt.kind == "star"
                    val a = if (isStar) {
                        starGlow.value
                    } else {
                        val ph = (p + i * (0.73f / 2.4f)) % 1f
                        twinkleCurve(ph)
                    }
                    val (core, halo) = when (lt.kind) {
                        "star" -> Color(0xFFFFF2C4) to Color(255, 220, 130)
                        "red" -> Color(0xFFFF8A7A) to Color(255, 110, 90)
                        "blue" -> Color(0xFFA6CCFF) to Color(140, 190, 255)
                        else -> Color(0xFFFFD879) to Color(255, 210, 110)
                    }
                    val glowR = (if (isStar) 8.dp else 4.dp).toPx()
                    val dotR = (if (isStar) 3.5.dp else 2.dp).toPx()
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to halo.copy(alpha = 0.85f * a),
                            1f to Color.Transparent,
                            center = Offset(cx, cy),
                            radius = glowR,
                        ),
                        radius = glowR,
                        center = Offset(cx, cy),
                    )
                    drawCircle(
                        color = core.copy(alpha = a),
                        radius = dotR,
                        center = Offset(cx, cy),
                    )
                }
            }
        }
    }
}
