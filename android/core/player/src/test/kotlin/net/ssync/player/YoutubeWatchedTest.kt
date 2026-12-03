package net.ssync.player

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * a youtube channel says how many videos are left, like a show: the youtube
 * home sends unwatched_count on each channel (core/player/youtube.home).
 */
class YoutubeWatchedTest {

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }

    @Test fun `a channel carries how many are left`() {
        val body = """{"success":true,"latest":[],"downloads":[],"channels":[
            {"id":"UC1","title":"Some left","video_count":40,"downloaded_count":2,"unwatched_count":12},
            {"id":"UC2","title":"All seen","video_count":5,"downloaded_count":0,"unwatched_count":0},
            {"id":"UC3","title":"Older server","downloaded_count":3},
            {"id":"UC4","title":"Lots","video_count":2000,"unwatched_count":1500}]}"""
        val ch = json.decodeFromString(YtOverviewResponse.serializer(), body).channels.associateBy { it.id }
        assertEquals("12", ch.getValue("UC1").unwatchedBadge)
        assertFalse(ch.getValue("UC1").allWatched)
        assertNull(ch.getValue("UC2").unwatchedBadge)
        assertTrue(ch.getValue("UC2").allWatched)
        // an older server sends no count: the card looks like before
        assertNull(ch.getValue("UC3").unwatchedCount)
        assertNull(ch.getValue("UC3").unwatchedBadge)
        assertFalse(ch.getValue("UC3").allWatched)
        assertEquals("999+", ch.getValue("UC4").unwatchedBadge)
    }

    @Test fun `marking a channel flips once everything is watched`() {
        val some = ytMarkWords("channel", 3, 10)
        assertTrue(some.markWatched)
        assertEquals("Mark channel watched", some.label)
        assertTrue(some.body.startsWith("3 unwatched videos"))
        val all = ytMarkWords("2025", 0, 10)
        assertFalse(all.markWatched)
        assertEquals("Mark 2025 unwatched", all.label)
        // nothing listed yet: marking watched, not "unwatched"
        assertTrue(ytMarkWords("channel", 0, 0).markWatched)
    }
}
