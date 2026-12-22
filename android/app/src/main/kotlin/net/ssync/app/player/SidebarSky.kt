package net.ssync.app.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.player.ColorStop
import net.ssync.player.HolidayId
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.SceneBlendMode
import net.ssync.player.SceneBrush
import net.ssync.player.SceneCanvas
import net.ssync.player.SceneCap
import net.ssync.player.SceneColor
import net.ssync.player.SceneConditions
import net.ssync.player.SceneJoin
import net.ssync.player.SceneSprite
import net.ssync.network.isFireTv
import net.ssync.player.SidebarWeather
import net.ssync.player.WeatherSceneEngine
import net.ssync.player.createHolidaySky
import net.ssync.player.createWeatherScene
import net.ssync.player.sceneConditions
import net.ssync.player.sceneExtras
import net.ssync.player.windStrength
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * full-height weather and holiday sky behind the sidebar, matching the
 * manager's sidebar-weather.ts + weather-scene.ts + holiday-scene.ts.
 * sprites bake once per scene into offscreen bitmaps; the draw loop reuses
 * native paints, paths, and matrices so Shield stays well inside its frame
 * budget.
 */
internal object SidebarSkyState {
    val weather = androidx.compose.runtime.mutableStateOf<SidebarWeather?>(null)
}

/**
 * keeps [SidebarSkyState] fresh: now, then every 15 minutes (the server caches
 * the provider). weather is per profile, so a profile switch asks again at
 * once and drops the last profile's sky first: keyed on the server alone, the
 * kids' "no weather" stayed on a parent's sidebar (and a parent's town would
 * have stayed on the kids') for up to 15 minutes
 */
@Composable
internal fun SidebarSkyUpdater(api: PlayerApiClient, profileKey: Any?) {
    val context = LocalContext.current
    val isTv = net.ssync.pairing.ui.LocalIsTv.current
    LaunchedEffect(Unit) { WeatherHere.load(context) }
    // a phone set to follow where it is asks for its own spot; a tv never does
    val followPhone = !isTv && WeatherHere.on.value
    LaunchedEffect(api.baseUrl, profileKey, followPhone) {
        SidebarSkyState.weather.value = null
        while (true) {
            val spot = if (followPhone) WeatherHere.spot(context) else null
            val here = spot?.let { (lat, lon) -> api.fetchSidebarWeatherHere(lat, lon) as? MusicApiResult.Success }
            // no fix, or a server without the route: home's weather, as before
            SidebarSkyState.weather.value = here?.data ?: when (val r = api.fetchSidebarWeather()) {
                is MusicApiResult.Success -> r.data
                else -> null // an older server or weather off: no sky, the plain header
            }
            delay(15 * 60_000L)
        }
    }
}

/** seconds between frames on mobile/tv: matches LITE_FRAME_GAP in sidebar-weather.ts */
private const val LITE_FRAME_GAP = 1.0 / 31.0

/**
 * the sky and the holiday props stand still: animations are off in the system
 * settings, or it's a fire tv. redrawing them is all a shield can do with the
 * sidebar open, and a stick has far less to spare
 */
internal fun isReducedMotion(context: Context): Boolean = context.isFireTv() || runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

/** mood shared between the sky canvas and the holiday props */
internal data class SidebarHolidayMood(
    val id: HolidayId,
    val night: Boolean,
    val wind: Double,
    val moment: Boolean,
)

internal fun SidebarWeather.holidayMood(nowMs: Long = System.currentTimeMillis()): SidebarHolidayMood? {
    val hm = holidayMoment(nowMs) ?: return null
    val cond = sceneConditions(nowMs)
    return SidebarHolidayMood(
        id = hm.id,
        night = !cond.isDay,
        wind = windStrength(cond),
        moment = hm.moment > 0.5,
    )
}

/**
 * full-height weather and holiday scene painted behind [content].
 * when [enabled] is false (collapsed rail or closed phone drawer) the frame
 * loop does not run at all.
 */
@Composable
internal fun SidebarSky(
    modifier: Modifier = Modifier,
    /** off for the collapsed rail and closed drawer: no frames, nothing to see */
    enabled: Boolean = true,
    /** height of the header row in dp so moons, stars and fireworks stay under it */
    skyTopDp: Float = 0f,
    content: @Composable BoxScope.() -> Unit,
) {
    // the scene stays built while it's off (frames stop, nothing drawn): on the
    // tv the drawer opens and closes all the time, and rebuilding baked every
    // sprite and blurred every cloud again on each open
    val weather = SidebarSkyState.weather.value
    Box(modifier) {
        if (weather != null) {
            SkySceneLayer(
                weather = weather,
                enabled = enabled,
                skyTopDp = skyTopDp,
                modifier = Modifier.matchParentSize(),
            )
        }
        content()
    }
}

/** compact weather line for the sidebar header: "40° · Overcast" or "40° · Halloween" */
@Composable
internal fun SidebarWeatherLabel(
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val weather = SidebarSkyState.weather.value?.takeIf { enabled } ?: return
    val holiday = remember(weather) { weather.holiday() }
    val label = listOfNotNull(weather.tempLabel, holiday?.label ?: weather.condition).joinToString(" · ")
    if (label.isNotBlank()) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = modifier,
        )
    }
}

private class SceneClockHolder {
    var dt: Double = 0.0
    var t: Double = 0.0
    var lastW: Double = -1.0
    var lastH: Double = -1.0
    var lastTop: Double = -1.0
    var lastDpr: Double = -1.0
}

private val SKY_SCRIM_BRUSH = Brush.verticalGradient(
    0.0f to Color.Transparent,
    0.45f to Color.Black.copy(alpha = 0.05f),
    1.0f to Color.Black.copy(alpha = 0.16f),
)

@Composable
private fun SkySceneLayer(
    weather: SidebarWeather,
    enabled: Boolean,
    skyTopDp: Float,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { isReducedMotion(context) }

    val bundle = remember(weather) {
        val nowMs = System.currentTimeMillis()
        val canvas = AndroidSceneCanvas()
        val cond: SceneConditions = weather.sceneConditions(nowMs)
        val rng = Random.Default
        val hSky = weather.holidaySky(nowMs)
        val layer = hSky?.let { createHolidaySky(canvas, cond, rng, it) }
        val extras = weather.sceneExtras(nowMs, layer = layer, light = false)
        val engine = createWeatherScene(canvas, cond, rng, extras)
        Triple(canvas, engine, SceneClockHolder())
    }
    val (sceneCanvas, engine, clock) = bundle

    // recycle baked offscreen bitmaps when the scene swaps or the sidebar leaves composition
    DisposableEffect(sceneCanvas) {
        onDispose { sceneCanvas.dispose() }
    }

    // read only inside Canvas.onDraw so advancing frames never triggers recomposition
    val frameTick = remember(engine) { mutableLongStateOf(0L) }

    LaunchedEffect(engine, enabled, reducedMotion) {
        if (!enabled) return@LaunchedEffect
        if (reducedMotion) {
            // one still frame at t = 0, then stop
            clock.dt = 0.0
            clock.t = 0.0
            frameTick.longValue = 1L
            return@LaunchedEffect
        }
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (lastNanos == 0L) {
                    lastNanos = nanos
                    clock.dt = 0.0
                    frameTick.longValue = frameTick.longValue + 1L
                    return@withFrameNanos
                }
                val elapsed = (nanos - lastNanos) / 1_000_000_000.0
                if (elapsed < LITE_FRAME_GAP) return@withFrameNanos
                val dt = elapsed.coerceIn(0.0, 0.1)
                lastNanos = nanos
                clock.dt = dt
                clock.t += dt
                frameTick.longValue = frameTick.longValue + 1L
            }
        }
    }

    Canvas(modifier = modifier) {
        // subscribe to the frame ticker in the draw phase only
        frameTick.longValue
        if (!enabled) return@Canvas
        val dpr = density.toDouble()
        val wDp = (size.width / density).toDouble()
        val hDp = (size.height / density).toDouble()
        if (wDp < 1.0 || hDp < 1.0) return@Canvas

        // faint dark scrim matching sidebar-weather.css so nav text stays crisp
        drawRect(brush = SKY_SCRIM_BRUSH)

        val topDp = skyTopDp.toDouble().coerceIn(0.0, hDp * 0.8)
        if (abs(wDp - clock.lastW) > 0.5 ||
            abs(hDp - clock.lastH) > 0.5 ||
            abs(topDp - clock.lastTop) > 0.5 ||
            abs(dpr - clock.lastDpr) > 0.01
        ) {
            clock.lastW = wDp
            clock.lastH = hDp
            clock.lastTop = topDp
            clock.lastDpr = dpr
            engine.resize(wDp, hDp, dpr, topDp)
        }

        val dt = clock.dt
        clock.dt = 0.0
        drawIntoCanvas { composeCanvas ->
            sceneCanvas.beginFrame(composeCanvas.nativeCanvas, density)
            try {
                engine.frame(dt, clock.t)
            } finally {
                sceneCanvas.endFrame()
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/* android Canvas adapter for pure-kotlin SceneCanvas                  */
/* ------------------------------------------------------------------ */

private class AndroidSceneSprite(val bitmap: Bitmap) : SceneSprite {
    override val width: Int get() = bitmap.width
    override val height: Int get() = bitmap.height
}

private class AndroidSceneBrush(val shader: Shader) : SceneBrush

private const val MAX_SAVE_DEPTH = 16

internal class AndroidSceneCanvas(
    private val ownedBitmaps: MutableList<Bitmap> = ArrayList(),
) : SceneCanvas {
    private var canvas: AndroidCanvas? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val matrix = Matrix()
    private val matrixValues = FloatArray(9)
    private val dstRect = RectF()
    private val ovalRect = RectF()

    private val xferAdd = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val xferSrcAtop = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)

    private var depth = 0
    private val savedAlpha = DoubleArray(MAX_SAVE_DEPTH)
    private val savedBlend = Array(MAX_SAVE_DEPTH) { SceneBlendMode.SOURCE_OVER }
    private val savedLineWidth = DoubleArray(MAX_SAVE_DEPTH)
    private val savedCap = Array(MAX_SAVE_DEPTH) { SceneCap.BUTT }
    private val savedJoin = Array(MAX_SAVE_DEPTH) { SceneJoin.MITER }
    private val hasTransform = BooleanArray(MAX_SAVE_DEPTH)

    override var globalAlpha: Double = 1.0
    override var blendMode: SceneBlendMode = SceneBlendMode.SOURCE_OVER
    override var lineWidth: Double = 1.0
    override var lineCap: SceneCap = SceneCap.BUTT
    override var lineJoin: SceneJoin = SceneJoin.MITER

    fun beginFrame(nativeCanvas: AndroidCanvas, density: Float) {
        canvas = nativeCanvas
        depth = 0
        hasTransform[0] = false
        globalAlpha = 1.0
        blendMode = SceneBlendMode.SOURCE_OVER
        lineWidth = 1.0
        lineCap = SceneCap.BUTT
        lineJoin = SceneJoin.MITER
        nativeCanvas.save()
        nativeCanvas.scale(density, density)
    }

    fun endFrame() {
        val c = canvas ?: return
        while (depth > 0) restore()
        if (hasTransform[0]) {
            c.restore()
            hasTransform[0] = false
        }
        c.restore()
        canvas = null
    }

    fun dispose() {
        for (bmp in ownedBitmaps) {
            if (!bmp.isRecycled) bmp.recycle()
        }
        ownedBitmaps.clear()
    }

    override fun save() {
        val c = canvas ?: return
        if (depth + 1 < MAX_SAVE_DEPTH) {
            savedAlpha[depth] = globalAlpha
            savedBlend[depth] = blendMode
            savedLineWidth[depth] = lineWidth
            savedCap[depth] = lineCap
            savedJoin[depth] = lineJoin
            depth++
            hasTransform[depth] = false
        }
        c.save()
    }

    override fun restore() {
        val c = canvas ?: return
        if (hasTransform[depth]) {
            c.restore()
            hasTransform[depth] = false
        }
        c.restore()
        if (depth > 0) {
            depth--
            globalAlpha = savedAlpha[depth]
            blendMode = savedBlend[depth]
            lineWidth = savedLineWidth[depth]
            lineCap = savedCap[depth]
            lineJoin = savedJoin[depth]
        }
    }

    override fun translate(x: Double, y: Double) {
        canvas?.translate(x.toFloat(), y.toFloat())
    }

    override fun rotate(radians: Double) {
        canvas?.rotate((radians * 180.0 / PI).toFloat())
    }

    override fun scale(sx: Double, sy: Double) {
        canvas?.scale(sx.toFloat(), sy.toFloat())
    }

    override fun setTransform(a: Double, b: Double, c: Double, d: Double, e: Double, f: Double) {
        val target = canvas ?: return
        if (hasTransform[depth]) target.restore()
        target.save()
        // Canvas2D (a,b,c,d,e,f) -> Android 3x3 row-major [a, c, e; b, d, f; 0, 0, 1]
        matrixValues[0] = a.toFloat()
        matrixValues[1] = c.toFloat()
        matrixValues[2] = e.toFloat()
        matrixValues[3] = b.toFloat()
        matrixValues[4] = d.toFloat()
        matrixValues[5] = f.toFloat()
        matrixValues[6] = 0f
        matrixValues[7] = 0f
        matrixValues[8] = 1f
        matrix.setValues(matrixValues)
        target.concat(matrix)
        hasTransform[depth] = true
    }

    override fun resetTransform() {
        val target = canvas ?: return
        if (hasTransform[depth]) {
            target.restore()
            hasTransform[depth] = false
        }
    }

    override fun clearRect(x: Double, y: Double, w: Double, h: Double) {
        // compose's canvas starts clean each frame; clearing would punch through the sidebar bg
    }

    private fun xferFor(mode: SceneBlendMode): PorterDuffXfermode? = when (mode) {
        SceneBlendMode.SOURCE_OVER -> null
        SceneBlendMode.LIGHTER -> xferAdd
        SceneBlendMode.SOURCE_ATOP -> xferSrcAtop
    }

    private fun applyColor(paint: Paint, color: SceneColor) {
        val argb = color.argb
        val a = ((AndroidColor.alpha(argb) * globalAlpha.coerceIn(0.0, 1.0)) + 0.5).toInt().coerceIn(0, 255)
        paint.shader = null
        paint.color = (argb and 0x00FFFFFF) or (a shl 24)
        paint.xfermode = xferFor(blendMode)
    }

    private fun applyBrush(paint: Paint, brush: SceneBrush) {
        paint.shader = (brush as AndroidSceneBrush).shader
        paint.color = AndroidColor.WHITE
        paint.alpha = (globalAlpha.coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt().coerceIn(0, 255)
        paint.xfermode = xferFor(blendMode)
    }

    private fun applyStrokeStyle() {
        strokePaint.strokeWidth = lineWidth.toFloat()
        strokePaint.strokeCap = when (lineCap) {
            SceneCap.BUTT -> Paint.Cap.BUTT
            SceneCap.ROUND -> Paint.Cap.ROUND
        }
        strokePaint.strokeJoin = when (lineJoin) {
            SceneJoin.MITER -> Paint.Join.MITER
            SceneJoin.ROUND -> Paint.Join.ROUND
        }
    }

    override fun fillRect(x: Double, y: Double, w: Double, h: Double, color: SceneColor) {
        val c = canvas ?: return
        applyColor(fillPaint, color)
        c.drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), fillPaint)
    }

    override fun fillRect(x: Double, y: Double, w: Double, h: Double, brush: SceneBrush) {
        val c = canvas ?: return
        applyBrush(fillPaint, brush)
        c.drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), fillPaint)
    }

    override fun drawSprite(sprite: SceneSprite, x: Double, y: Double, w: Double, h: Double) {
        val c = canvas ?: return
        val bmp = (sprite as AndroidSceneSprite).bitmap
        if (bmp.isRecycled) return
        bitmapPaint.alpha = (globalAlpha.coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt().coerceIn(0, 255)
        bitmapPaint.xfermode = xferFor(blendMode)
        dstRect.set(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
        c.drawBitmap(bmp, null, dstRect, bitmapPaint)
    }

    override fun createLinearGradient(
        x0: Double,
        y0: Double,
        x1: Double,
        y1: Double,
        stops: List<ColorStop>,
    ): SceneBrush {
        val colors = IntArray(stops.size) { stops[it].color.argb }
        val positions = FloatArray(stops.size) { stops[it].offset.toFloat() }
        // guard zero-length gradient which android's shader rejects
        val ex = if (abs(x1 - x0) < 1e-4 && abs(y1 - y0) < 1e-4) x0 + 0.01 else x1
        return AndroidSceneBrush(
            LinearGradient(
                x0.toFloat(), y0.toFloat(), ex.toFloat(), y1.toFloat(),
                colors, positions, Shader.TileMode.CLAMP,
            ),
        )
    }

    override fun createRadialGradient(
        x0: Double,
        y0: Double,
        r0: Double,
        x1: Double,
        y1: Double,
        r1: Double,
        stops: List<ColorStop>,
    ): SceneBrush {
        val radius = max(0.001, r1)
        val shift = hypot(x1 - x0, y1 - y0)
        // android's RadialGradient takes one center + radius: remap inner radius stops
        // when concentric (moon limb), or anchor at the highlight center when offset (moon face)
        val cx: Float
        val cy: Float
        val finalRadius: Float
        val finalColors: IntArray
        val finalPositions: FloatArray

        if (shift > 1e-3) {
            cx = x0.toFloat()
            cy = y0.toFloat()
            finalRadius = (radius + shift).toFloat()
            finalColors = IntArray(stops.size) { stops[it].color.argb }
            finalPositions = FloatArray(stops.size) { stops[it].offset.toFloat() }
        } else if (r0 > 1e-3 && r0 < radius) {
            cx = x1.toFloat()
            cy = y1.toFloat()
            finalRadius = radius.toFloat()
            val extra = 1
            finalColors = IntArray(stops.size + extra)
            finalPositions = FloatArray(stops.size + extra)
            finalColors[0] = stops.first().color.argb
            finalPositions[0] = 0f
            for (i in stops.indices) {
                finalColors[i + 1] = stops[i].color.argb
                finalPositions[i + 1] = ((r0 + stops[i].offset * (radius - r0)) / radius).toFloat().coerceIn(0f, 1f)
            }
        } else {
            cx = x1.toFloat()
            cy = y1.toFloat()
            finalRadius = radius.toFloat()
            finalColors = IntArray(stops.size) { stops[it].color.argb }
            finalPositions = FloatArray(stops.size) { stops[it].offset.toFloat() }
        }

        return AndroidSceneBrush(
            RadialGradient(cx, cy, finalRadius, finalColors, finalPositions, Shader.TileMode.CLAMP),
        )
    }

    override fun beginPath() {
        path.rewind()
    }

    override fun closePath() {
        path.close()
    }

    override fun moveTo(x: Double, y: Double) {
        path.moveTo(x.toFloat(), y.toFloat())
    }

    override fun lineTo(x: Double, y: Double) {
        path.lineTo(x.toFloat(), y.toFloat())
    }

    override fun quadraticCurveTo(cpx: Double, cpy: Double, x: Double, y: Double) {
        path.quadTo(cpx.toFloat(), cpy.toFloat(), x.toFloat(), y.toFloat())
    }

    override fun arc(x: Double, y: Double, radius: Double, startAngle: Double, endAngle: Double) {
        ellipse(x, y, radius, radius, 0.0, startAngle, endAngle)
    }

    override fun ellipse(
        x: Double,
        y: Double,
        rx: Double,
        ry: Double,
        rotation: Double,
        startAngle: Double,
        endAngle: Double,
    ) {
        ovalRect.set((x - rx).toFloat(), (y - ry).toFloat(), (x + rx).toFloat(), (y + ry).toFloat())
        val sweep = endAngle - startAngle
        if (abs(sweep) >= PI * 2.0 - 1e-4) {
            // android's arcTo wraps 360deg to 0 and draws nothing; addOval draws the full disc
            path.addOval(ovalRect, Path.Direction.CW)
        } else {
            path.arcTo(ovalRect, (startAngle * 180.0 / PI).toFloat(), (sweep * 180.0 / PI).toFloat(), false)
        }
    }

    override fun fill(color: SceneColor) {
        val c = canvas ?: return
        applyColor(fillPaint, color)
        c.drawPath(path, fillPaint)
    }

    override fun fill(brush: SceneBrush) {
        val c = canvas ?: return
        applyBrush(fillPaint, brush)
        c.drawPath(path, fillPaint)
    }

    override fun stroke(color: SceneColor) {
        val c = canvas ?: return
        applyStrokeStyle()
        applyColor(strokePaint, color)
        c.drawPath(path, strokePaint)
    }

    override fun stroke(brush: SceneBrush) {
        val c = canvas ?: return
        applyStrokeStyle()
        applyBrush(strokePaint, brush)
        c.drawPath(path, strokePaint)
    }

    override fun bake(
        width: Int,
        height: Int,
        blurRadius: Double,
        paint: (SceneCanvas) -> Unit,
    ): SceneSprite? {
        if (width <= 0 || height <= 0) return null
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val offscreen = AndroidSceneCanvas(ownedBitmaps)
        offscreen.beginFrame(AndroidCanvas(bmp), 1f)
        try {
            paint(offscreen)
        } finally {
            offscreen.endFrame()
        }
        // skip blur on android < 12 (shield is android 11); the puffs are already soft radial gradients
        if (blurRadius >= 1.0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            boxBlurInPlace(bmp, blurRadius.roundToInt().coerceIn(1, 16))
        }
        ownedBitmaps.add(bmp)
        return AndroidSceneSprite(bmp)
    }
}

/**
 * two-pass separable box blur on a baked ARGB_8888 sprite (runs once per scene on android 12+).
 * keeps sprites purely offscreen without needing a hardware RenderNode.
 */
private fun boxBlurInPlace(bitmap: Bitmap, radius: Int) {
    val w = bitmap.width
    val h = bitmap.height
    if (w < 2 || h < 2) return
    val src = IntArray(w * h)
    val tmp = IntArray(w * h)
    bitmap.getPixels(src, 0, w, 0, 0, w, h)
    val div = radius * 2 + 1
    // two iterations approximate a smooth gaussian without per-pixel weights
    repeat(2) {
        // horizontal pass: src -> tmp
        for (y in 0 until h) {
            val row = y * w
            var sa = 0; var sr = 0; var sg = 0; var sb = 0
            for (i in -radius..radius) {
                val p = src[row + i.coerceIn(0, w - 1)]
                sa += (p ushr 24) and 0xFF
                sr += (p ushr 16) and 0xFF
                sg += (p ushr 8) and 0xFF
                sb += p and 0xFF
            }
            for (x in 0 until w) {
                tmp[row + x] = ((sa / div) shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val outP = src[row + max(0, x - radius)]
                val inP = src[row + min(w - 1, x + radius + 1)]
                sa += ((inP ushr 24) and 0xFF) - ((outP ushr 24) and 0xFF)
                sr += ((inP ushr 16) and 0xFF) - ((outP ushr 16) and 0xFF)
                sg += ((inP ushr 8) and 0xFF) - ((outP ushr 8) and 0xFF)
                sb += (inP and 0xFF) - (outP and 0xFF)
            }
        }
        // vertical pass: tmp -> src
        for (x in 0 until w) {
            var sa = 0; var sr = 0; var sg = 0; var sb = 0
            for (i in -radius..radius) {
                val p = tmp[i.coerceIn(0, h - 1) * w + x]
                sa += (p ushr 24) and 0xFF
                sr += (p ushr 16) and 0xFF
                sg += (p ushr 8) and 0xFF
                sb += p and 0xFF
            }
            for (y in 0 until h) {
                src[y * w + x] = ((sa / div) shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val outP = tmp[max(0, y - radius) * w + x]
                val inP = tmp[min(h - 1, y + radius + 1) * w + x]
                sa += ((inP ushr 24) and 0xFF) - ((outP ushr 24) and 0xFF)
                sr += ((inP ushr 16) and 0xFF) - ((outP ushr 16) and 0xFF)
                sg += ((inP ushr 8) and 0xFF) - ((outP ushr 8) and 0xFF)
                sb += (inP and 0xFF) - (outP and 0xFF)
            }
        }
    }
    bitmap.setPixels(src, 0, w, 0, 0, w, h)
}
