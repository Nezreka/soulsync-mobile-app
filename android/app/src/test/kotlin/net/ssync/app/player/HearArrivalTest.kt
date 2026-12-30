package net.ssync.app.player

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** identify, tapped outside the app: whose tap counts, and what comes before the microphone */
class HearArrivalTest {
    private val ours = "a".repeat(48)

    private fun counts(given: String = ours, link: String? = HearArrival.LINK, flags: Int = Intent.FLAG_ACTIVITY_NEW_TASK) =
        HearArrival.counts(given, ours, link, flags)

    @Test
    fun `only our own tap listens`() {
        assertTrue(counts())
        assertFalse("another app made it up", counts(given = "b".repeat(48)))
        assertFalse(counts(given = ""))
        assertFalse("another page", counts(link = "/player/home"))
        assertFalse(counts(link = null))
    }

    @Test
    fun `the same tap out of the recent apps isn't one`() {
        assertFalse(counts(flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
    }

    @Test
    fun `nothing tapped, nothing listens`() {
        HearArrival.drop()
        assertEquals(HearArrival.State.NONE, HearArrival.state.value)
        assertFalse(HearArrival.consume(now = 0))
        assertFalse(HearArrival.interrupted(now = 0))
    }

    @Test
    fun `a no that came at once was the lock screen's own`() {
        assertTrue(HearArrival.byItself(askedAt = 1_000, now = 1_040))
        assertFalse("somebody looked at it and went back", HearArrival.byItself(askedAt = 1_000, now = 2_500))
    }

    private fun arrive(now: Long) {
        HearArrival.drop()
        HearArrival.arm(now)
        assertFalse("not before the unlock", HearArrival.consume(now))
        HearArrival.unlocked()
    }

    @Test
    fun `one tap listens once, and not for ever`() {
        arrive(1_000)
        assertTrue(HearArrival.consume(5_000))
        assertFalse(HearArrival.consume(5_001))
        arrive(1_000)
        assertFalse("picked a profile, had a coffee", HearArrival.consume(1_001 + HearArrival.GOOD_FOR_MS))
    }

    @Test
    fun `the phone's own panel closing over the page doesn't use the tap up`() {
        arrive(1_000)
        assertTrue(HearArrival.consume(2_000))
        assertTrue(HearArrival.interrupted(2_400))
        assertTrue("back in front", HearArrival.consume(3_000))
        assertTrue(HearArrival.interrupted(3_100))
        assertTrue(HearArrival.consume(3_500))
        assertFalse("three starts are enough", HearArrival.interrupted(3_600))
        assertFalse(HearArrival.consume(3_700))
    }

    @Test
    fun `somebody who leaves has left`() {
        arrive(1_000)
        assertTrue(HearArrival.consume(2_000))
        assertFalse(HearArrival.interrupted(2_001 + HearArrival.SETTLES_IN_MS))
        arrive(1_000)
        assertTrue(HearArrival.consume(2_000))
        assertTrue(HearArrival.interrupted(2_500))
        assertFalse("back a while later", HearArrival.consume(60_000))
    }

    private fun source(name: String) =
        File("src/main/kotlin/net/ssync/app/$name.kt").readText().replace("\r\n", "\n")

    @Test
    fun `an arrival is the button's own tap, so the first ask and the permission come first`() {
        val hear = source("player/HearScreen")
        assertTrue(hear.contains("lifecycle.withResumed { if (HearArrival.consume()) onListenTap() }"))
        val tap = hear.substringAfter("fun onListenTap() {").substringBefore("\n    }\n")
        val order = listOf("honestyShown()", "micGranted()", "startCapture()").map(tap::indexOf)
        assertTrue("$order", order.all { it >= 0 } && order == order.sorted())
        assertEquals("only the page starts it", 1, Regex("HearArrival\\.consume").findAll(hear).count())
    }

    @Test
    fun `on a locked phone the buttons open the page over the lock screen`() {
        val surfaces = source("player/HearSurfaces")
        val tile = surfaces.substringAfter("class HearTileService").substringBefore("class HearWidget")
        assertTrue(tile.contains("if (isLocked) HearLockActivity.pending(this) else HearArrival.pending(this)"))
        assertTrue(tile.contains("if (isLocked) HearLockActivity.intent(this) else HearArrival.intent(this)"))
        val notice = surfaces.substringAfter("private fun showNotice").substringBefore("private fun shortcut")
        assertTrue(notice.contains(".setContentIntent(HearLockActivity.pending(app))"))
        assertFalse("android wants the unlock for a button in it", notice.contains("addAction"))
    }

    @Test
    fun `that page is the only one up there, and only our own buttons open it`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertEquals(1, Regex("android:showWhenLocked").findAll(manifest).count())
        val page = manifest.substringAfter("android:name=\".player.HearLockActivity\"").substringBefore("/>")
        assertTrue(page.contains("android:showWhenLocked=\"true\""))
        assertTrue("nobody else opens it", page.contains("android:exported=\"false\""))
        assertFalse("it brings nothing else up", page.contains("inheritShowWhenLocked"))
        assertFalse("setShowWhenLocked" in source("MainActivity"))
        val lock = source("player/HearLockActivity")
        val open = lock.substringAfter("private fun open(").substringBefore("\n    }\n")
        assertEquals("the app is only opened past the lock", 1, Regex("startActivity\\(").findAll(open).count())
        assertTrue(open.contains("if (guard == null || !guard.isKeyguardLocked) return through()"))
        assertTrue(open.contains("override fun onDismissSucceeded() = through()"))
        assertEquals("and on a phone that isn't locked", 3, Regex("startActivity\\(").findAll(lock).count())
        assertEquals(2, Regex("if \\(!locked\\(\\)").findAll(lock).count())
    }

    @Test
    fun `a dark screen ends it, whenever android gets around to saying so`() {
        // onStop came seconds late on a busy phone, and the page still lay over
        // the lock screen for whoever woke it before that
        val lock = source("player/HearLockActivity")
        val pause = lock.substringAfter("override fun onPause() {").substringBefore("\n    }\n")
        assertTrue(pause.contains("isInteractive == false) gone(dark = true)"))
        assertTrue("not over the pin's question", pause.contains("if (!asking && "))
        val back = lock.substringAfter("override fun onResume() {").substringBefore("\n    }\n")
        assertTrue("woken at once, it stays", back.contains("hands.removeCallbacks(leave)"))
    }

    @Test
    fun `the first time belongs into the app`() {
        val listen = source("player/HearLockActivity").substringAfter("private fun listen() {").substringBefore("\n    }\n")
        assertTrue(listen.indexOf("if (mayListen())") in 0 until listen.indexOf("listening.start()"))
        assertTrue(source("player/HearLockActivity").contains("HearPlace.explained(this) &&"))
    }

    @Test
    fun `one tap is one listen over the lock screen too`() {
        val tap = HearTap()
        assertFalse("nobody tapped", tap.take(1_000))
        tap.tapped()
        assertTrue(tap.take(2_000))
        assertFalse(tap.take(2_100))
        assertTrue("the panel closed over it", tap.interrupted(2_500))
        assertTrue(tap.take(3_000))
        assertFalse("somebody left", tap.interrupted(3_001 + HearArrival.SETTLES_IN_MS))
        assertFalse(tap.take(9_000))
        tap.tapped()
        assertTrue(tap.take(10_000))
        assertTrue(tap.interrupted(10_100))
        assertFalse("back a while later", tap.take(60_000))
        tap.tapped()
        repeat(2) { assertTrue(tap.take(70_000L + it)); assertTrue(tap.interrupted(70_000L + it)) }
        assertTrue(tap.take(70_010))
        assertFalse("three starts are enough", tap.interrupted(70_020))
    }

    @Test
    fun `only the two pages touch the microphone`() {
        listOf("player/HearSurfaces", "player/HearArrival", "MainActivity").forEach { name ->
            val text = source(name)
            assertFalse(name, "HearRecorder" in text || "HearListening(" in text || "AudioRecord" in text)
        }
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse("no service may hold the microphone", "foregroundServiceType=\"microphone\"" in manifest || "FOREGROUND_SERVICE_MICROPHONE" in manifest)
    }
}
