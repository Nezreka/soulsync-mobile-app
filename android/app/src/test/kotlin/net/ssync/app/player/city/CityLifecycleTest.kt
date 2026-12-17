package net.ssync.app.player.city

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * the city on a shared tv: what happens when the pack changes mid-show, the
 * app goes out of sight, something else wants the speaker, or the saver
 * closes while its art is still loading
 */
class CityLifecycleTest {
    private fun src(path: String): String = File("src/main/kotlin/net/ssync/app/player/$path").readText().replace("\r\n", "\n")

    // ------------------------------------------------------------ a new pack mid-show gets a new view

    @Test
    fun aNewDriverGetsANewView() {
        val saver = src("city/CitySaver.kt")
        assertTrue(Regex("""key\(driver\) \{\n\s+AndroidView\(""").containsMatchIn(saver))
    }

    // ------------------------------------------------------------ closing while art loads never throws

    @Test
    fun aClosedPoolRefusesQuietly() {
        val pool = Executors.newSingleThreadExecutor()
        val ran = AtomicBoolean(false)
        assertTrue(SafeExecutor.submit(pool) { ran.set(true) })
        pool.shutdown()
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS))
        assertTrue(ran.get())
        // shut down: a refusal, not a RejectedExecutionException on the drawing thread
        assertFalse(SafeExecutor.submit(pool) { })
        val now = Executors.newSingleThreadExecutor().also { it.shutdownNow() }
        assertFalse(SafeExecutor.submit(now) { })
    }

    @Test
    fun theArtNeverHandsThePoolATaskDirectly() {
        val art = src("city/CityArt.kt")
        assertFalse(art.contains("pool.execute"))
        assertTrue(art.contains("if (!queued) loading.remove(file)"))
    }

    // ------------------------------------------------------------ the pad

    @Test
    fun thePadYieldsTheSpeaker() {
        var s = PadFocus.State(held = true)
        assertTrue(PadFocus.plays(s, visible = true))
        // out of sight (home, the tv's own saver after the 2 h hold): silent
        assertFalse(PadFocus.plays(s, visible = false))
        // a notification's chime: ducked, still playing
        s = PadFocus.onChange(s, android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertTrue(PadFocus.plays(s, true))
        assertTrue(PadFocus.volume(s) < 0.5f)
        // a call or an assistant: paused, then back at full volume
        s = PadFocus.onChange(s, android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertFalse(PadFocus.plays(s, true))
        s = PadFocus.onChange(s, android.media.AudioManager.AUDIOFOCUS_GAIN)
        assertTrue(PadFocus.plays(s, true))
        assertEquals(1f, PadFocus.volume(s))
        // music started elsewhere: the pad is done for this show
        s = PadFocus.onChange(s, android.media.AudioManager.AUDIOFOCUS_LOSS)
        assertFalse(PadFocus.plays(s, true))
        assertFalse(PadFocus.plays(PadFocus.State(), true))
    }

    @Test
    fun thePadAsksPolitelyAndFollowsTheApp() {
        val saver = src("city/CitySaver.kt")
        assertTrue(saver.contains("AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)"))
        assertTrue(Regex("""Lifecycle\.Event\.ON_STOP -> pad\.onStop\(\)""").containsMatchIn(saver))
        assertTrue(Regex("""Lifecycle\.Event\.ON_START -> pad\.onStart\(\)""").containsMatchIn(saver))
        // one pad per server, pack and file: the old one is let go of first
        assertTrue(saver.contains("key(serverUrl, pack.version, pack.audio) { CityPad(serverUrl, client, pack.version, pack.audio) }"))
        assertTrue(Regex("""onDispose \{\n\s+lifecycle\.removeObserver\(observer\)\n\s+pad\.release\(\)""").containsMatchIn(saver))
    }

    @Test
    fun thePadIsKeptByVersionOutsideTheHttpCache() {
        val dir = File("build/tmp/city-pad-test").apply { deleteRecursively(); mkdirs() }
        val a = CityPack.padFile(dir, "3f9a1c", "audio/city-pad.wav")
        val b = CityPack.padFile(dir, "77aa00", "audio/city-pad.wav")
        assertNotEquals(a, b)
        assertEquals("city-pad.wav", a.name)
        assertEquals("unversioned", CityPack.padFile(dir, "", "audio/city-pad.wav").parentFile!!.name)
        // a version can't climb out of the folder
        assertEquals(dir, CityPack.padFile(dir, "../../x", "audio/city-pad.wav").parentFile!!.parentFile)
        assertEquals(dir, CityPack.padFile(dir, "..", "audio/city-pad.wav").parentFile!!.parentFile)
        assertNotEquals("screensaver", CityPack.PAD_DIR)
        a.parentFile!!.mkdirs(); a.writeText("old")
        b.parentFile!!.mkdirs(); b.writeText("new")
        CityPack.prunePads(dir, b)
        assertFalse(a.exists())
        assertTrue(b.exists())
        dir.deleteRecursively()
    }

    // ------------------------------------------------------------ the main thread on open

    @Test
    fun openingTheSaverDoesNoWorkOnTheMainThread() {
        val view = src("city/CityView.kt")
        // a release build never starts a process to ask which view
        assertTrue(view.contains("fun useSurface(): Boolean = if (!net.ssync.app.BuildConfig.DEBUG) true else runCatching {"))
        // the effects decode on the art thread
        assertTrue(view.contains("art.loadEffects(CityArt.EFFECTS) { json -> scene.effects(json) }"))
        val art = src("city/CityArt.kt")
        assertTrue(Regex("""fun loadEffects\(names: List<String>, then: \(String\) -> Unit\) \{\n\s+val queued = SafeExecutor\.submit\(pool\)""").containsMatchIn(art))
        assertTrue(view.contains("if (art.effectsReady && art.tilesReady(want))"))
    }

    // ------------------------------------------------------------ over a paused video

    @Test
    fun theCitySitsAboveAPausedVideosSurface() {
        assertTrue(src("city/CityView.kt").contains("setZOrderMediaOverlay(true)"))
    }

    // ------------------------------------------------------------ no holes

    @Test
    fun oldTilesStayUntilTheNewAreIn() {
        val held = setOf("world-1", "world-2", "water-night-12")
        val want = setOf("world-2", "world-3", "water-day-12")
        // the new ones still loading: nothing goes
        assertEquals(emptySet<String>(), TileScheduler.toDrop(held, want) { it in held })
        // all in: the old ones go
        assertEquals(setOf("world-1", "water-night-12"), TileScheduler.toDrop(held + want, want) { true })
        val scene = src("city/CityScene.kt")
        assertTrue(scene.contains("pack.layer(layer, if (variant == \"day\") \"night\" else \"day\", CityLogic.tileAsset(want.road, pack.tiles))"))
    }

    @Test
    fun theJourneyWaitsWhileOutOfSight() {
        val c = JourneyClock(10.0)
        assertEquals(10.0, c.t(5_000_000_000L), 0.0)
        c.start(1_000_000_000L)
        assertEquals(12.0, c.t(3_000_000_000L), 1e-9)
        c.pause(3_000_000_000L)
        // a minute away: it picks up where it was
        assertEquals(12.0, c.t(63_000_000_000L), 1e-9)
        assertEquals(13.0, c.t(64_000_000_000L), 1e-9)
        // pausing twice keeps the first moment
        c.pause(64_000_000_000L)
        c.pause(70_000_000_000L)
        assertEquals(13.0, c.t(80_000_000_000L), 1e-9)
        assertTrue(src("city/CityView.kt").contains("running = false\n        driver.pause()"))
    }

    @Test
    fun aFrameFromBeforeThePauseDoesntEndIt() {
        val c = JourneyClock(0.0)
        c.start(0L)
        c.pause(10_000_000_000L)
        // the frame already drawing when the surface went: its vsync is from before the pause
        assertEquals(9.984, c.t(9_984_000_000L), 1e-9)
        // an hour later the city comes back where it was, no jump
        assertEquals(10.0, c.t(3_610_000_000_000L), 1e-9)
        assertEquals(11.0, c.t(3_611_000_000_000L), 1e-9)
        assertTrue(src("city/CityView.kt").contains("idle = done.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)\n            // again once the frame in flight is done: it may have read the clock after the first\n            driver.pause()"))
    }

    @Test
    fun closingTheSaverWaitsForTheLastFrameBeforeTheSurfaceGoes() {
        // the Shield's ANR (Dec 16): lockHardwareCanvas hands its frame to the
        // shared render thread and returns, so the surface was torn down under
        // a frame still drawing. the city's own renderer is destroyed first:
        // destroy() waits for that frame and lets go of the surface
        val view = src("city/CityView.kt")
        assertTrue(view.contains("r.createRenderRequest().setVsyncTime(frameNanos).syncAndDraw()"))
        assertTrue(view.contains("r.stop()\n            r.destroy()"))
        // android 11 crashes (SIGSEGV in RenderProxy::setSurface) on a null surface
        assertFalse(view.contains("setSurface(null)\n"))
        assertTrue(view.contains("if (idle) releaseRenderer() else { hw = null; node = null }"))
        val destroyed = view.substringAfter("override fun surfaceDestroyed")
        assertTrue(destroyed.indexOf("ht.quitSafely()") in 0 until destroyed.indexOf("releaseRenderer()"))
    }

    @Test
    fun theClockFollowsTheDevicesSetting() {
        assertEquals("9:05 PM", CityLogic.clockText(21, 5, false))
        assertEquals("12:00 AM", CityLogic.clockText(0, 0, false))
        assertEquals("12:30 PM", CityLogic.clockText(12, 30, false))
        assertEquals("21:05", CityLogic.clockText(21, 5, true))
        assertEquals("00:00", CityLogic.clockText(0, 0, true))
        assertTrue(src("city/CitySaver.kt").contains("driver.scene.h24 = android.text.format.DateFormat.is24HourFormat(context)"))
    }

    // ------------------------------------------------------------ two threads, one scene

    @Test
    fun theSizeCrossesToTheDrawingThread() {
        val view = src("city/CityView.kt")
        assertTrue(view.contains("@Volatile private var pendingSize = 0L"))
        assertTrue(Regex("""fun clock\(frameNanos: Long\): Double \{\n\s+applySize\(\)""").containsMatchIn(view))
        val scene = src("city/CityScene.kt")
        assertTrue(scene.contains("@Volatile var w = 1920.0"))
        assertTrue(scene.contains("@Volatile private var skyAt = -99.0"))
        assertTrue(src("city/CityArt.kt").contains("private val effects = ConcurrentHashMap<String, Bitmap>()"))
    }
}
