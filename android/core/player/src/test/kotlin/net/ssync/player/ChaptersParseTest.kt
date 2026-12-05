package net.ssync.player

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** a video's chapters as the server sends them (api/player_tracks.py chapters route) */
class ChaptersParseTest {
    private val client = PlayerApiClient("https://box", OkHttpClient())

    @Test
    fun chaptersReadInOrderWithTheirPicturesResolved() {
        val got = client.parseChapters(
            """{"success": true, "chapters": [
                {"start": 600.5, "end": null, "title": "", "thumb": null},
                {"start": 0, "end": 600.5, "title": "Opening", "thumb": "/api/player/chapter-thumb/movie/7/0?v=3"}
            ]}""",
        )
        assertEquals(listOf(0L, 600_500L), got.map { it.startMs })
        assertEquals("Opening", got[0].title)
        assertEquals(600_500L, got[0].endMs)
        assertTrue(got[0].thumbUrl!!.startsWith("https://box/api/player/chapter-thumb/movie/7/0"))
        // a chapter with no name gets its number; no end is open
        assertEquals("Chapter 1", got[1].title)
        assertNull(got[1].endMs)
        assertNull(got[1].thumbUrl)
    }

    @Test
    fun noChaptersIsAnEmptyList() {
        assertEquals(0, client.parseChapters("""{"success": true, "chapters": []}""").size)
        assertEquals(0, client.parseChapters("""{"success": true}""").size)
    }
}
