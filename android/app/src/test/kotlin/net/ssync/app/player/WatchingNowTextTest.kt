package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchingNowTextTest {
    @Test
    fun `says who is doing what, in plain words`() {
        assertEquals("Mia is watching", WatchingNowText.status("Mia", false, "episode", true, null))
        assertEquals("You're watching", WatchingNowText.status("Mia", true, "movie", true, null))
        assertEquals("Sam is listening", WatchingNowText.status("Sam", false, "track", true, null))
        assertEquals("Sam paused", WatchingNowText.status("Sam", false, "movie", false, null))
        assertEquals("Mia is on CH 5 · NBC", WatchingNowText.status("Mia", false, "channel", true, "CH 5 · NBC"))
    }

    @Test
    fun `the time line says where they are and how long is left`() {
        assertEquals("12:03 of 42:10 · 30 min left", WatchingNowText.timeLine(723.0, 2530.0))
        assertEquals("1:00:00 of 2:30:00 · 1 h 30 min left", WatchingNowText.timeLine(3600.0, 9000.0))
        assertEquals("41:50 of 42:10 · under a minute left", WatchingNowText.timeLine(2510.0, 2530.0))
        assertEquals("at 5:00", WatchingNowText.timeLine(300.0, null))
        assertNull(WatchingNowText.timeLine(0.0, null))
    }

    @Test
    fun `OK watches from their place, or carries on your own here`() {
        assertEquals("Watch here from 12:03", WatchingNowText.joinLabel(false, false, 723.0))
        assertEquals("Continue here from 12:03", WatchingNowText.joinLabel(true, false, 723.0))
        assertEquals("Watch here", WatchingNowText.joinLabel(false, false, 2.0))
        assertEquals("Tune in here", WatchingNowText.joinLabel(false, true, 723.0))
    }

    @Test
    fun `lists who you started it with, without a wall of names`() {
        assertNull(WatchingNowText.withLine(emptyList()))
        assertEquals("With Mia", WatchingNowText.withLine(listOf("Mia", "Mia", "")))
        assertEquals("With Mia and Sam", WatchingNowText.withLine(listOf("Mia", "Sam")))
        assertEquals("With Mia, Sam and Jo", WatchingNowText.withLine(listOf("Mia", "Sam", "Jo")))
        assertEquals("With Mia, Sam and 3 more", WatchingNowText.withLine(listOf("Mia", "Sam", "Jo", "Al", "Bo")))
    }

    @Test
    fun `a party says whether it's live, waiting or when it starts`() {
        assertEquals("Live · 12:03", WatchingNowText.partyStatus("playing", 723.0, 2, 3, null, 0.0))
        assertEquals("Paused · 12:03", WatchingNowText.partyStatus("paused", 723.0, 2, 3, null, 0.0))
        assertEquals("In the lobby · 2 of 3 ready", WatchingNowText.partyStatus("lobby", 0.0, 2, 3, null, 0.0))
        assertEquals("Starts in 20 min", WatchingNowText.partyStatus("scheduled", 0.0, 0, 1, 1200.0, 0.0))
        assertEquals("Starts in 2 h 5 min", WatchingNowText.partyStatus("scheduled", 0.0, 0, 1, 7500.0, 0.0))
        assertEquals("Starting now", WatchingNowText.partyStatus("scheduled", 0.0, 0, 1, 10.0, 60.0))
    }

    @Test
    fun `the summary counts screens and parties, and says when it's quiet`() {
        assertEquals("2 screens playing · 1 watch party", WatchingNowText.summary(2, 1))
        assertEquals("1 screen playing", WatchingNowText.summary(1, 0))
        assertEquals("Nothing playing right now", WatchingNowText.summary(0, 0))
    }

    @Test
    fun `only video can be a watch party`() {
        assertEquals(true, WatchingNowText.canParty("episode"))
        assertEquals(false, WatchingNowText.canParty("track"))
    }
}
