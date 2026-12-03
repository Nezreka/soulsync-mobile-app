package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * the up next card and the "how was it?" strip (RateAtEnd.kt) share the
 * bottom of the picture at the end of a movie or an episode: the card sits
 * above the strip's lane and never takes the focus off the stars.
 */
class UpNextPlacementTest {

    private val modes = listOf(false to false, false to true, true to false, true to true)

    @Test
    fun aRatedTitlesCardSitsAboveTheStrip() {
        for (kind in listOf("movie", "episode")) {
            for ((tv, hud) in modes) {
                val card = UpNextPlacement.bottomDp(tv, hud, kind)
                val stripTop = UpNextPlacement.ratingStripBottomDp(tv, hud) + UpNextPlacement.ratingStripRoomDp(tv)
                assertTrue("$kind tv=$tv hud=$hud", card >= stripTop)
            }
        }
    }

    @Test
    fun youtubeKeepsTheLowCorner() {
        // no strip ever comes for youtube: the card stays where the skip button sits
        assertEquals(40, UpNextPlacement.bottomDp(isTv = false, hudVisible = false, itemType = "youtube"))
        assertEquals(72, UpNextPlacement.bottomDp(isTv = true, hudVisible = false, itemType = "youtube"))
        assertEquals(190, UpNextPlacement.bottomDp(isTv = false, hudVisible = true, itemType = "youtube"))
        assertEquals(230, UpNextPlacement.bottomDp(isTv = true, hudVisible = true, itemType = "youtube"))
    }

    @Test
    fun theCardOnlyTakesTheFocusOffThePicture() {
        assertTrue(UpNextPlacement.takesFocus(isTv = true, shown = true, hudVisible = false, pictureFocused = true))
        // the stars (or anything else) hold it: leave it there
        assertFalse(UpNextPlacement.takesFocus(isTv = true, shown = true, hudVisible = false, pictureFocused = false))
        assertFalse(UpNextPlacement.takesFocus(isTv = true, shown = true, hudVisible = true, pictureFocused = true))
        assertFalse(UpNextPlacement.takesFocus(isTv = false, shown = true, hudVisible = false, pictureFocused = true))
    }

    @Test
    fun theStripsNumbersAreTheOnesTheCardKnows() {
        // once the strip is in the app, its padding must match what the card steps over
        val file = File("src/main/kotlin/net/ssync/app/player/RateAtEnd.kt")
        if (!file.exists()) return
        val src = file.readText().replace("\r\n", "\n")
        val layer = src.substringAfter("internal fun RateAtEndLayer(").substringBefore("\n}\n")
        val m = Regex("""padding\(bottom = if \(hudVisible\) \(if \(isTv\) (\d+)\.dp else (\d+)\.dp\) else \(if \(isTv\) (\d+)\.dp else (\d+)\.dp\)\)""")
            .find(layer)
        assertTrue("RateAtEndLayer's bottom padding moved: update UpNextPlacement", m != null)
        val (tvHud, phoneHud, tvLow, phoneLow) = m!!.destructured
        assertEquals(tvHud.toInt(), UpNextPlacement.ratingStripBottomDp(isTv = true, hudVisible = true))
        assertEquals(phoneHud.toInt(), UpNextPlacement.ratingStripBottomDp(isTv = false, hudVisible = true))
        assertEquals(tvLow.toInt(), UpNextPlacement.ratingStripBottomDp(isTv = true, hudVisible = false))
        assertEquals(phoneLow.toInt(), UpNextPlacement.ratingStripBottomDp(isTv = false, hudVisible = false))
        // the strip asks about the same kinds the card steps over for
        val kinds = File("../core/player/src/main/kotlin/net/ssync/player/EndRating.kt").readText()
        assertTrue(kinds.contains("""val KINDS: Set<String> = setOf("movie", "episode")"""))
        assertEquals(setOf("movie", "episode"), UpNextPlacement.RATED)
    }
}
