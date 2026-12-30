package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * you finish an episode and go back to its show: the page was open under the
 * player the whole time, so it has to ask the server again by itself
 */
class AfterPlaybackTest {
    private fun page(saves: Int = 3) = PlayedSeen(PlayedState(null, saves))

    @Test
    fun `a page that just opened has nothing to ask again`() {
        assertFalse(page().returned(covered = false, now = PlayedState(null, 3)))
    }

    @Test
    fun `closing the player asks, and again when the last place is saved`() {
        val seen = page()
        // while it plays, saves come in every few seconds: none of them count
        assertFalse(seen.returned(covered = true, now = PlayedState("41", 0)))
        assertTrue(seen.returned(covered = false, now = PlayedState(null, 9)))
        assertTrue(seen.returned(covered = false, now = PlayedState(null, 10)))
        assertFalse(seen.returned(covered = false, now = PlayedState(null, 10)))
    }

    @Test
    fun `something closed before anything was saved asks too`() {
        val seen = page()
        seen.returned(covered = true, now = PlayedState("41", 0))
        assertTrue(seen.returned(covered = false, now = PlayedState(null, 3)))
    }

    @Test
    fun `the small player asks once, not at every save`() {
        val seen = page()
        seen.returned(covered = true, now = PlayedState("41", 0))
        assertTrue(seen.returned(covered = false, now = PlayedState("41", 0)))
        assertFalse(seen.returned(covered = false, now = PlayedState("41", 0)))
        // on to the next episode in it
        assertTrue(seen.returned(covered = false, now = PlayedState("42", 0)))
    }

    @Test
    fun `a mark made by hand asks`() {
        assertTrue(page(saves = 3).returned(covered = false, now = PlayedState(null, 4)))
    }

    private fun src(name: String): String =
        File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun `every page with checks and bars asks again`() {
        val titles = src("MoviesAndTvScreens.kt")
        assertEquals("movie, show and episode page", 3, Regex("""\n    AfterPlayback\(coordinator, """).findAll(titles).count())
        for (name in listOf("TvYoutubeChannelDetail.kt", "PhoneYoutubeChannel.kt", "HomeScreen.kt")) {
            assertTrue(name, src(name).contains("\n    AfterPlayback(coordinator, "))
        }
        // the page the player lies on must be there when it closes: nothing before it returns early
        for (part in titles.split("\n    AfterPlayback(coordinator, ").dropLast(1)) {
            assertFalse(part.substringAfterLast("\n@Composable\n").contains("LoadingBox()\n        return"))
        }
    }

    @Test
    fun `a mark made on the page gives way to the server's newer answer`() {
        for (name in listOf("MoviesAndTvScreens.kt", "TvCinemaDetailScreens.kt")) {
            assertTrue(name, src(name).contains("val epWatchedOverrides = remember(show) {"))
        }
        for (name in listOf("TvYoutubeChannelDetail.kt", "PhoneYoutubeChannel.kt")) {
            assertTrue(name, src(name).contains("val watchedOverrides = remember(channelId, videos) {"))
        }
    }
}
