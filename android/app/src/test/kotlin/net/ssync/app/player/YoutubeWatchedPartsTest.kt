package net.ssync.app.player

import net.ssync.player.YtVideo
import org.junit.Assert.assertEquals
import org.junit.Test

/** the channel page's "Unwatched" filter and the channel card's line */
class YoutubeWatchedPartsTest {

    private fun v(id: String, watched: Boolean = false) = YtVideo(id = id, title = id, downloaded = true, watched = watched)

    @Test fun `the unwatched filter keeps what was left when it was turned on`() {
        val videos = listOf(v("a", watched = true), v("b"), v("c"))
        val marked = mutableSetOf("c")
        // marked on the page wins over what the server sent
        val kept = ytUnwatchedIds(videos) { it.watched || it.id in marked }
        assertEquals(setOf("b"), kept)
    }

    @Test fun `a channel card says how many are left`() {
        assertEquals("12 unwatched · 3 downloaded", ytChannelLine(12, "3 downloaded"))
        assertEquals("3 downloaded", ytChannelLine(0, "3 downloaded"))
        assertEquals("3 downloaded", ytChannelLine(null, "3 downloaded"))
    }

    @Test fun `a continue card can be taken off its row`() {
        var removed = false
        val rows = continueRowActions { removed = true }
        assertEquals(listOf("Remove from Continue Watching"), rows.map { it.label })
        rows.single().onClick()
        assertEquals(true, removed)
    }

    @Test fun `a youtube video is watched mid-play at the movies' mark`() {
        assertEquals(true, marksWatchedMidPlay("youtube", false, 92_000, 100_000))
        assertEquals(false, marksWatchedMidPlay("youtube", false, 91_000, 100_000))
        assertEquals(true, marksWatchedMidPlay("movie", false, 92_000, 100_000))
        assertEquals(false, marksWatchedMidPlay("episode", true, 99_000, 100_000))
        assertEquals(false, marksWatchedMidPlay("track", false, 99_000, 100_000))
        assertEquals(false, marksWatchedMidPlay("youtube", false, 5_000, 0))
    }
}
