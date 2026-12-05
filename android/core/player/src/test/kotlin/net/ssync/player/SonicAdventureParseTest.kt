package net.ssync.player

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** a sonic adventure as the server sends it (api/player.py music_sonic_adventure) */
class SonicAdventureParseTest {
    private val client = PlayerApiClient("https://box", OkHttpClient())

    @Test
    fun aJourneyReadsBothEndsAndTheStepsInOrder() {
        val body = """{"success": true, "kind": "adventure", "reason": null, "tracks": [
            {"track_id": 7, "title": "Geyser", "artist": "Mitski", "duration_ms": 200000, "album_id": 3},
            {"track_id": 9, "title": "Kyoto", "artist": "Phoebe Bridgers", "duration_ms": 184000, "album_id": 4},
            {"track_id": 10, "title": "ICU", "artist": "Phoebe Bridgers", "duration_ms": 200000, "album_id": 4}]}"""
        val a = client.parseSonicAdventure(body)
        assertEquals("adventure", a.kind)
        assertNull(a.reason)
        assertEquals(listOf(7, 9, 10), a.tracks.map { it.id })
        assertEquals("Phoebe Bridgers", a.tracks[1].artist)
    }

    @Test
    fun noJourneySaysWhy() {
        val a = client.parseSonicAdventure("""{"success": true, "kind": "none", "reason": "not_analysed", "tracks": []}""")
        assertEquals("none", a.kind)
        assertEquals("not_analysed", a.reason)
        assertEquals(0, a.tracks.size)
    }
}
