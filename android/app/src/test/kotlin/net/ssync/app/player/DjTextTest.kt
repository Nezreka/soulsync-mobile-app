package net.ssync.app.player

import java.io.File
import net.ssync.player.DjMode
import net.ssync.player.DjState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** what the DJ says, and where it's to be found */
class DjTextTest {
    private val bridge = DjMode("bridge", "Bridge", "", holds = false)
    private val song = ActivePlayable(itemType = "track", itemId = "1", title = "Kyoto", streamUrl = "http://s/api/player/stream/track/1")

    @Test
    fun itSaysWhatItsDoing() {
        assertEquals("Off", DjText.now(DjState()))
        assertEquals("Bridge", DjText.now(DjState(bridge)))
        assertEquals(DjText.WHAT, DjText.line(DjState(), null))
        assertEquals("Looking for songs…", DjText.line(DjState(bridge, busy = true), null))
        assertTrue(DjText.line(DjState(bridge, ahead = 1), null).startsWith("One of its songs"))
        assertTrue(DjText.line(DjState(bridge, ahead = 4), null).startsWith("4 of its songs"))
        assertTrue(DjText.line(DjState(bridge), null).startsWith("Nothing of its"))
        assertEquals("the server's words come first", "No gap.", DjText.line(DjState(bridge, line = "No gap."), null))
        assertEquals("and why it can't be changed before those", "On the TV", DjText.line(DjState(bridge, line = "No gap."), "On the TV"))
    }

    @Test
    fun aSongOfItsSaysHowItWasPicked() {
        val pick = song.copy(djMode = "surprise", djWay = "bridge")
        assertEquals("Bridge", DjText.of(pick, listOf(bridge)))
        assertEquals("before the server told the names", "DJ", DjText.of(pick, null))
        assertNull(DjText.of(song, listOf(bridge)))
    }

    @Test
    fun onlyInAQueueThatsYours() {
        assertTrue(DjText.fits(song))
        assertFalse(DjText.fits(null))
        assertFalse(DjText.fits(song.copy(itemType = "podcast")))
        assertFalse("a music channel", DjText.fits(song.copy(isLiveGuide = true)))
        assertFalse("a watch party", DjText.fits(song.copy(partyId = "p")))
        assertFalse("a friend's song", DjText.fits(song.copy(streamUrl = "http://s/api/friends/3/api/player/stream/track/2")))
    }

    @Test
    fun itsListStaysWhileTheQueueChanges() {
        // queueEditable is false for a moment after each change: the rows went, and with them the place and a tv's focus
        for (file in listOf("DjSheet.kt" to "val elsewhere = coordinator.queueAway", "QueueList.kt" to "if (coordinator.queueAway != null || "))
            assertTrue(file.first, File("src/main/kotlin/net/ssync/app/player/${file.first}").readText().contains(file.second))
        val away = File("src/main/kotlin/net/ssync/app/player/PlaybackCoordinator.kt").readText().substringAfter("val queueAway: String? get() =").substringBefore("\n")
        assertFalse(away.contains("queueLive") || away.contains("queueEditable"))
    }

    @Test
    fun itsMarksStayOnASongThatPlaysAgain() {
        val made = File("src/main/kotlin/net/ssync/app/player/PlaybackCoordinator.kt").readText()
        for (mark in listOf("DJ_MODE", "DJ_WAY")) {
            assertTrue(mark, made.contains("extras?.getString(QueueMarks.$mark)"))
            assertTrue(mark, made.contains("putString(QueueMarks.$mark, it)"))
        }
    }
}
