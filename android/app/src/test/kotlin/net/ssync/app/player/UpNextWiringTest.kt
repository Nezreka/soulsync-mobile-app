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
        assertTrue(Regex("""\n\s+\} else if \(net\.ssync\.player\.VideoUpNext\.playsOn\(latestAutoplay, latestItem\.isLiveGuide, latestHasNext\)\) \{\n\s+latestOnVideoEnded\?\.invoke\(\)\n""").containsMatchIn(ended))
        assertTrue(Regex("""\n\s+UpNextLayer\(\n\s+next = nextVideo,\n""").containsMatchIn(overlay))
        assertTrue(Regex("""\n\s+autoplay = playerSettings\.autoplayNext,\n""").containsMatchIn(overlay))
    }

    @Test
    fun theShellHandsTheOverlayTheNextOne() {
        val shell = src("PlayerShell.kt")
        assertTrue(Regex("""\n\s+nextVideo = coordinator\.videoQueue\.getOrNull\(1\),\n""").containsMatchIn(shell))
    }

    @Test
    fun aChannelCardPlaysOneAndTheChannelDecides() {
        val phone = src("PhoneYoutubeChannel.kt")
        assertTrue(Regex("""\n\s+val play: \(\) -> Unit = \{ onPlay\(video, emptyList\(\)\) \}\n""").containsMatchIn(phone))
        assertTrue(Regex("""\n\s+next\?\.let \{ v -> play\(v, emptyList\(\)\) \}\n""").containsMatchIn(phone))
    }
}
