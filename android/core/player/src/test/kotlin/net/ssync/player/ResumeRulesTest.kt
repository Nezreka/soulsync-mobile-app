package net.ssync.player

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** resume and start over mean what the web player's mean */
class ResumeRulesTest {
    @Test
    fun `a resume point needs more than 15 seconds and not finished`() {
        assertEquals(0L, ResumeRules.resumePointMs(15_000L))
        assertEquals(15_001L, ResumeRules.resumePointMs(15_001L))
        assertEquals(0L, ResumeRules.resumePointMs(12_000L))
        assertEquals(0L, ResumeRules.resumePointMs(600_000L, finished = true))
        assertEquals(16_000L, ResumeRules.resumePointMs(16.0, finished = false))
        assertEquals(0L, ResumeRules.resumePointMs(null, finished = false))
    }

    @Test
    fun `labels read as a clock`() {
        assertEquals("Resume 42:10", ResumeRules.resumeLabel(2_530_000L))
        assertEquals("Resume 0:45", ResumeRules.resumeLabel(45_900L))
        assertEquals("Resume 1:02:03", ResumeRules.resumeLabel(3_723_000L))
        assertEquals("Resumed at 59:59", ResumeRules.chipLabel(3_599_000L))
        assertEquals("1:00:00", ResumeRules.clock(3_600_000L))
    }

    @Test
    fun `no chip under 30 seconds`() {
        assertFalse(ResumeRules.showsChip(29_999L))
        assertTrue(ResumeRules.showsChip(30_000L))
        assertEquals(0L, ResumeRules.plan(StartIntent.AUTO, 20_000L, ask = false).chipFromMs)
        assertEquals(20_000L, ResumeRules.plan(StartIntent.AUTO, 20_000L, ask = false).startMs)
        assertEquals(40_000L, ResumeRules.plan(StartIntent.SAVED, 40_000L, ask = false).chipFromMs)
    }

    @Test
    fun `the hold lasts to min of P and two minutes`() {
        assertEquals(90_000L, ResumeRules.holdUntilMs(90_000L))
        assertEquals(120_000L, ResumeRules.holdUntilMs(2_530_000L))
        assertEquals(0L, ResumeRules.holdUntilMs(0L))
    }

    @Test
    fun `a held item saves nothing until it gets back to the mark`() {
        val holds = StartOverHolds()
        holds.hold("movie:1", 2_530_000L)
        // left after two seconds: continue watching keeps 42:10
        assertFalse(holds.allows("movie:1", 2_000L, finished = false))
        assertFalse(holds.allows("movie:1", 119_000L, finished = false))
        // another item isn't held
        assertTrue(holds.allows("movie:2", 2_000L, finished = false))
        // two minutes in: the new spot counts, and keeps counting after a seek back
        assertTrue(holds.allows("movie:1", 120_000L, finished = false))
        assertTrue(holds.allows("movie:1", 5_000L, finished = false))
    }

    @Test
    fun `a short P lets go once it is passed, and finished never waits`() {
        val holds = StartOverHolds()
        holds.hold("episode:7", 40_000L)
        assertFalse(holds.allows("episode:7", 39_000L, finished = false))
        assertTrue(holds.allows("episode:7", 40_000L, finished = false))
        holds.hold("episode:7", 600_000L)
        assertTrue(holds.allows("episode:7", 1_000L, finished = true))
        assertEquals(0L, holds.heldUntil("episode:7"))
    }

    @Test
    fun `start over plays from 0 and holds, resume never asks`() {
        val over = ResumeRules.plan(StartIntent.START_OVER, 2_530_000L, ask = true)
        assertEquals(StartPlan(0L, holdUntilMs = 120_000L), over)
        val resume = ResumeRules.plan(StartIntent.RESUME, 2_530_000L, ask = true)
        assertEquals(StartPlan(2_530_000L), resume)
        // nothing to start over from: no hold
        assertEquals(StartPlan(0L), ResumeRules.plan(StartIntent.START_OVER, 10_000L, ask = false))
    }

    @Test
    fun `the ask setting asks only for an unchosen start partway through`() {
        assertTrue(ResumeRules.plan(StartIntent.AUTO, 2_530_000L, ask = true).ask)
        assertTrue(ResumeRules.plan(StartIntent.SAVED, 2_530_000L, ask = true).ask)
        assertFalse(ResumeRules.plan(StartIntent.AUTO, 2_530_000L, ask = false).ask)
        assertFalse(ResumeRules.plan(StartIntent.AUTO, 10_000L, ask = true).ask)
        assertFalse(ResumeRules.plan(StartIntent.RESUME, 2_530_000L, ask = true).ask)
        assertFalse(ResumeRules.plan(StartIntent.START_OVER, 2_530_000L, ask = true).ask)
        // a watch party or the guide: as given, no chip, no ask, no hold
        assertEquals(StartPlan(2_530_000L), ResumeRules.plan(StartIntent.SAVED, 2_530_000L, ask = true, partyOrLive = true))
        assertEquals(StartPlan(0L), ResumeRules.plan(StartIntent.START_OVER, 0L, ask = true, partyOrLive = true))
    }

    @Test
    fun `play from beginning shows only for something partway through`() {
        assertTrue(ResumeRules.offersPlayFromBeginning("movie", owned = true, resumePointMs = 60_000L))
        assertTrue(ResumeRules.offersPlayFromBeginning("audiobook", owned = true, resumePointMs = 60_000L))
        assertFalse(ResumeRules.offersPlayFromBeginning("movie", owned = true, resumePointMs = 0L))
        assertFalse(ResumeRules.offersPlayFromBeginning("movie", owned = false, resumePointMs = 60_000L))
        assertFalse(ResumeRules.offersPlayFromBeginning("track", owned = true, resumePointMs = 60_000L))
        assertFalse(ResumeRules.offersPlayFromBeginning("show", owned = true, resumePointMs = 60_000L))
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
        isLenient = true
    }

    @Test
    fun `ask_resume reads false from an older server and is never sent back to one`() {
        val old = json.decodeFromString(PlayerSettings.serializer(), """{"autoplay_next":true}""")
        assertFalse(old.asksToResume)
        // an older server refuses a key it doesn't know: don't send one it never gave
        assertFalse("ask_resume" in json.encodeToString(PlayerSettings.serializer(), old))
        val on = json.decodeFromString(PlayerSettings.serializer(), """{"ask_resume":true}""")
        assertTrue(on.asksToResume)
        val off = on.copy(askResume = false)
        assertTrue(""""ask_resume":false""" in json.encodeToString(PlayerSettings.serializer(), off))
    }

    @Test
    fun `autoplay asks for 10 seconds, a person's tap waits`() {
        assertEquals(10_000L, ResumeRules.askTimeoutMs(autoplay = true))
        assertEquals(null, ResumeRules.askTimeoutMs(autoplay = false))
    }

    @Test
    fun `a slow or failed lookup never holds up the next episode`() = runTest {
        assertEquals(0L, ResumeRules.savedPointOrZero { delay(30_000L); 600.0 to false })
        assertEquals(1_500L, currentTime)
        assertEquals(0L, ResumeRules.savedPointOrZero { throw java.io.IOException("down") })
        assertEquals(0L, ResumeRules.savedPointOrZero { null })
        assertEquals(0L, ResumeRules.savedPointOrZero { 600.0 to true })
        assertEquals(600_000L, ResumeRules.savedPointOrZero { 600.0 to false })
    }

    @Test
    fun `the now playing chip is live for 8 seconds of play after the point`() {
        assertTrue(ResumeRules.chipLive(2_530_000L, 2_530_000L))
        assertTrue(ResumeRules.chipLive(2_530_000L, 2_537_900L))
        assertFalse(ResumeRules.chipLive(2_530_000L, 2_538_000L))
        // started over: gone
        assertFalse(ResumeRules.chipLive(2_530_000L, 1_000L))
        // under 30 s: never
        assertFalse(ResumeRules.chipLive(20_000L, 20_000L))
        assertFalse(ResumeRules.chipLive(0L, 0L))
    }
}
