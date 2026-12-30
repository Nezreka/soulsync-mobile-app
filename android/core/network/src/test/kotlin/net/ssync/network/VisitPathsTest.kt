package net.ssync.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VisitPathsTest {
    private val visit = "/api/friends/3"

    @Test
    fun `titles songs and pictures are the friend's`() {
        for (p in listOf("/api/player/video-catalog", "/api/player/playable/movie/12", "/api/video/poster/movie/12",
            "/api/library/v2/albums", "/api/library/log-play", "/api/player/progress")) {
            assertEquals(visit + p, VisitPaths.route(visit + p))
        }
    }

    @Test
    fun `your own things go home`() {
        for (p in listOf("/api/player/settings", "/api/player/notifications/unread", "/api/player/home-layout",
            "/api/devices/me", "/api/profiles/2/avatar", "/api/weather/now", "/api/library/log-play/eligible")) {
            assertEquals(p, VisitPaths.route(visit + p))
        }
        // a server under a path of its own keeps it
        assertEquals("/soulsync/api/devices/me", VisitPaths.route("/soulsync/api/friends/3/api/devices/me"))
    }

    @Test
    fun `hear goes home even while visiting`() {
        // hear's chunks are microphone audio: your own server only, never a
        // friend's, however the address was built (design §7)
        for (p in listOf("/api/hear/session", "/api/hear/session/hs-1", "/api/hear/session/hs-1/chunk")) {
            assertEquals(p, VisitPaths.route(visit + p))
        }
        assertEquals("/soulsync/api/hear/session", VisitPaths.route("/soulsync/api/friends/3/api/hear/session"))
    }

    @Test
    fun `what a friend doesn't share is never answered with your own`() {
        for (p in listOf("/api/stats/cached", "/api/podcasts/watchlist", "/api/audiobooks/library", "/api/live/channels")) {
            assertEquals(visit + p, VisitPaths.route(visit + p))
        }
    }

    @Test
    fun `at home nothing changes`() {
        for (p in listOf("/api/player/settings", "/api/friends", "/api/friend-servers/3/share", "/api/video/poster/movie/12")) {
            assertEquals(p, VisitPaths.route(p))
        }
    }

    @Test
    fun `the same number in two places is two items`() {
        val home = "https://h:8443/api/player/stream/track/12"
        val theirs = VisitPaths.base("https://h:8443/", 3) + "/api/player/stream/track/12?q=1"
        assertEquals(3, VisitPaths.friendId(theirs))
        assertNull(VisitPaths.friendId(home))
        assertEquals("track:12", VisitPaths.itemKey("track", "12", home))
        assertNotEquals(VisitPaths.itemKey("track", "12", home), VisitPaths.itemKey("track", "12", theirs))
    }
}
