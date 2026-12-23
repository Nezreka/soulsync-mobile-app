package net.ssync.app.player

import net.ssync.player.StatsRecentTrack
import org.junit.Assert.assertEquals
import org.junit.Test

/** "recently played" comes from two places, one of them without covers */
class RecentCoversTest {
    private val covered = listOf(StatsRecentTrack(title = "A", imageUrl = "/a.jpg"), StatsRecentTrack(title = "B"))
    private val bare = listOf(StatsRecentTrack(title = "A"), StatsRecentTrack(title = "B", imageUrl = ""))

    @Test
    fun `the covers stay whichever lands last`() {
        assertEquals(covered, recentWithCovers(covered, bare))
        assertEquals(covered, recentWithCovers(bare, covered))
    }

    @Test
    fun `otherwise the newest answer is shown`() {
        val newer = listOf(StatsRecentTrack(title = "C", imageUrl = "/c.jpg"))
        assertEquals(newer, recentWithCovers(covered, newer))
        assertEquals(bare, recentWithCovers(emptyList(), bare))
        assertEquals(covered, recentWithCovers(covered, emptyList()))
    }
}
