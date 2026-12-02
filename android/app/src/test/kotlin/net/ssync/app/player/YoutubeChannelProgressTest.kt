package net.ssync.app.player

import net.ssync.player.YtVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** a channel's videos become episode cards: the bar rides on the episode, like a movie card's */
class YoutubeChannelProgressTest {

    private fun v(id: String, pos: Double, watched: Boolean = false) = YtVideo(
        id = id, title = id, publishedAt = "2026-11-0${id.length}", durationSeconds = 400,
        downloaded = true, positionSeconds = pos, watched = watched,
    )

    @Test fun `a part watched video's episode card has its bar`() {
        val videos = listOf(v("a", 100.0), v("bb", 0.0), v("ccc", 0.0, watched = true))
        val ids = videos.mapIndexed { i, x -> x.id to i + 1 }.toMap()
        val eps = ytChannelSeasons(videos, ids, { it.watched }, { null })
            .single().episodes.associateBy { it.title }
        assertEquals(0.25f, eps.getValue("a").progress!!, 0.001f)
        assertNull(eps.getValue("bb").progress)
        assertNull(eps.getValue("ccc").progress)
        assertEquals(true, eps.getValue("ccc").watched)
    }

    @Test fun `marked watched on the page drops the bar`() {
        val videos = listOf(v("a", 100.0))
        val eps = ytChannelSeasons(videos, mapOf("a" to 1), { true }, { null }).single().episodes
        assertNull(eps.single().progress)
    }
}
