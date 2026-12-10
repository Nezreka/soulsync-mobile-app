package net.ssync.player

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentEpisodeGroupsTest {
    private fun ep(id: Int, show: Int, s: Int, e: Int, newIn: Int? = null) =
        CatalogRecentEpisode(id = id, showId = show, seasonNumber = s, episodeNumber = e, newInShow = newIn)

    @Test
    fun oneCardAShowWithTheServersCount() {
        val eps = listOf(ep(9, 1, 2, 3, newIn = 15), ep(8, 1, 2, 2), ep(7, 1, 1, 9), ep(5, 2, 1, 1, newIn = 1))
        val g = RecentEpisodeGroups.of(eps)
        assertEquals(listOf(1, 2), g.map { it.newest.showId })
        // the server counted past the ten rows it sent
        assertEquals(15, g[0].count)
        // opens on the earliest, to watch in order
        assertEquals(7, g[0].earliest.id)
        assertEquals(1, g[1].count)
    }

    @Test
    fun anOlderServerWithoutTheCountCountsTheRows() {
        val g = RecentEpisodeGroups.of(listOf(ep(3, 1, 1, 3), ep(2, 1, 1, 2)))
        assertEquals(2, g[0].count)
    }

    @Test
    fun fiftyCardsAtMost() {
        val eps = (1..80).map { ep(it, it, 1, 1) }
        assertEquals(50, RecentEpisodeGroups.of(eps).size)
    }

    @Test
    fun theFieldParses() {
        val json = Json { ignoreUnknownKeys = true }
        val e = json.decodeFromString(CatalogRecentEpisode.serializer(), """{"id":1,"show_id":2,"new_in_show":12}""")
        assertEquals(12, e.newInShow)
        val older = json.decodeFromString(CatalogRecentEpisode.serializer(), """{"id":1,"show_id":2,"new_in_show":null}""")
        assertEquals(null, older.newInShow)
    }
}
