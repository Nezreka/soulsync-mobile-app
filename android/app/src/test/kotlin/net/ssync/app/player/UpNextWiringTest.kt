package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** youtube plays on like episodes, the card shows, and autoplay off is respected: wired where it has to be */
class UpNextWiringTest {

    private fun src(name: String): String =
        File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun aVideoStartedOnItsOwnAsksWhatFollows() {
        val coord = src("PlaybackCoordinator.kt")
        val start = coord.substringAfter("private fun startVideo(").substringBefore("\n    }\n")
        assertTrue(Regex("""\n\s+if \(VideoUpNext\.follows\(videoItem\.itemType, videoItem\.isLiveGuide, resolvedUpcoming\.size\)\) \{\n\s+followWithUpNext\(videoItem\.itemType, videoItem\.itemId\)\n""").containsMatchIn(start))
        // the old episode-and-movie-only test is gone
        assertFalse(start.contains("""videoItem.itemType == "episode" || videoItem.itemType == "movie""""))
    }

    @Test
    fun theEndRespectsAutoplayAndTheCardIsDrawn() {
        val overlay = src("VideoPlayerOverlay.kt")
        val ended = overlay.substringAfter("override fun onPlaybackStateChanged(").substringBefore("override fun onPlayerError(")
        assertTrue(Regex("""\n\s+\} else if \(net\.ssync\.player\.VideoUpNext\.playsOn\(latestAutoplay, latestItem\.isLiveGuide, latestHasNext\)\) \{\n\s+\(latestOnPlayedToEnd \?: latestOnVideoEnded\)\?\.invoke\(\)\n""").containsMatchIn(ended))
        assertTrue(Regex("""\n\s+UpNextLayer\(\n\s+next = nextVideo,\n""").containsMatchIn(overlay))
        assertTrue(Regex("""\n\s+autoplay = playerSettings\.autoplayNext,\n""").containsMatchIn(overlay))
    }

    @Test
    fun theShellHandsTheOverlayTheNextOne() {
        val shell = src("PlayerShell.kt")
        assertTrue(Regex("""\n\s+nextVideo = coordinator\.videoQueue\.getOrNull\(1\),\n""").containsMatchIn(shell))
        // played to the end counts toward "still watching?" with the profile's number
        assertTrue(Regex("""\n\s+onPlayedToEnd = \{ coordinator\.playedToEnd\(playerSettings\.stillWatchingAfter\) \},\n""").containsMatchIn(shell))
        assertTrue(Regex("""\n\s+stillWatching = coordinator\.stillWatching,\n""").containsMatchIn(shell))
        assertTrue(Regex("""\n\s+onActivity = \{ coordinator\.noteActivity\(\) \},\n""").containsMatchIn(shell))
    }

    @Test
    fun aRunNobodyTouchedAsksBeforeTheNextOne() {
        val coord = src("PlaybackCoordinator.kt")
        val ended = coord.substringAfter("fun playedToEnd(").substringBefore("\n    }\n")
        assertTrue(Regex("""\n\s+if \(VideoUpNext\.asksStillWatching\(autoRun, stillWatchingAfter\)\) \{\n\s+stillWatching = true\n\s+return\n""").containsMatchIn(ended))
        assertTrue(Regex("""\n\s+autoRun\+\+\n\s+playNextVideo\(auto = true\)$""").containsMatchIn(ended))
        // a person's pick starts the count over
        val next = coord.substringAfter("fun playNextVideo(auto: Boolean = false, autoplay: Boolean = true): Boolean {").substringBefore("\n    }\n")
        assertTrue(Regex("""\n\s+if \(!auto\) autoRun = 0\n""").containsMatchIn(next))
        assertTrue(Regex("""\n\s+fun noteActivity\(\) \{\n\s+autoRun = 0\n""").containsMatchIn(coord))
    }

    @Test
    fun thePromptGetsTheKeysAndEveryTouchCounts() {
        val overlay = src("VideoPlayerOverlay.kt")
        assertTrue(Regex("""\n\s+\.onFocusChanged \{ rootFocused = it\.isFocused \}\n\s+\.playerActivity\(onActivity\)\n""").containsMatchIn(overlay))
        assertTrue(Regex("""\n\s+onActivity\?\.invoke\(\)\n\s+// "still watching\?" is up[^\n]*\n\s+if \(stillWatching\) return@onPreviewKeyEvent false\n""").containsMatchIn(overlay))
        assertTrue(Regex("""\n\s+StillWatchingPrompt\(\n\s+visible = stillWatching && !minimized,\n""").containsMatchIn(overlay))
        assertTrue(Regex("""\n\s+rootFocused = rootFocused,\n""").containsMatchIn(overlay))
    }

    @Test
    fun aChannelCardPlaysOneAndTheChannelDecides() {
        val phone = src("PhoneYoutubeChannel.kt")
        assertTrue(Regex("""\n\s+val play: \(\) -> Unit = \{ onPlay\(video, emptyList\(\)\) \}\n""").containsMatchIn(phone))
        // the channel's next one plays alone too (resume-start-over resumes it first)
        assertTrue(Regex("""\n\s+coordinator\.playVideo\(first, emptyList\(\)\)\n""").containsMatchIn(phone))
    }
}
