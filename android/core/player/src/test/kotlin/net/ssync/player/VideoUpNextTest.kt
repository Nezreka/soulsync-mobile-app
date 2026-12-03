package net.ssync.player

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoUpNextTest {
    private val min = 60_000L

    @Test
    fun youtubeFollowsLikeAnEpisode() {
        assertTrue(VideoUpNext.follows("youtube", live = false, upcoming = 0))
        assertTrue(VideoUpNext.follows("episode", live = false, upcoming = 0))
        assertTrue(VideoUpNext.follows("movie", live = false, upcoming = 0))
    }

    @Test
    fun aPickedQueueOrTheGuideWins() {
        assertFalse(VideoUpNext.follows("youtube", live = false, upcoming = 3))
        assertFalse(VideoUpNext.follows("youtube", live = true, upcoming = 0))
        assertFalse(VideoUpNext.follows("home", live = false, upcoming = 0))
        assertFalse(VideoUpNext.follows("track", live = false, upcoming = 0))
    }

    @Test
    fun theCardCountsDownInTheLast25Seconds() {
        val dur = 20 * min
        assertNull(VideoUpNext.card(dur - 26_000, dur, ended = false, hasNext = true, autoplay = true, live = false))
        assertEquals(25L, VideoUpNext.card(dur - 25_000, dur, false, true, true, false)?.secondsLeft)
        assertEquals(3L, VideoUpNext.card(dur - 2_100, dur, false, true, true, false)?.secondsLeft)
        // nothing queued, or the guide: no card
        assertNull(VideoUpNext.card(dur - 5_000, dur, false, hasNext = false, autoplay = true, live = false))
        assertNull(VideoUpNext.card(dur - 5_000, dur, false, true, true, live = true))
    }

    @Test
    fun autoplayOffStopsAndTheCardWaits() {
        val dur = 20 * min
        // near the end: the card, no countdown
        val near = VideoUpNext.card(dur - 5_000, dur, false, true, autoplay = false, live = false)
        assertEquals(VideoUpNext.Card(null), near)
        // at the end: it stays, and nothing plays on
        assertEquals(VideoUpNext.Card(null), VideoUpNext.card(dur, dur, true, true, false, false))
        assertFalse(VideoUpNext.playsOn(autoplay = false, live = false, hasNext = true))
        // autoplay on: plays on at the end, no card left over
        assertNull(VideoUpNext.card(dur, dur, true, true, true, false))
        assertTrue(VideoUpNext.playsOn(autoplay = true, live = false, hasNext = true))
        // the guide always plays on; with nothing next the end is the end as before
        assertTrue(VideoUpNext.playsOn(autoplay = false, live = true, hasNext = true))
        assertTrue(VideoUpNext.playsOn(autoplay = false, live = false, hasNext = false))
    }

    @Test
    fun aRunNobodyTouchedAsksTheWebWay() {
        // three played on by themselves (the default): the fourth asks first
        assertFalse(VideoUpNext.asksStillWatching(autoRun = 2, after = 3))
        assertTrue(VideoUpNext.asksStillWatching(autoRun = 3, after = 3))
        assertTrue(VideoUpNext.asksStillWatching(autoRun = 1, after = 1))
        // 0 in settings: never asks
        assertFalse(VideoUpNext.asksStillWatching(autoRun = 99, after = 0))
    }

    @Test
    fun youtubeUpNextDecodes() {
        val json = Json { ignoreUnknownKeys = true }
        val raw = """
            {"success": true, "reason": "next_video", "label": "Chan A",
             "items": [{"item_type": "youtube", "item_id": "a3", "title": "A3", "subtitle": "Chan A",
                        "artwork": "https://i.ytimg.com/vi/a3/mqdefault.jpg", "duration_s": 750,
                        "parent_id": "UCa", "parent_title": "Chan A", "published_at": "2026-03-01"}]}
        """.trimIndent()
        val res = json.decodeFromString<UpNextResponse>(raw)
        assertEquals("next_video", res.reason)
        assertEquals("youtube", res.items[0].itemType)
        assertEquals("a3", res.items[0].itemId)
        assertEquals("UCa", res.items[0].parentId)
    }
}
