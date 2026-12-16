package net.ssync.app.player.city

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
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
    val art = CityArt(client, serverUrl, scale, pack.version, context.assets)
    val scene: CityScene
    private var startNanos = 0L
    @Volatile var ready = false
        private set
    private var lastHold = -1.0

    // frames per 10 s, for the log (adb logcat -s SoulCity)
    private var statFrames = 0
    private var statStart = 0L
    private var statWorst = 0L
    private var lastFrame = 0L
    private var statDraw = 0L

    init {
        art.loadEffects(CityArt.EFFECTS)
        val fxJson = runCatching { context.assets.open("city/effects.json").bufferedReader().use { it.readText() } }.getOrDefault("{}")
        scene = CityScene(pack, art, fxJson)
    }

    /** lay the scene out for a surface [width] x [height] px: 1080 units tall */
    fun resize(width: Int, height: Int) {
        if (height > 0) scene.resize(width * 1080.0 / height)
        lastHold = -1.0
    }

    /** the journey clock for a frame at [frameNanos], holding it at 0 until the first street is in */
    fun clock(frameNanos: Long): Double {
        if (!ready) {
            val want = scene.wantedTiles(startAt)
            art.holdTiles(want)
            if (art.tilesReady(want)) {
                ready = true
                startNanos = frameNanos
                Handler(Looper.getMainLooper()).post(onReady)
            }
            return startAt
        }
        val t = startAt + (frameNanos - startNanos) / 1e9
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
    private var surfW = 0
    private var surfH = 0

    init {
        holder.addCallback(this)
        isFocusable = false
        isFocusableInTouchMode = false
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
        val ht = thread ?: return
        // wait for the frame in flight: the surface goes once this returns
        val done = java.util.concurrent.CountDownLatch(1)
        handler?.post { done.countDown() }
        done.await(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        ht.quitSafely()
        thread = null
        handler = null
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
    fun useSurface(): Boolean = runCatching {
        val p = Runtime.getRuntime().exec(arrayOf("getprop", "debug.ssync.cityhost"))
        p.inputStream.bufferedReader().use { it.readText().trim() } != "view"
    }.getOrDefault(true)
}
