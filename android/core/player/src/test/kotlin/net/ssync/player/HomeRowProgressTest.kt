package net.ssync.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** the home rows' bars and checks come from the catalog: the decoder used to
 *  skip the recent episodes' place, the watched lists and the movies' places,
 *  so only Continue Watching ever showed a bar (Dec 4) */
class HomeRowProgressTest {
    private fun decode(body: String) = VideoCatalogDecoder.decode(Json.parseToJsonElement(body).jsonObject)

    private val body = """
        {"fields": {"movie": ["id", "title"]},
         "movies": [[7, "Dune"], [8, "Heat"]],
         "recent_episodes": [
            {"id": 221041, "show_id": 3, "show_title": "MasterChef", "season_number": 16, "episode_number": 12,
             "position_seconds": 725.3, "duration_seconds": 2517.0, "watched": false},
            {"id": 221042, "show_id": 3, "show_title": "MasterChef", "season_number": 16, "episode_number": 13,
             "position_seconds": 0, "duration_seconds": 2517, "watched": true}],
         "watched": {"movie": ["8"], "episode": ["221042"], "youtube": ["abc"]},
         "progress": {"movie": {"7": {"position_seconds": 3600.0, "duration_seconds": 9300.0, "watched": false}}}}
    """.trimIndent()

    @Test fun anEpisodePartWatchedHasItsBar() {
        val ep = decode(body).recentEpisodes.first { it.id == 221041 }
        assertEquals(725.3, ep.positionSeconds, 0.01)
        assertEquals(2517, ep.durationSeconds)
        val bar = ep.progress
        assertNotNull(bar)
        assertTrue(bar!! in 0.28f..0.30f)
    }

    @Test fun aWatchedEpisodeHasItsCheckNotABar() {
        val cat = decode(body)
        val ep = cat.recentEpisodes.first { it.id == 221042 }
        assertNull(ep.progress)
        assertTrue("221042" in cat.watched.episodes)
    }

    @Test fun aMoviePartWatchedHasItsBarFromThePlacesMap() {
        val cat = decode(body)
        assertNotNull(cat.movies.first { it.id == 7 }.progress)
        assertNull(cat.movies.first { it.id == 8 }.progress)
        assertTrue("8" in cat.watched.movies)
    }

    @Test fun aShowPageEpisodeDrawsItsBarFromItsPlace() {
        val j = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }
        val part = j.decodeFromString(DetailEpisode.serializer(),
            """{"id": 1, "episode_number": 1, "watched": false, "position_seconds": 600.0, "duration_seconds": 2520.0}""")
        assertNotNull(part.bar)
        val done = j.decodeFromString(DetailEpisode.serializer(),
            """{"id": 2, "episode_number": 2, "watched": true, "position_seconds": 0, "duration_seconds": 2520}""")
        assertNull(done.bar)
        val old = j.decodeFromString(DetailEpisode.serializer(), """{"id": 3, "episode_number": 3}""")
        assertNull(old.bar)                       // an older server: no bar, no crash
    }
}
