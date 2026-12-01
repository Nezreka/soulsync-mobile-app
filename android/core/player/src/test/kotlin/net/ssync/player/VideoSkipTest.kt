package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoSkipTest {
    private val markers = listOf(
        VideoMarker("recap", 0.0, 45.0, "detected"),
        VideoMarker("intro", 60.0, 120.0, "plex"),
        VideoMarker("commercial", 900.0, 960.0, "edl"),
        VideoMarker("credits", 2500.0, 2640.0, "detected", postCredits = MarkerSpan(2610.0, 2640.0)),
    )

    @Test
    fun theSpanPlayingNowAndWhereItLands() {
        assertEquals(VideoSkip("intro", "Skip intro", 120.0, 60.0), VideoSkips.at(markers, 61.0, 2640.0))
        // half a second early counts
        assertEquals("intro", VideoSkips.at(markers, 59.6, 2640.0)?.kind)
        assertNull(VideoSkips.at(markers, 50.0, 2640.0))
    }

    @Test
    fun nothingInTheLastTwoSecondsAndNoCommercials() {
        assertNull(VideoSkips.at(markers, 118.5, 2640.0))
        assertNull(VideoSkips.at(markers, 910.0, 2640.0))
    }

    @Test
    fun creditsGoToTheSceneAfterThem() {
        val s = VideoSkips.at(markers, 2501.0, 2640.0)!!
        assertEquals(2610.0, s.toSeconds, 0.0)
        assertEquals(true, s.postCredits)
        // without one: the end, never past the file
        val plain = listOf(VideoMarker("credits", 2500.0, 2700.0, "detected"))
        assertEquals(2640.0, VideoSkips.at(plain, 2501.0, 2640.0)!!.toSeconds, 0.0)
    }

    @Test
    fun theProfilesChoiceAndAnythingElseAsks() {
        assertEquals("auto", VideoSkips.mode(PlayerSettings(skipIntro = "auto"), "intro"))
        assertEquals("ask", VideoSkips.mode(PlayerSettings(skipCredits = "sometimes"), "credits"))
    }
}
