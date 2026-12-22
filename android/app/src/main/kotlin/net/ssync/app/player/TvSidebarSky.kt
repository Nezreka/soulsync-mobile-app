package net.ssync.app.player

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import net.ssync.player.SidebarWeather
import net.ssync.player.WeatherSceneEngine
import kotlin.math.roundToInt

/**
 * the tv's sky. the whole scene (clouds, stars, every flake) is painted by a
 * worker into a picture, and the screen draws that one picture. drawn straight
 * to the screen it was hundreds of pieces a frame on the thread that has to
 * finish every frame: 19 ms of a Shield's 16, for as long as the drawer was open.
 *
 * the scene outlives the drawer. the tv's drawer leaves the page when it
 * closes, and every open built the sky again before anything could move.
 */
private class TvSky(val weather: SidebarWeather) {
    val builtAtMs = System.currentTimeMillis()
    private val canvas = AndroidSceneCanvas()
    private var engine: WeatherSceneEngine? = null

    // three, in turn: the screen may still be reading the last one
    private val pictures = arrayOfNulls<Bitmap>(3)
    private var turn = 0
    private var laidOut: List<Int>? = null
    private var at = -1L
    private var t = 0.0

    /** the newest finished picture; [ready] says there is one */
    @Volatile
    var latest: ImageBitmap? = null
        private set
    var ready by mutableStateOf(false)
        private set

    /** the worker's: the sky [clockMs] into the sidebar's clock, [w] x [h] dp with the header down to [top] */
    fun paint(clockMs: Long, w: Int, h: Int, top: Int) {
        val sky = engine ?: buildSky(weather, canvas).also { engine = it }
        val wPx = (w * PX_PER_DP).roundToInt()
        val hPx = (h * PX_PER_DP).roundToInt()
        val size = listOf(w, h, top)
        if (laidOut != size) {
            laidOut = size
            sky.resize(w.toDouble(), h.toDouble(), PX_PER_DP.toDouble(), top.toDouble())
        }
        val dt = if (at < 0L) 0.0 else ((clockMs - at) / 1000.0).coerceIn(0.0, 0.1)
        at = clockMs
        t += dt
        turn = (turn + 1) % pictures.size
        val into = pictures[turn]?.takeIf { it.width == wPx && it.height == hPx }
            ?.also { it.eraseColor(0) }
            ?: Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888).also { pictures[turn] = it }
        canvas.beginFrame(AndroidCanvas(into), PX_PER_DP)
        try {
            sky.frame(dt, t)
        } finally {
            canvas.endFrame()
        }
        latest = into.asImageBitmap()
        ready = true
    }

    /** the worker's too, when another sky took its place */
    fun close() = canvas.dispose()

    companion object {
        /** three quarters of the screen's own: soft things in the dark, and half the work */
        const val PX_PER_DP = 1.5f

        /** day turns to night in a scene built once: built again now and then */
        private const val GOOD_FOR_MS = 15 * 60_000L

        @OptIn(ExperimentalCoroutinesApi::class)
        val worker = Dispatchers.Default.limitedParallelism(1)
        private var kept: TvSky? = null

        /** the main thread's: the sky for this weather, the same one as last time while it's good */
        fun of(weather: SidebarWeather): Pair<TvSky, TvSky?> {
            val old = kept
            if (old != null && old.weather == weather && System.currentTimeMillis() - old.builtAtMs < GOOD_FOR_MS) return old to null
            return TvSky(weather).also { kept = it } to old
        }
    }
}

@Composable
internal fun TvSkyLayer(weather: SidebarWeather, enabled: Boolean, skyTopDp: Float, modifier: Modifier) {
    val (sky, before) = remember(weather) { TvSky.of(weather) }
    val density = LocalDensity.current.density
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(before) { before?.let { withContext(TvSky.worker) { it.close() } } }
    LaunchedEffect(sky, enabled, size, skyTopDp) {
        val w = (size.width / density).roundToInt()
        val h = (size.height / density).roundToInt()
        if (!enabled || w < 1 || h < 1) return@LaunchedEffect
        val top = skyTopDp.roundToInt().coerceIn(0, (h * 0.8f).roundToInt())
        // the first one right away (it's all there is without motion), then one a step
        snapshotFlow { SidebarClock.ms.longValue }.conflate().collect { now ->
            withContext(TvSky.worker) { sky.paint(now, w, h, top) }
        }
    }
    Canvas(modifier.onSizeChanged { size = it }) {
        if (!enabled) return@Canvas
        drawRect(brush = SKY_SCRIM_BRUSH)
        // a step of the clock shows the picture made since the one before: the sky
        // and the decorations change in the same frame, never one frame each
        SidebarClock.ms.longValue
        if (!sky.ready) return@Canvas
        val picture = sky.latest ?: return@Canvas
        drawImage(
            image = picture,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt()),
            filterQuality = FilterQuality.Low,
        )
    }
}
