package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** tv lyrics are one stop until OK; going in and out never leaves the focused node unfocusable */
class LyricsTvFocusTest {

    @Test
    fun closedIsOneStopAndTheLinesAreSkipped() {
        val f = LyricsTvFocus()
        assertTrue(f.boxFocusable)
        assertFalse(f.linesFocusable)
    }

    @Test
    fun goingInPassesThroughAStepWhereBothHoldFocus() {
        val f = LyricsTvFocus()
        f.enter()
        assertEquals(LyricsTvFocus.Mode.ENTERING, f.mode)
        assertTrue(f.boxFocusable)
        assertTrue(f.linesFocusable)
        f.entered()
        assertEquals(LyricsTvFocus.Mode.PICKING, f.mode)
        assertFalse(f.boxFocusable)
        assertTrue(f.linesFocusable)
    }

    @Test
    fun goingOutDoesTheSame() {
        val f = LyricsTvFocus()
        f.enter()
        f.entered()
        f.leave()
        assertEquals(LyricsTvFocus.Mode.LEAVING, f.mode)
        assertTrue(f.boxFocusable)
        assertTrue(f.linesFocusable)
        f.closed()
        assertFalse(f.linesFocusable)
    }

    @Test
    fun stepsOutOfOrderDoNothing() {
        val f = LyricsTvFocus()
        f.entered()
        f.leave()
        assertEquals(LyricsTvFocus.Mode.CLOSED, f.mode)
    }

    @Test
    fun theViewWiresIt() {
        val src = File("src/main/kotlin/net/ssync/app/player/AudioNowPlayingSheet.kt").readText().replace("\r\n", "\n")
        val view = src.substringAfter("internal fun SyncedLyricsView(").substringBefore("internal class LyricsTvFocus")
        assertTrue(view.contains(".focusProperties { canFocus = tvFocus.boxFocusable }"))
        assertTrue(view.contains(".focusProperties { canFocus = tvFocus.linesFocusable }"))
        // a picked line holds the list still
        assertTrue(view.contains("!(isTv && tvFocus.mode == LyricsTvFocus.Mode.PICKING)"))
    }
}
