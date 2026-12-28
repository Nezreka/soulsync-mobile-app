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

    /** Back on Music closed the app on a phone. offline there's no Home, so there it still does */
    @Test
    fun aPageFromTheMenuBacksOutToHomeFirst() {
        val back = src("PlayerShell.kt").substringAfter("    BackHandler(\n").substringBefore("lastLeftKeyAt")
        assertTrue(back.contains("(!isTv && serverOnline && current != PlayerDestination.Home),"))
        assertTrue(back.contains("\n            current != PlayerDestination.Home -> navigateTo(PlayerDestination.Home, clearToRoot = true)"))
        assertTrue(back.indexOf("backStack.size > 1 -> popBack()") < back.indexOf("current != PlayerDestination.Home -> navigateTo"))
    }

    @Test
    fun theOverlaySaysWhenItEndedAndTheShellWaits() {
        val overlay = src("VideoPlayerOverlay.kt")
        assertTrue(
            // however deep it's indented
            overlay.replace(Regex("\\s+"), " ").contains(
                "if (!endedHere || !net.ssync.player.VideoEndReturn.returns(latestHasNext, latestItem.isLiveGuide, latestItem.itemType, minimized, PipState.inPip)) { latestOnEndWait?.invoke(0L)",
            ),
        )
        assertTrue(overlay.contains("latestOnEndWait?.invoke(android.os.SystemClock.elapsedRealtime())"))
        val shell = src("PlayerShell.kt")
        assertTrue(shell.contains("onEndWait = { at -> coordinator.noteEndWait(videoItem, at) },"))
        assertTrue(shell.contains("delay(net.ssync.player.VideoEndReturn.AFTER_MS)"))
        assertTrue(shell.contains("if (coordinator.endWaitKey(item) != wait.itemKey) return@LaunchedEffect"))
        val back = shell.substringAfter("if (dest != null && (serverOnline || isTv)) {").substringBefore("\n            }")
        assertTrue(back.contains("backStack = endReturnStack(backStack, dest)"))
        // the countdown over the player, only while a wait is on
        assertTrue(shell.contains("EndReturnCountdown(coordinator, isTv)"))
        val coord = src("PlaybackCoordinator.kt")
        assertTrue(Regex("""\n\s+fun noteActivity\(\) \{\n\s+autoRun = 0\n\s+lastActivityMs = android\.os\.SystemClock\.elapsedRealtime\(\)\n""").containsMatchIn(coord))
    }

    /**
     * one save, with the real end: the way back only ends the session, and
     * the overlay's dispose saves where the video really stopped. the
     * coordinator's positionMs isn't kept up while it plays, so a save from
     * it put a finished episode back in Continue Watching.
     */
    @Test
    fun theWayBackSavesOnceWithTheRealEnd() {
        val back = src("PlayerShell.kt").substringAfter("fun endReturn(item: ActivePlayable, endedAtMs: Long) {").substringBefore("\n    }\n")
        assertTrue(back.contains("coordinator.closeVideo(item, 0L, 0L, save = false)"))
        assertFalse(back.contains("positionMs"))
        assertFalse(back.contains("durationMs"))
        val close = src("PlaybackCoordinator.kt").substringAfter("fun closeVideo(closed: ActivePlayable, lastPositionMs: Long, totalDurationMs: Long, save: Boolean = true) {").substringBefore("\n    }\n")
        assertTrue(close.contains("endWait = null"))
        assertTrue(Regex("""if \(!save\) \{\n[^\n]*\n\s+\} else if \(current\.isLiveGuide\)""").containsMatchIn(close))
        // the dispose's save: the player's own position, handed to closeVideo
        val overlay = src("VideoPlayerOverlay.kt")
        assertTrue(overlay.contains("            val pos = effectivePositionMs()\n            val dur = effectiveDurationMs()\n            runCatching { exoPlayer.stop() }\n            runCatching { exoPlayer.release() }\n            latestOnClose(pos, dur)"))
        assertTrue(src("PlayerShell.kt").contains("onClose = { pos, dur -> coordinator.closeVideo(videoItem, pos, dur) },"))
    }

    /** not in picture in picture, and not once something turned up next */
    @Test
    fun pipAndALateUpNextStayPut() {
        val back = src("PlayerShell.kt").substringAfter("fun endReturn(item: ActivePlayable, endedAtMs: Long) {").substringBefore("\n    }\n")
        assertTrue(back.contains("if (PipState.inPip) return"))
        assertTrue(back.contains("android.os.SystemClock.elapsedRealtime(), coordinator.videoQueue.size > 1)) return"))
        assertTrue(back.contains("PipState.inPip || coordinator.videoQueue.size > 1) return@launch"))
        val c = src("EndReturnCountdown.kt")
        assertTrue(c.contains("if (!coordinator.showVideoOverlay || PipState.inPip || coordinator.endWaitKey(item) != wait.itemKey) return"))
        assertTrue(c.contains("hasNext = coordinator.videoQueue.size > 1,"))
    }

    @Test
    fun theCountdownSaysHowToStayAndTakesNoFocus() {
        val c = src("EndReturnCountdown.kt")
        assertTrue(c.contains("if (isTv) \"Press any button to stay\" else \"Tap to stay\""))
        assertTrue(c.contains("now, wait.atMs, coordinator.lastActivityMs,"))
        // nothing on it can take the remote's focus or a touch from the player
        assertFalse(c.contains("focusable"))
        assertFalse(c.contains("clickable"))
        assertFalse(c.contains("pointerInput"))
    }

    @Test
    fun aChromecastEndKeepsItsOldWay() {
        // casting hides the phone's player (hideLocalVideoForCast): there's no
        // full screen page to come back from, so a cast end stays as it was
        assertTrue(src("PlayerShell.kt").contains("castController.onMediaFinished = { coordinator.playNextVideo() }"))
    }
}
