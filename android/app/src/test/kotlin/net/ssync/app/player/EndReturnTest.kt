package net.ssync.app.player

import java.io.File
import net.ssync.player.VideoEndReturn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * an ended video with nothing next lands on its page: pushed over the page it
 * was played from (Back goes there, the player is closed), or swapped for
 * that page when it was played from it, so Back never shows it twice.
 */
class EndReturnTest {
    private fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun eachPageMapsToItsDestination() {
        assertEquals(PlayerDestination.MovieDetail(7), VideoEndReturn.Page.Movie(7).destination(""))
        assertEquals(
            PlayerDestination.ShowDetail(3, initialSeason = 2, highlightEpisode = 5),
            VideoEndReturn.Page.Show(3, 2, 5).destination(""),
        )
        assertEquals(
            PlayerDestination.YouTubeChannel("UC1", "Chan", focusVideoId = "abc"),
            VideoEndReturn.Page.Channel("UC1", "abc").destination("Chan"),
        )
        assertEquals("Channel", (VideoEndReturn.Page.Channel("UC1", "abc").destination("") as PlayerDestination.YouTubeChannel).title)
    }

    @Test
    fun playedFromSomewhereElseThePageGoesOnTop() {
        val home = listOf(PlayerDestination.Home)
        val show = PlayerDestination.ShowDetail(3, initialSeason = 2, highlightEpisode = 5)
        assertEquals(home + show, endReturnStack(home, show))
        val other = home + PlayerDestination.ShowDetail(4)
        assertEquals(other + show, endReturnStack(other, show))
        assertEquals(listOf<PlayerDestination>(show), endReturnStack(emptyList(), show))
    }

    @Test
    fun playedFromThatSamePageItIsSwapped() {
        val show = PlayerDestination.ShowDetail(3, initialSeason = 2, highlightEpisode = 5)
        assertEquals(
            listOf(PlayerDestination.Home, show),
            endReturnStack(listOf(PlayerDestination.Home, PlayerDestination.ShowDetail(3)), show),
        )
        assertEquals(
            listOf(PlayerDestination.Home, show),
            endReturnStack(listOf(PlayerDestination.Home, PlayerDestination.EpisodeDetail(3, 41)), show),
        )
        val movie = PlayerDestination.MovieDetail(7)
        assertEquals(listOf(PlayerDestination.Home, movie), endReturnStack(listOf(PlayerDestination.Home, movie), movie))
        val chan = PlayerDestination.YouTubeChannel("UC1", "Chan", "abc")
        assertEquals(
            listOf(PlayerDestination.YouTube, chan),
            endReturnStack(listOf(PlayerDestination.YouTube, PlayerDestination.YouTubeChannel("UC1", "Chan")), chan),
        )
    }

    @Test
    fun anEpisodeTitleLinkIsAnEpisodeNotANumber() {
        val ep = ActivePlayable(itemType = "episode", itemId = "41", title = "Pilot", subtitle = "", streamUrl = "", isVideo = true, parentId = "3")
        assertEquals(PlayerDestination.EpisodeDetail(3, 41), ep.parentPage())
    }

    @Test
    fun theOverlaySaysWhenItEndedAndTheShellWaits() {
        val overlay = src("VideoPlayerOverlay.kt")
        assertTrue(overlay.contains("if (!endedHere || !net.ssync.player.VideoEndReturn.returns(latestHasNext, latestItem.isLiveGuide, latestItem.itemType, minimized)) {\n            latestOnEndWait?.invoke(0L)"))
        assertTrue(overlay.contains("latestOnEndWait?.invoke(android.os.SystemClock.elapsedRealtime())"))
        val shell = src("PlayerShell.kt")
        assertTrue(shell.contains("onEndWait = { at -> coordinator.noteEndWait(videoItem, at) },"))
        assertTrue(shell.contains("delay(net.ssync.player.VideoEndReturn.AFTER_MS)"))
        assertTrue(shell.contains("if (coordinator.endWaitKey(item) != wait.itemKey) return@LaunchedEffect"))
        assertTrue(shell.contains("if (!net.ssync.player.VideoEndReturn.due(endedAtMs, coordinator.lastActivityMs, android.os.SystemClock.elapsedRealtime())) return"))
        assertTrue(shell.contains("if (dest != null && (serverOnline || isTv)) backStack = endReturnStack(backStack, dest)"))
        // the countdown over the player, only while a wait is on
        assertTrue(shell.contains("EndReturnCountdown(coordinator, isTv)"))
        val coord = src("PlaybackCoordinator.kt")
        assertTrue(Regex("""\n\s+fun noteActivity\(\) \{\n\s+autoRun = 0\n\s+lastActivityMs = android\.os\.SystemClock\.elapsedRealtime\(\)\n""").containsMatchIn(coord))
        assertTrue(coord.contains("fun closeVideo(closed: ActivePlayable, lastPositionMs: Long, totalDurationMs: Long) {\n        stillWatching = false\n        endWait = null"))
    }

    @Test
    fun theCountdownSaysHowToStayAndTakesNoFocus() {
        val c = src("EndReturnCountdown.kt")
        assertTrue(c.contains("if (isTv) \"Press any button to stay\" else \"Tap to stay\""))
        assertTrue(c.contains("if (!coordinator.showVideoOverlay || coordinator.endWaitKey(item) != wait.itemKey) return"))
        assertTrue(c.contains("now, wait.atMs, coordinator.lastActivityMs,"))
        // nothing on it can take the remote's focus or a touch from the player
        assertFalse(c.contains("focusable"))
        assertFalse(c.contains("clickable"))
        assertFalse(c.contains("pointerInput"))
    }

    @Test
    fun aChromecastEndWithNothingNextGoesBackToo() {
        val shell = src("PlayerShell.kt")
        assertTrue(shell.contains("castController.onMediaFinished = { if (!coordinator.playNextVideo()) coordinator.castEnded() }"))
        val castEnded = src("PlaybackCoordinator.kt").substringAfter("fun castEnded() {").substringBefore("\n    }\n")
        assertTrue(castEnded.contains("VideoEndReturn.returns(hasNext = false, live = cur.isLiveGuide, itemType = cur.itemType, minimized = !showVideoOverlay)"))
    }
}
