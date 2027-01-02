package net.ssync.app.player

import net.ssync.player.AutoMix
import net.ssync.player.SongEnd
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMixSettingTest {
    @After fun calm() { SongEnd.stops = false }

    @Test
    fun nowPlayingNamesTheWayIntoTheNextSong() {
        assertEquals("Crossfade 4s", mixLabel(DeviceDisplayPrefs()))
        assertNull(mixLabel(DeviceDisplayPrefs(crossfadeSeconds = 0)))
        assertEquals("Smart Fades", mixLabel(DeviceDisplayPrefs(autoMix = AutoMix.SMART)))
        // dj mode picks its own length, so the crossfade time isn't what happens
        assertEquals("Beat mix", mixLabel(DeviceDisplayPrefs(autoMix = AutoMix.DJ, crossfadeSeconds = 0)))
    }

    /** "end of this song" stops there: the service must not blend the next one into it */
    @Test
    fun sleepingAtTheEndOfTheSongTellsThePlayer() {
        val phone = FakeServer { null }.coordinator
        phone.sleepAtEndOfThisItem()
        assertTrue(phone.sleepAtEndOfItem && SongEnd.stops)
        phone.setSleepTimer(0)
        assertFalse(phone.sleepAtEndOfItem || SongEnd.stops)

        phone.sleepAtEndOfThisItem()
        phone.setSleepTimer(30)
        assertFalse("a timer in minutes replaces it", SongEnd.stops)
        phone.setSleepTimer(0)

        // it went to sleep: tomorrow's songs blend again
        phone.sleepAtEndOfThisItem()
        val until = System.currentTimeMillis() + 5_000
        while (SongEnd.stops && System.currentTimeMillis() < until) Thread.sleep(20)
        assertFalse(SongEnd.stops)
    }
}
