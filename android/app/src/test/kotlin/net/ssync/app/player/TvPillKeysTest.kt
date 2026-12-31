package net.ssync.app.player

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** an empty watchlist left the remote on the closed menu, and only back got it out of there */
class TvPillKeysTest {
    @Test
    fun leftOpensAsItGoesDown() {
        val pill = TvPillKeys()
        assertTrue(pill.opens(Key.DirectionLeft, down = true))
        assertFalse(pill.opens(Key.DirectionLeft, down = false))
    }

    @Test
    fun okOpensAsItsLetGo() {
        for (ok in listOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)) {
            val pill = TvPillKeys()
            assertFalse(pill.opens(ok, down = true))
            assertFalse("held", pill.opens(ok, down = true))
            assertTrue(pill.opens(ok, down = false))
            assertFalse("once", pill.opens(ok, down = false))
        }
    }

    @Test
    fun anOkFromThePageBeforeOnlyEndsHere() {
        assertFalse(TvPillKeys().opens(Key.DirectionCenter, down = false))
    }

    @Test
    fun theOtherKeysAreNotItsOwn() {
        assertTrue(TvPillKeys.has(Key.DirectionLeft))
        for (key in listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionRight, Key.Back)) assertFalse(TvPillKeys.has(key))
    }
}
