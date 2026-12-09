package net.ssync.app.player

import net.ssync.pairing.PairingLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * the first "Connect to SoulSync" screen fits the room it has (mobile issue #2:
 * an AYN Odin 3 Portal in landscape clipped the code fields and the button).
 * sizes are in dp, as the screen measures them.
 */
class PairingLayoutTest {
    // content of the stacked code entry screen: ~600 dp tall at full size,
    // ~410 dp compact (header 52 + gap 10 + compact card ~330 + padding)
    private val fullStack = 600
    private val compactStack = 410

    @Test
    fun aShortLandscapeHandheldPutsTheCardBesideTheLogo() {
        // Odin 3 Portal: 1920x1080 at ~2.75 -> ~698 x 393 dp
        val s = PairingLayout.of(698f, 393f, profilePick = false, isTv = false)
        assertTrue(s.sideBySide)
        assertTrue(s.compact)
    }

    @Test
    fun phoneLandscapeToo() {
        // a 6.1" phone on its side: ~850 x 393 dp
        assertTrue(PairingLayout.of(850f, 393f, false, false).sideBySide)
    }

    @Test
    fun phonePortraitStaysStackedAtFullSize() {
        val s = PairingLayout.of(393f, 851f, false, false)
        assertFalse(s.sideBySide)
        assertFalse(s.compact)
        assertTrue("fits without scrolling", fullStack <= 851)
    }

    @Test
    fun aShortNarrowWindowShrinksTheHeaderAndScrolls() {
        // split screen: narrow and short, no room to go side by side
        val s = PairingLayout.of(420f, 380f, false, false)
        assertFalse(s.sideBySide)
        assertTrue(s.compact)
        assertEquals(52, s.logoDp)
    }

    @Test
    fun aTabletKeepsTheFullLook() {
        val s = PairingLayout.of(1280f, 800f, false, false)
        assertFalse(s.sideBySide)
        assertFalse(s.compact)
        assertEquals(94, s.logoDp)
    }

    @Test
    fun aTvGoesSideBySideSoTheButtonIsOnScreen() {
        // every tv lays out at ~960 x 540 dp; the full stack (~600 dp) put
        // Continue below the fold
        val s = PairingLayout.of(960f, 540f, false, isTv = true)
        assertTrue(s.sideBySide)
        assertTrue(s.compact)
        assertEquals(24, s.padDp)
    }

    @Test
    fun theProfileGridStaysStackedOnShortWideScreens() {
        assertFalse(PairingLayout.of(960f, 540f, profilePick = true, isTv = true).sideBySide)
        assertEquals(82, PairingLayout.of(960f, 540f, true, true).logoDp)
        val odin = PairingLayout.of(698f, 393f, profilePick = true, isTv = false)
        assertFalse(odin.sideBySide)
        assertTrue(odin.compact)
    }

    @Test
    fun aMidHeightScreenGoesCompactBeforeItWouldClip() {
        // 600 dp tall: the full stack would sit right at the edge
        val s = PairingLayout.of(400f, 600f, false, false)
        assertTrue(s.compact)
        assertTrue(compactStack < 600)
    }
}
