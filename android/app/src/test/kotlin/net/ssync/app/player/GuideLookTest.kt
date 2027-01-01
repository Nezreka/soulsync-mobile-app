package net.ssync.app.player

import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** a handheld held sideways showed two of 689 channels, and only that strip could be moved (app #68) */
class GuideLookTest {
    private fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun aTouchScreenScrollsThePagesTopAway() {
        assertTrue(guideLook(isTv = false, screenHeightDp = 890).topScrolls)
        assertTrue(guideLook(isTv = false, screenHeightDp = 411).topScrolls)
        // a remote walks up there: a tv keeps it, and its rows
        assertFalse(guideLook(isTv = true, screenHeightDp = 540).topScrolls)
    }

    @Test
    fun onlyALowTouchScreenIsSqueezed() {
        assertEquals(56.dp, guideLook(isTv = false, screenHeightDp = 411).rowHeight)
        assertFalse(guideLook(isTv = false, screenHeightDp = 890).low)
        assertEquals(68.dp, guideLook(isTv = false, screenHeightDp = 890).rowHeight)
        assertFalse(guideLook(isTv = true, screenHeightDp = 400).low)
    }

    @Test
    fun thePagesTopIsNeverTakenForAChannel() {
        val guide = src("GuideScreen.kt")
        assertTrue(guide.contains("item(key = \"hdr-page\") { head(16.dp) }"))
        assertTrue(guide.contains("stickyHeader(key = \"hdr-hours\") { ruler() }"))
        assertNull(GuideGridEntry.pick(listOf("hdr-page" to 0, "hdr-hours" to 90, "hdr-none" to 130)))
    }

    @Test
    fun aPageEndsAboveTheSmallVideo() {
        assertTrue(src("PlayerShell.kt").contains("Spacer(Modifier.height(PhoneMiniRoom.of(lowScreen).tall))"))
        assertEquals(100.5.dp, PhoneMiniRoom.of(false).tall)
        assertEquals(66.5.dp, PhoneMiniRoom.of(true).tall)
    }

    @Test
    fun theBigPictureEndsWithItsButtonsOnTheScreen() {
        // a handheld held sideways: Play and Details were under the edge
        assertEquals(320.dp, heroHeight(isTv = false, screenHeightDp = 432))
        // its words and buttons under the top bar need this much
        assertEquals(296.dp, heroHeight(isTv = false, screenHeightDp = 360))
        // a phone held upright and a tv: as before
        assertEquals(430.dp, heroHeight(isTv = false, screenHeightDp = 800))
        assertEquals(272.dp, heroHeight(isTv = true, screenHeightDp = 540))
    }
}
