package net.ssync.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * youtube cards draw the watched bar like a movie's: the server sends where the
 * profile is in each video (position_seconds, watched) on the youtube home, a
 * channel page and the catalog's youtube row (core/player/youtube.with_progress).
 */
class YoutubeProgressTest {

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }

    @Test fun `a channel page video carries its place`() {
        val body = """{"success":true,"channel":{"id":"UC1","title":"Chan"},"videos":[
            {"id":"half","title":"Half","duration_seconds":600,"downloaded":true,"position_seconds":150.0,"watched":false},
            {"id":"done","title":"Done","duration_seconds":600,"downloaded":true,"position_seconds":0,"watched":true},
            {"id":"old","title":"Older server","duration_seconds":600,"downloaded":true}]}"""
        val videos = json.decodeFromString(YtChannelDetailResponse.serializer(), body).videos.associateBy { it.id }
        assertEquals(0.25f, videos.getValue("half").progress!!, 0.001f)
        // finished: the check, not a full bar
        assertNull(videos.getValue("done").progress)
        assertTrue(videos.getValue("done").watched)
        // an older server sends nothing: no bar
        assertNull(videos.getValue("old").progress)
        assertFalse(videos.getValue("old").watched)
    }

    @Test fun `the catalog youtube row carries it too`() {
        val cat = VideoCatalogDecoder.decode(
            Json.parseToJsonElement(
                """{"youtube":[{"id":"a","title":"A","duration_seconds":1000,"position_seconds":500.0,"watched":false},
                   {"id":"b","title":"B","duration_seconds":1000,"position_seconds":0,"watched":true}]}""",
            ) as JsonObject,
        )
        val yt = cat.youtube.associateBy { it.id }
        assertEquals(0.5f, yt.getValue("a").progress!!, 0.001f)
        assertNull(yt.getValue("b").progress)
        assertTrue(yt.getValue("b").watched)
    }

    @Test fun `no length means no bar`() {
        assertNull(ytProgress(90.0, null, false))
        assertNull(ytProgress(90.0, 0, false))
        assertEquals(1f, ytProgress(900.0, 600, false)!!, 0f)
    }
}
