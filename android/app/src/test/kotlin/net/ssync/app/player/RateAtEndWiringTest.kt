package net.ssync.app.player

import android.view.KeyEvent
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** the player's "how was it?" is wired where it has to be, and the remote's keys go where they should */
class RateAtEndWiringTest {

    private fun src(name: String): String =
        File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun theRateItCardSkipsATitleThePlayerAskedAbout() {
        val prompt = src("RatePrompt.kt")
        val finished = prompt.substringAfter("fun finished(").substringBefore("\n    }\n")
        assertTrue(Regex("""\n\s+if \(net\.ssync\.player\.EndRating\.askedAtEnd\(item\.itemType, item\.itemId\)\) return\n""").containsMatchIn(finished))
    }

    @Test
    fun theOverlayDrawsTheStripAndHandsItTheKeys() {
        val overlay = src("VideoPlayerOverlay.kt")
        assertTrue(Regex("""\n\s+RateAtEndLayer\(\n""").containsMatchIn(overlay))
        // the picture's keys ask the strip first; the timeline's Up reaches it
        assertTrue(Regex("""\n\s+rateFocus\.keys\(code, showHud\)\?\.let \{ return@onPreviewKeyEvent it \}\n""").containsMatchIn(overlay))
        // the timeline (TvWavyTimeline.kt) hands its Up to the stars
        assertTrue(Regex("""\n\s+onUp = rateFocus::up,\n""").containsMatchIn(overlay))
        assertTrue(Regex("""KEYCODE_DPAD_UP -> \{\s+commit\(\)\s+onActivity\(\)\s+onUp\(\)""").containsMatchIn(src("TvWavyTimeline.kt")))
    }

    @Test
    fun bothPromptsLiveThirtySecondsAndHoldWhileUsed() {
        val card = src("RatePrompt.kt")
        assertTrue(Regex("""\n\s+while \(!life\.expired\(\)\) delay\(250L\)\n""").containsMatchIn(card))
        assertTrue(Regex("""\n\s+if \(it\.hasFocus\) life\.hold\("focus"\) else life\.release\("focus"\)\n\s+\}\n\s+\.holdWhileTouched\(life\)\n""").containsMatchIn(card))
        val strip = src("RateAtEnd.kt")
        assertTrue(Regex("""\n\s+val visible = now && show != EndRating\.Show\.Nothing && !expired\n""").containsMatchIn(strip))
        assertTrue(Regex("""\n\s+while \(!life\.expired\(\)\) delay\(250L\)\n\s+EndRating\.timedOut\(item\.itemType, item\.itemId\)\n""").containsMatchIn(strip))
        assertTrue(Regex("""\n\s+if \(it\.hasFocus\) life\.hold\("focus"\) else life\.release\("focus"\)\n""").containsMatchIn(strip))
        assertTrue(Regex("""\n\s+if \(reviewPage != null\) life\.hold\("sheet"\) else life\.release\("sheet"\)\n""").containsMatchIn(strip))
    }

    @Test
    fun theMenuOffersRateOnlyWhereThereIsARating() {
        val menu = src("MediaContextMenu.kt")
        assertTrue(menu.contains("item.itemType in net.ssync.player.MENU_RATE_KINDS) {"))
        assertTrue(!menu.contains("net.ssync.player.RATE_KINDS)"))
    }

    @Test
    fun theStarsKeepTheirArrowsAndUpReachesThemOnlyWhenUp() {
        val f = RateAtEndFocus()
        // nothing up: not the strip's business
        assertNull(f.keys(KeyEvent.KEYCODE_DPAD_UP, hudVisible = false))
        assertNull(f.keys(KeyEvent.KEYCODE_DPAD_LEFT, hudVisible = false))
        // focused on the stars: left and right go to them, not a seek
        f.focused = true
        assertEquals(false, f.keys(KeyEvent.KEYCODE_DPAD_LEFT, hudVisible = false))
        assertEquals(false, f.keys(KeyEvent.KEYCODE_DPAD_RIGHT, hudVisible = false))
        assertEquals(false, f.keys(KeyEvent.KEYCODE_DPAD_CENTER, hudVisible = true))
        // play/pause and the rest aren't the strip's
        assertNull(f.keys(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, hudVisible = false))
    }
}
