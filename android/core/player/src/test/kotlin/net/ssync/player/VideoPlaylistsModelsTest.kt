package net.ssync.player

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPlaylistsModelsTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
        isLenient = true
    }

    @Test
    fun decodesUpNextResponse() {
        val raw = """
            {
              "success": true,
              "reason": "next_episode",
              "label": "Up Next in Severance",
              "items": [
                {
                  "item_type": "episode",
                  "item_id": "42",
                  "title": "Half Loop",
                  "subtitle": "Severance · S1E2",
                  "artwork": "/api/player/art/episode/42",
                  "duration_s": 3120,
                  "parent_id": "7"
                }
              ]
            }
        """.trimIndent()
        val parsed = json.decodeFromString<UpNextResponse>(raw)
        assertTrue(parsed.success)
        assertEquals("next_episode", parsed.reason)
        assertEquals(1, parsed.items.size)
        assertEquals("episode", parsed.items[0].itemType)
        assertEquals("42", parsed.items[0].itemId)
        assertEquals("7", parsed.items[0].parentId)
    }

    @Test
    fun decodesVideoPlaylistDetail() {
        val raw = """
            {
              "success": true,
              "playlist": {
                "id": 9,
                "name": "Sci-Fi Marathon",
                "description": "Weekend watchlist",
                "item_count": 2,
                "total_duration_s": 14400,
                "cover_artwork": "/api/player/art/movie/10",
                "updated_at": 1700000000.0,
                "items": [
                  {
                    "id": 101,
                    "position": 0,
                    "item_type": "movie",
                    "item_id": "10",
                    "title": "Dune",
                    "subtitle": "2021",
                    "artwork": "/api/player/art/movie/10",
                    "duration_s": 9300
                  }
                ]
              }
            }
        """.trimIndent()
        val parsed = json.decodeFromString<VideoPlaylistEnvelope>(raw)
        assertTrue(parsed.success)
        assertEquals("Sci-Fi Marathon", parsed.playlist?.name)
        assertEquals(1, parsed.playlist?.items?.size)
        assertEquals(101, parsed.playlist?.items?.first()?.id)
    }
}
