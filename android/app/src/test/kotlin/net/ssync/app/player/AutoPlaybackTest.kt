package net.ssync.app.player

import net.ssync.player.AutoPick
import net.ssync.player.Clock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** auto quality's step-down on this device: a seek or the start isn't a
 *  stall, two real stalls step down a rung, a thin shrinking buffer steps
 *  down before it stalls, and stepping down keeps the same file */
class AutoPlaybackTest {
    private var t = 1_000_000L
    private lateinit var auto: AutoPlayback

    @Before fun setUp() {
        Clock.now = { t }
        auto = AutoPlayback(api = dummyApi(), context = null, now = { t })
        t += 10_000L // past the start
    }

    @After fun tearDown() {
        Clock.now = { 0L }
    }

    @Test fun twoRealStallsInAMinuteStepDownARung() {
        auto.pick = AutoPick(quality = "original", converts = false, fileId = "12", itemId = "6")
        assertFalse(auto.buffering())
        t += 20_000L
        assertTrue(auto.buffering())
        assertEquals("720p", auto.capForTest())
    }

    @Test fun aFourKConversionStepsDownTo1080pNot720p() {
        auto.pick = AutoPick(quality = "original", converts = true, fileId = "12", itemId = "6", outHeight = 2160)
        assertFalse(auto.buffering())
        t += 20_000L
        assertTrue(auto.buffering())
        assertEquals("1080p", auto.capForTest())
    }

    @Test fun a2160pRungStepsDownTo1080p() {
        auto.pick = AutoPick(quality = "2160p", converts = true, fileId = "12", itemId = "6")
        assertFalse(auto.buffering())
        t += 20_000L
        assertTrue(auto.buffering())
        assertEquals("1080p", auto.capForTest())
    }

    @Test fun stallsFarApartDontCount() {
        assertFalse(auto.buffering())
        t += 90_000L
        assertFalse(auto.buffering())
    }

    @Test fun aSeekOrTheStartIsNotAStall() {
        auto.seeked()
        t += 1_000L
        assertFalse(auto.buffering())
        t += 1_000L
        assertFalse(auto.buffering())
        val fresh = AutoPlayback(api = dummyApi(), context = null, now = { t })
        assertFalse(fresh.buffering())
        t += 1_000L
        assertFalse(fresh.buffering())
    }

    @Test fun aThinShrinkingBufferStepsDownBeforeItStalls() {
        t += 10_000L
        assertFalse(auto.thinBuffer(9_000L, leftMs = 600_000L))
        t += 8_000L
        assertFalse(auto.thinBuffer(6_000L, leftMs = 600_000L))
        t += 8_000L
        assertTrue(auto.thinBuffer(3_000L, leftMs = 600_000L))
        assertEquals("720p", auto.capForTest())
    }

    @Test fun aThinButSteadyBufferDoesnt() {
        t += 10_000L
        assertFalse(auto.thinBuffer(3_500L, leftMs = 600_000L))
        t += 16_000L
        assertFalse(auto.thinBuffer(3_400L, leftMs = 600_000L))
    }

    @Test fun theLastSecondsOfAVideoAreNoStall() {
        // everything is here, so what's ahead gets less until it's over
        for (left in 20_000L downTo 0L step 500L) {
            t += 500L
            assertFalse("$left ms left", auto.thinBuffer(aheadMs = left, leftMs = left))
        }
        assertEquals(null, auto.capForTest())
    }

    @Test fun aVideoOfUnknownLengthStillStepsDown() {
        t += 10_000L
        assertFalse(auto.thinBuffer(9_000L, leftMs = -1L))
        t += 16_000L
        assertTrue(auto.thinBuffer(3_000L, leftMs = -1L))
    }

    @Test fun stepsStopAtTheBottomRung() {
        auto.pick = AutoPick(quality = "480p", converts = true, fileId = "12", itemId = "6")
        auto.buffering()
        t += 5_000L
        assertFalse(auto.buffering())
    }

    @Test fun steppingDownKeepsTheFileThatIsPlaying() {
        auto.pick = AutoPick(quality = "1080p", converts = true, fileId = "12", itemId = "6")
        assertEquals("6", auto.itemFor("5"))
        assertEquals("12", auto.partFor(null))
        assertEquals("1080p", auto.quality())
    }

    private fun dummyApi() = net.ssync.player.PlayerApiClient(
        baseUrl = "http://localhost",
        pinnedAuthenticatedClient = okhttp3.OkHttpClient(),
    )
}
