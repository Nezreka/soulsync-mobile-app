package net.ssync.app.player

import kotlinx.coroutines.runBlocking
import net.ssync.player.QueueMarks
import net.ssync.player.RadioSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** starting a radio from a song, an album, an artist or a playlist, on this server and an older one */
class RadioStartTest {
    private fun songs(vararg ids: Int) = ids.joinToString(",") { """{"track_id": $it, "title": "t$it", "artist": "a", "album_id": 4}""" }
    private fun radio(seed: Int?, vararg ids: Int, kind: String = "sonic") =
        """{"success": true, "kind": "$kind", "seed": ${seed?.let { songs(it) } ?: "null"}, "tracks": [${songs(*ids)}]}"""

    @Test
    fun anAlbumsRadioOpensWithItsSeedAndIsMarkedSoItGoesOn() = runBlocking {
        val s = FakeServer { if ("/radio/album/12" in it) 200 to radio(7, 8, 9) else null }
        assertEquals("Radio from Punisher", TrackRadioStarter.start(s.api, s.coordinator, RadioSet.ALBUM, 12, "Punisher"))
        assertEquals(listOf("7", "8", "9"), s.queued)
        assertTrue(s.coordinator.queue.all { it.added == QueueMarks.RADIO })
    }

    @Test
    fun anOlderServerStartsFromOneOfTheAlbumsSongs() = runBlocking {
        val s = FakeServer {
            when {
                "/radio/album/" in it -> null
                "/radio/7?" in it -> 200 to radio(7, 8, 9)
                "/albums/12" in it -> 200 to """{"success": true, "album": {"id": 12, "title": "Punisher", "tracks": [{"id": 7, "title": "Kyoto", "file": {"path": "x"}}]}}"""
                else -> null
            }
        }
        val said = TrackRadioStarter.start(s.api, s.coordinator, RadioSet.ALBUM, 12, "Punisher")
        assertEquals(1, s.askedFor("/radio/album/12").size)
        assertTrue(said, said.startsWith("Sonic radio from"))
        assertEquals(listOf("7", "8", "9"), s.queued)
    }

    @Test
    fun aNoFromTheServerPlaysNothing() = runBlocking {
        val refused = FakeServer { 403 to """{"error": "not_allowed"}""" }
        assertEquals("Couldn't start a radio from Punisher", TrackRadioStarter.start(refused.api, refused.coordinator, RadioSet.ALBUM, 12, "Punisher"))
        val nothing = FakeServer { 200 to radio(null, kind = "none") }
        assertEquals("No radio from Punisher yet", TrackRadioStarter.start(nothing.api, nothing.coordinator, RadioSet.PLAYLIST, 12, "Punisher"))
        assertTrue(refused.queued.isEmpty() && nothing.queued.isEmpty())
    }

    @Test
    fun fromTheSongPlayingItKeepsPlaying() = runBlocking {
        val s = FakeServer { if ("/radio/2?" in it) 200 to radio(2, 8, 9) else null }
        fun song(id: String) = ActivePlayable(itemType = "track", itemId = id, title = id, streamUrl = "https://box/api/player/stream/track/$id")
        s.coordinator.playAudio(song("2"), listOf(song("3"), song("4")))
        val before = s.coordinator.activeItem
        assertEquals("Sonic radio from \u201Ct2\u201D", TrackRadioStarter.start(s.api, s.coordinator, 2, before!!.copy(title = "two")))
        // the one that was playing, not the one the menu knew: played again, it would start over
        assertTrue(before === s.coordinator.activeItem)
        assertEquals(listOf("2", "8", "9"), s.queued)
        assertEquals(listOf(null, QueueMarks.RADIO, QueueMarks.RADIO), s.coordinator.queue.map { it.added })
    }

    @Test
    fun theMenuOffersItOnWhatCanHaveOne() {
        for (type in listOf("track", "album", "artist", "playlist")) assertTrue(type, RadioMenu.offered(type, "12", owned = true, visiting = false))
        assertFalse(RadioMenu.offered("movie", "12", owned = true, visiting = false))
        assertFalse(RadioMenu.offered("track", "missing:a|b", owned = true, visiting = false))
        assertFalse(RadioMenu.offered("album", "12", owned = false, visiting = false))
        // a friend's server makes none for a visitor
        assertFalse(RadioMenu.offered("album", "12", owned = true, visiting = true))
    }
}
