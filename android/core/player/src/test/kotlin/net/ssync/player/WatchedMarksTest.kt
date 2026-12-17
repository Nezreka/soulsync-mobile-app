package net.ssync.player

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchedMarksTest {
    @After
    fun reset() = WatchedMarks.clear()

    @Test
    fun aMarkEitherWayStartsItOver() {
        assertFalse(WatchedMarks.startsOver("movie", "7"))
        WatchedMarks.note("movie", "7", null, watched = false)
        assertTrue(WatchedMarks.startsOver("movie", "7"))
        assertEquals(false, WatchedMarks.watched("movie", "7"))
        WatchedMarks.note("movie", "7", null, watched = true)
        assertTrue(WatchedMarks.startsOver("movie", "7"))
        assertEquals(true, WatchedMarks.watched("movie", "7"))
        assertNull(WatchedMarks.watched("movie", "8"))
        assertFalse(WatchedMarks.startsOver("movie", null))
    }

    @Test
    fun playingAgainEndsTheMark() {
        WatchedMarks.note("episode", "3", null, watched = true)
        WatchedMarks.played("episode", "3")
        assertFalse(WatchedMarks.startsOver("episode", "3"))
    }

    @Test
    fun aWholeShowOrSeasonStartsItsEpisodesOverUntilOneIsPlayed() {
        WatchedMarks.note("show", "12", null, watched = false)
        val groups = listOf("show" to "12", "season" to "40")
        assertTrue(WatchedMarks.startsOver("episode", "5", groups))
        assertFalse(WatchedMarks.startsOver("episode", "5", listOf("show" to "13")))
        WatchedMarks.played("episode", "5")
        assertFalse(WatchedMarks.startsOver("episode", "5", groups))
        // marked again after that play: it wipes again
        WatchedMarks.note("season", "40", null, watched = true)
        assertTrue(WatchedMarks.startsOver("episode", "5", groups))
    }

    @Test
    fun manyIdsInOneCallAreEachMarked() {
        WatchedMarks.note("podcast_episode", "9", listOf("a", "b", ""), watched = true)
        assertTrue(WatchedMarks.startsOver("podcast_episode", "a"))
        assertTrue(WatchedMarks.startsOver("podcast_episode", "b"))
        assertFalse(WatchedMarks.startsOver("podcast_episode", "9"))
    }

    @Test
    fun listenersHearEveryMarkAndCoversFindChildren() {
        val heard = mutableListOf<WatchedMarks.Mark>()
        val l: (WatchedMarks.Mark) -> Unit = { heard += it }
        WatchedMarks.addListener(l)
        try {
            WatchedMarks.note("show", "12", null, watched = true)
            WatchedMarks.note("youtube_channel", "UCx", null, watched = false)
        } finally {
            WatchedMarks.removeListener(l)
        }
        assertEquals(2, heard.size)
        val show = heard[0]
        assertTrue(show.covers("show", "12"))
        assertTrue(show.covers("episode", "99", parentId = "12"))
        assertFalse(show.covers("episode", "99", parentId = "13"))
        assertFalse(show.covers("movie", "12"))
        val channel = heard[1]
        assertFalse(channel.watched)
        assertTrue(channel.covers("youtube", "vid", parentId = "UCx"))
        assertFalse(channel.covers("youtube", "vid", parentId = null))
    }
}
