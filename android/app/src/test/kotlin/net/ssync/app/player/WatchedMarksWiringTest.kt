package net.ssync.app.player

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * mark watched / unwatched starts the item over everywhere the app keeps a
 * place: these fail when a call site loses the wiring (WatchedMarksTest has
 * the rules, OfflineTextTest which downloads a mark reaches)
 */
class WatchedMarksWiringTest {
    private fun src(name: String): String =
        File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun `the shell listens and the listener forgets every copy`() {
        assertTrue(src("PlayerShell.kt").contains("WatchedMarksWiring.attach()"))
        val w = src("WatchedMarksWiring.kt")
        assertTrue(w.contains("OfflineDownloads.forgetPlace(m)"))
        assertTrue(w.contains("HomeWarmCache.continueItems = HomeWarmCache.continueItems.filterNot"))
        assertTrue(w.contains("ProgressTicks.tick++"))
    }

    @Test
    fun `a download's own place goes on a mark`() {
        val d = src("OfflineDownloads.kt")
        val at = d.indexOf("fun forgetPlace(")
        assertTrue(at > 0)
        val body = d.substring(at, d.indexOf("fun pruneExpiredWatchedVideos(", at))
        assertTrue(body.contains("positionS = 0.0"))
        assertTrue(body.contains("watched = m.watched"))
    }

    @Test
    fun `a title page's old offset doesn't come back after a mark`() {
        val r = src("ResumeControls.kt")
        assertTrue(r.contains("val fallback = if (net.ssync.player.WatchedMarks.startsOver(itemType, itemId, groups)) 0L else fallbackMs"))
        assertTrue(r.contains("?: ResumeRules.resumePointMs(fallback)"))
        // next up's plex offset: the show (and season) marks reach it
        assertTrue(src("MoviesAndTvScreens.kt").contains("groups = listOfNotNull(\"show\" to show.id.toString()"))
        assertTrue(src("TvCinemaDetailScreens.kt").contains("groups = listOf(\"show\" to show.id.toString())"))
        assertTrue(src("TvShowSeasonView.kt").contains("groups = listOf(\"show\" to show.id.toString(), \"season\" to season.id.toString())"))
    }

    @Test
    fun `a new save ends the mark, a home clip marked starts at 0`() {
        val c = src("PlaybackCoordinator.kt")
        assertTrue(c.contains("if (!finished && !markWatched) net.ssync.player.WatchedMarks.played(item.itemType, item.itemId)"))
        assertTrue(src("HomeVideosScreens.kt").contains("WatchedMarks.startsOver(\"home\", v.id)) 0L else HomeVideoText.resumeMs(v)"))
    }

    @Test
    fun `a season mark starts its episodes over too`() {
        for (f in listOf("MoviesAndTvScreens.kt", "TvCinemaDetailScreens.kt")) {
            assertTrue(f, src(f).contains("net.ssync.player.WatchedMarks.note(\"episode\", \"\""))
        }
    }

    @Test
    fun `cards and home clips offer the flip`() {
        val home = src("HomeScreen.kt")
        assertTrue(home.contains("fun withWatched(ctx: MediaContextItem): MediaContextItem"))
        assertTrue(home.contains("FollowWatchedMarks { m ->"))
        assertTrue(src("VideoBrowseScreens.kt").contains("contextItem = cardWatched.menu("))
        val sheet = src("HomeVideoSheet.kt")
        assertTrue(sheet.contains("api.markWatched(\"home\", v.id, watched = next)"))
        assertTrue(src("TvHomeVideos.kt").contains("onWatchedChanged = { next -> state.replace(v.copy(watched = next, positionS = 0.0)) }"))
        assertTrue(src("ItemInfoSheet.kt").contains("\"audiobook\", \"home\")"))
    }
}
