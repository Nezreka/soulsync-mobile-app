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
    fun `the tile asks a locked phone to be unlocked now, not some time later`() {
        val tile = source("player/HearSurfaces").substringAfter("class HearTileService").substringBefore("class HearWidget")
        assertTrue(tile.contains("if (isLocked) HearDoorActivity.intent(this) else HearArrival.intent(this)"))
        val door = source("player/HearDoorActivity")
        assertTrue("asked for before it opens", door.contains("override fun onDismissSucceeded() = through()"))
        assertTrue("not wanted after all", door.contains("< NOT_A_PERSON_MS) again() else finish()"))
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("nobody else opens it", manifest.substringAfter("HearDoorActivity").substringBefore("/>").contains("android:exported=\"false\""))
    }

    @Test
    fun `nothing outside the page touches the microphone`() {
        listOf("player/HearSurfaces", "player/HearArrival", "player/HearDoorActivity", "MainActivity").forEach { name ->
            val text = source(name)
            assertFalse(name, "HearRecorder" in text || "AudioRecord" in text || "startCapture" in text)
        }
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse("no service may hold the microphone", "foregroundServiceType=\"microphone\"" in manifest || "FOREGROUND_SERVICE_MICROPHONE" in manifest)
        assertFalse("the app never draws over a locked phone", "showWhenLocked" in manifest || "setShowWhenLocked" in source("MainActivity"))
    }
}
