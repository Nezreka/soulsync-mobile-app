package net.ssync.app.player

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test

/** what the server passes on to last.fm as playing: who the song is by, and from where it was started */
class SongHeartbeatTest {
    @Test
    fun itSaysTheArtistAndThePlaylist() = runBlocking {
        val s = FakeServer { 200 to """{"success": true}""" }
        s.coordinator.playAudio(
            ActivePlayable(
                itemType = "track", itemId = "7", title = "Monkey", subtitle = "Low \u00B7 The Great Destroyer",
                streamUrl = "https://box/api/player/stream/track/7", playlistId = 12,
            ),
            emptyList(),
        )
        withTimeout(5_000) { while (s.sentTo("/player/presence").isEmpty()) delay(10) }
        val beat = s.sentTo("/player/presence").first()
        assertTrue(beat, beat.contains(""""context":{"type":"playlist","id":12}"""))
        assertTrue(beat, beat.contains(""""subtitle":"Low","""))
    }
}
