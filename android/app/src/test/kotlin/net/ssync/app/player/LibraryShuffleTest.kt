package net.ssync.app.player

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** shuffle over everything on this server, over what's loaded on an older one */
class LibraryShuffleTest {
    private fun batch(next: String?, vararg ids: Int) =
        """{"success": true, "seed": "abc", "next": ${next?.let { "\"$it\"" } ?: "null"}, "songs": [${ids.joinToString(",") { """{"id": $it, "title": "t$it"}""" }}]}"""
    private fun loaded(vararg ids: Int) =
        ids.map { ActivePlayable(itemType = "track", itemId = "$it", title = "$it", streamUrl = "https://box/api/player/stream/track/$it") }

    @Test
    fun everySongOfTheViewIsShuffledAndTheQueueKnowsWhereItGoesOn() = runBlocking {
        val s = FakeServer { if ("/songs/shuffle" in it) 200 to batch("5.31", 41, 42) else null }
        assertTrue(LibraryShuffle.start(s.api, s.coordinator, mapOf("artist" to "7"), loaded(1, 2)))
        assertEquals(listOf("41", "42"), s.queued)
        assertEquals("GET /api/library/v2/songs/shuffle?count=100&after=0&artist=7", s.askedFor("shuffle").single())
        assertEquals("5.31", s.coordinator.queue.last().shuffle?.after)
        assertEquals(mapOf("artist" to "7"), s.coordinator.queue.last().shuffle?.view)
    }

    @Test
    fun everyShuffleOfTheLibraryGoesThroughIt() {
        fun src(name: String) = java.io.File("src/main/kotlin/net/ssync/app/player/$name").readText()
        // the tracks tab, the library station on for you, and an artist's page
        assertEquals(2, src("MusicScreens.kt").split("LibraryShuffle.start(api, coordinator, loaded = songs.toPlayables(api))").size - 1)
        assertEquals(2, src("CinemaMusicDetailScreens.kt").split("LibraryShuffle.start(api, coordinator, mapOf(\"artist\" to ").size - 1)
        assertFalse(src("MusicScreens.kt").contains("songs.toPlayables(api).shuffled()"))
    }

    @Test
    fun allOfItInOneBatchIsAQueueLikeAnyOther() = runBlocking {
        val s = FakeServer { if ("/songs/shuffle" in it) 200 to batch(null, 41, 42) else null }
        LibraryShuffle.start(s.api, s.coordinator)
        assertNull(s.coordinator.queue.last().shuffle)
    }

    @Test
    fun anOlderServerShufflesWhatIsLoaded() = runBlocking {
        // its shuffle ignores the filters: songs by anyone, so they're not used
        val older = FakeServer { if ("/songs/shuffle" in it) 200 to """{"success": true, "songs": [{"id": 90, "title": "x"}]}""" else null }
        assertTrue(LibraryShuffle.start(older.api, older.coordinator, mapOf("artist" to "7"), loaded(1, 2, 3)))
        assertEquals(setOf("1", "2", "3"), older.queued.toSet())
        // and one without the route at all
        val oldest = FakeServer { null }
        assertTrue(LibraryShuffle.start(oldest.api, oldest.coordinator, loaded = loaded(1)))
        assertEquals(listOf("1"), oldest.queued)
        assertFalse(LibraryShuffle.start(oldest.api, FakeServer { null }.coordinator))
    }
}
