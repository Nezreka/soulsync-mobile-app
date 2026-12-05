package net.ssync.player

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** the radio from one song, as the server sends it (api/player.py music_track_radio) */
class TrackRadioParseTest {
    private val client = PlayerApiClient("https://box", OkHttpClient())

    @Test
    fun aSonicRadioReadsTheSeedAndTheSongsInOrder() {
        val body = """{"success": true, "kind": "sonic",
            "seed": {"track_id": 7, "title": "Geyser", "artist": "Mitski", "duration_ms": 200000, "album_id": 3, "album": "Be the Cowboy", "artist_id": 1},
            "tracks": [
              {"track_id": 9, "title": "Kyoto", "artist": "Phoebe Bridgers", "duration_ms": 184000, "album_id": 4, "album": "Punisher", "artist_id": 2},
              {"track_id": 10, "title": "ICU", "artist": "Phoebe Bridgers", "duration_ms": 200000, "album_id": 4, "album": "Punisher", "artist_id": 2}
            ]}"""
        val r = client.parseTrackRadio(body)
        assertEquals("sonic", r.kind)
        assertEquals("Geyser", r.seed?.title)
        assertEquals(listOf(9, 10), r.tracks.map { it.id })
        assertEquals(4, r.tracks[0].albumId)
        assertEquals(184000L, r.tracks[0].durationMs)
    }

    @Test
    fun anEmptyRadioHasNoSeedAndNoSongs() {
        val r = client.parseTrackRadio("""{"success": true, "kind": "none", "seed": null, "tracks": []}""")
        assertEquals("none", r.kind)
        assertNull(r.seed)
        assertEquals(0, r.tracks.size)
    }

    @Test
    fun aRowWithoutAnIdOrTitleIsSkipped() {
        val r = client.parseTrackRadio("""{"kind": "artist", "tracks": [{"title": "no id"}, {"track_id": 3, "title": ""}, {"track_id": 4, "title": "ok"}]}""")
        assertEquals("artist", r.kind)
        assertEquals(listOf(4), r.tracks.map { it.id })
    }
}
