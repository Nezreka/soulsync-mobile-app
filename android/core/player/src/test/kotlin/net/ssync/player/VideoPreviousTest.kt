package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPreviousTest {
    private fun ep(id: Int, s: Int, e: Int) = VideoPrevious.EpisodeRef(id, s, e)

    @Test
    fun aFewSecondsInRestartsAtTheStartGoesBack() {
        assertFalse(VideoPrevious.restartsInstead(0L))
        assertFalse(VideoPrevious.restartsInstead(5_000L))
        assertTrue(VideoPrevious.restartsInstead(5_001L))
    }

    @Test
    fun historyKeepsTheNewestUpToTheCap() {
        var h = emptyList<Int>()
        repeat(40) { h = VideoPrevious.pushed(h, it, max = 30) }
        assertEquals(30, h.size)
        assertEquals(10, h.first())
        assertEquals(39, h.last())
    }

    @Test
    fun theEpisodeBeforeCrossesSeasonsAndSkipsGaps() {
        val owned = listOf(ep(1, 1, 1), ep(2, 1, 2), ep(4, 1, 5), ep(5, 2, 1), ep(9, 0, 1))
        assertEquals(4, VideoPrevious.episodeBefore(owned, 2, 1)?.id)
        // a missing episode between is skipped
        assertEquals(2, VideoPrevious.episodeBefore(owned, 1, 5)?.id)
        // the first one has nothing before it, and specials don't count
        assertNull(VideoPrevious.episodeBefore(owned, 1, 1))
    }

    @Test
    fun specialsOnlyWhenOneIsPlaying() {
        val owned = listOf(ep(8, 0, 1), ep(9, 0, 2), ep(1, 1, 1))
        assertEquals(8, VideoPrevious.episodeBefore(owned, 0, 2)?.id)
        assertNull(VideoPrevious.episodeBefore(owned, 0, 1))
    }

    @Test
    fun missingEpisodesOnAShowPageAreLeftOut() {
        val detail = ShowDetail(
            id = 3,
            title = "Show",
            seasons = listOf(
                DetailSeason(
                    seasonNumber = 1,
                    episodes = listOf(
                        DetailEpisode(id = 11, episodeNumber = 1),
                        DetailEpisode(id = 12, episodeNumber = 2, owned = false),
                        DetailEpisode(id = 13, episodeNumber = 3),
                    ),
                ),
            ),
        )
        val owned = VideoPrevious.ownedEpisodes(detail)
        assertEquals(listOf(11, 13), owned.map { it.id })
        assertEquals(11, VideoPrevious.episodeBefore(owned, 1, 3)?.id)
    }
}
