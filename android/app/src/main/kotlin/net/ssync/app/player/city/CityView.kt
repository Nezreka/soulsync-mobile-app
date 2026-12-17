package net.ssync.app.player.city

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import okhttp3.OkHttpClient

/**
 * the clock, the art and the scene, shared by whichever view draws them.
 * the journey clock starts once the first screen's street is in, so the
 * saver fades in on a whole city, never on tiles popping in.
 */
class CityDriver(
    context: Context,
    pack: CityPack,
    client: OkHttpClient,
    serverUrl: String,
    scale: String,
    private val onReady: () -> Unit,
    /** where on the journey the clock starts, in seconds (0: downtown; the debug sandbox jumps ahead) */
    private val startAt: Double = 0.0,
) {
    // art of another pack than this one sends the host back to city.json
    val art = CityArt(client, serverUrl, scale, pack.version, context.assets, PackFreshness.boxes(pack)) { served ->
        CityPacks.markStale(serverUrl, pack.version, served)
    }
    val scene: CityScene = CityScene(pack, art)
    private val journey = JourneyClock(startAt)
    @Volatile var ready = false
        private set
    private var lastHold = -1.0
    // the view's size, set on the main thread, taken up by the drawing thread
    @Volatile private var pendingSize = 0L
    private var appliedSize = 0L

    // frames per 10 s, for the log (adb logcat -s SoulCity)
    private var statFrames = 0
    private var statStart = 0L
    private var statWorst = 0L
    private var lastFrame = 0L
    private var statDraw = 0L

    init {
        // the effects decode on the art thread: opening the saver never decodes on the main one
        art.loadEffects(CityArt.EFFECTS) { json -> scene.effects(json) }
    }

    /** lay the scene out for a surface [width] x [height] px (1080 units tall), from any thread */
    fun resize(width: Int, height: Int) {
        if (height > 0) pendingSize = (width.toLong() shl 32) or height.toLong()
    }

    /** the surface went away (home, the screen off): the journey waits where it was */
    fun pause() = journey.pause(System.nanoTime())

    private fun applySize() {
        val size = pendingSize
        if (size == appliedSize || size == 0L) return
        appliedSize = size
        scene.resize((size ushr 32).toDouble() * 1080.0 / (size and 0xffffffffL).toDouble())
        lastHold = -1.0
    }

    /** the journey clock for a frame at [frameNanos], holding it at 0 until the first street is in */
    fun clock(frameNanos: Long): Double {
        applySize()
        if (!ready) {
            val want = scene.wantedTiles(startAt)
            art.holdTiles(want)
            if (art.effectsReady && art.tilesReady(want)) {
                ready = true
                journey.start(frameNanos)
                Handler(Looper.getMainLooper()).post(onReady)
            }
            return startAt
        }
        val t = journey.t(frameNanos)
        // the tiles are asked for twice a second (the roku's tick)
        if (t - lastHold >= 0.5 || lastHold < 0) {
            lastHold = t
            art.holdTiles(scene.wantedTiles(t))
        }
        return t
    }

    /** one frame, the canvas [width] x [height] px */
    fun draw(canvas: Canvas, width: Int, height: Int, frameNanos: Long) {
        val t = clock(frameNanos)
        canvas.drawColor(Color.BLACK)
        if (!ready) return
        val s = height / 1080f
        val began = System.nanoTime()
        canvas.save()
        canvas.scale(s, s)
        scene.draw(canvas, t)
        canvas.restore()
        statDraw += System.nanoTime() - began
        noteFrame(frameNanos)
    }

    private fun noteFrame(now: Long) {
        if (statStart == 0L) statStart = now
        if (lastFrame != 0L) statWorst = maxOf(statWorst, now - lastFrame)
        lastFrame = now
        statFrames++
        if (now - statStart >= 10_000_000_000L) {
            val secs = (now - statStart) / 1e9
            Log.i(
                CityArt.TAG,
                "%.1f fps over %.0f s, worst gap %.1f ms, drawing %.2f ms a frame; %s"
                    .format(statFrames / secs, secs, statWorst / 1e6, statDraw / 1e6 / statFrames, art.held()),
            )
            statStart = now
            statFrames = 0
            statWorst = 0
            statDraw = 0
        }
    }

    fun close() = art.close()
}

/**
 * soul city on its own surface, drawn by its own thread at the display's
 * pace (a choreographer on that thread): the app's window isn't redrawn
 * for it, and the gpu canvas keeps the bitmaps as textures.
 */
@SuppressLint("ViewConstructor")
class CitySurfaceView(context: Context, private val driver: CityDriver, private val onTouch: () -> Unit) :
    SurfaceView(context), SurfaceHolder.Callback {

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    @Volatile private var running = false
    @Volatile private var surfW = 0
    @Volatile private var surfH = 0
    // android 10+: the city's own renderer instead of lockHardwareCanvas. a
    // hardware canvas hands its frame to the shared render thread and returns,
    // so closing the saver tore the surface down under a frame still drawing:
    // the Shield's driver deadlocked the two (an ANR on the key that closed
    // it, Dec 16). destroy() waits for that frame and lets go of the surface
    @Volatile private var hw: android.graphics.HardwareRenderer? = null
    @Volatile private var node: android.graphics.RenderNode? = null

    init {
        holder.addCallback(this)
        isFocusable = false
        isFocusableInTouchMode = false
        // above any other surface in the window (a paused video's), below the window's own ui (the logo)
        setZOrderMediaOverlay(true)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // never more than 1080 lines: the scene is laid out at 1080, and a
        // 1440p phone would only fill more pixels for the same picture
        if (h > 1080) holder.setFixedSize(w * 1080 / h, 1080)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        surfW = width
        surfH = height
        driver.resize(width, height)
        if (Build.VERSION.SDK_INT >= 29 && hw == null) {
            val n = android.graphics.RenderNode("city")
            hw = android.graphics.HardwareRenderer().apply {
                isOpaque = false // like the hardware canvas: a paused video can show through
                setContentRoot(n)
                setSurface(holder.surface)
            }
            node = n
        }
        if (running) return
        running = true
        val ht = HandlerThread("city-render", Process.THREAD_PRIORITY_DISPLAY).also { it.start() }
        thread = ht
        val h = Handler(ht.looper)
        handler = h
        h.post {
            val choreographer = Choreographer.getInstance()
            val frame = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (!running) return
                    render(frameTimeNanos)
                    if (running) choreographer.postFrameCallback(this)
                }
            }
            choreographer.postFrameCallback(frame)
        }
    }

    private fun render(frameNanos: Long) {
        val surface = holder.surface
        if (surface == null || !surface.isValid) return
        val r = hw
        val n = node
        if (r != null && n != null) {
            val w = surfW
            val h = surfH
            n.setPosition(0, 0, w, h)
            val c = n.beginRecording(w, h)
            try {
                driver.draw(c, w, h, frameNanos)
            } finally {
                n.endRecording()
            }
            r.createRenderRequest().setVsyncTime(frameNanos).syncAndDraw()
            return
        }
        val canvas = try {
            surface.lockHardwareCanvas()
        } catch (e: Exception) {
            Log.w(CityArt.TAG, "no canvas: ${e.message}")
            return
        }
        try {
            driver.draw(canvas, surfW, surfH, frameNanos)
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        driver.pause()
        val ht = thread
        var idle = true
        if (ht != null) {
            // wait for the frame in flight: the surface goes once this returns
            val done = java.util.concurrent.CountDownLatch(1)
            handler?.post { done.countDown() }
            idle = done.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
            // again once the frame in flight is done: it may have read the clock after the first
            driver.pause()
            ht.quitSafely()
            thread = null
            handler = null
        }
        // a frame still recording past the wait would draw on a destroyed
        // renderer: then it's let go of without destroy (a leak, never a crash)
        if (idle) releaseRenderer() else { hw = null; node = null }
    }

    /** the render thread finishes the last frame, then lets go of the surface */
    private fun releaseRenderer() {
        val r = hw ?: return
        hw = null
        node = null
        if (Build.VERSION.SDK_INT >= 29) {
            // destroy() waits on the render thread and lets go of the surface. never
            // setSurface(null): android 11's RenderProxy acquires the null window (SIGSEGV)
            r.stop()
            r.destroy()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) onTouch()
        return true
    }
}

/**
 * soul city drawn in the app's own window, a frame per vsync: the other
 * way to host it, kept to measure against the surface (see [CityHost]).
 */
@SuppressLint("ViewConstructor")
class CityCanvasView(context: Context, private val driver: CityDriver, private val onTouch: () -> Unit) : View(context) {
    init {
        isFocusable = false
        isFocusableInTouchMode = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        driver.resize(w, h)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) driver.pause()
    }

    override fun onDraw(canvas: Canvas) {
        driver.draw(canvas, width, height, System.nanoTime())
        postInvalidateOnAnimation()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) onTouch()
        return true
    }
}

/** which view draws the city: the surface, unless `setprop debug.ssync.cityhost view` (for measuring) */
object CityHost {
    /** release builds always take the surface: no process is started on the main thread to ask */
    fun useSurface(): Boolean = if (!net.ssync.app.BuildConfig.DEBUG) true else runCatching {
        val p = Runtime.getRuntime().exec(arrayOf("getprop", "debug.ssync.cityhost"))
        p.inputStream.bufferedReader().use { it.readText().trim() } != "view"
    }.getOrDefault(true)
}

/**
 * the journey clock: held at [startAt] until started, then running with the
 * display's frame times, and stopped while the saver is out of sight (it
 * picks up where it was, so the street it comes back to is the one held)
 */
class JourneyClock(private val startAt: Double) {
    @Volatile private var origin = 0L
    @Volatile private var started = false
    @Volatile private var pausedAt = 0L

    fun start(now: Long) {
        origin = now
        pausedAt = 0L
        started = true
    }

    fun pause(now: Long) {
        if (started && pausedAt == 0L) pausedAt = now
    }

    fun t(now: Long): Double {
        if (!started) return startAt
        val p = pausedAt
        if (p != 0L) {
            // a frame from before the pause (one already drawing when the
            // surface went) reads its own time and leaves the pause standing
            if (now < p) return startAt + (now - origin) / 1e9
            origin += now - p
            pausedAt = 0L
        }
        return startAt + (now - origin) / 1e9
    }
}
