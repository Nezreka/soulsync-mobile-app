package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SongWaysTest {
    private fun song(parent: String? = null, art: String? = null, type: String = "track", id: String = "7") =
        ActivePlayable(itemType = type, itemId = id, title = "KILL BILL", artworkUrl = art, streamUrl = "https://a/x", parentId = parent)

    @Test
    fun `the album is the one the song carries, else the one its cover is of`() {
        assertEquals(12, albumOf(song(parent = "12")))
        assertEquals(34, albumOf(song(art = "https://a/api/library/v2/artwork/album/34?size=thumb")))
        assertEquals(12, albumOf(song(parent = "12", art = "https://a/api/library/v2/artwork/album/34?size=thumb")))
    }

    @Test
    fun `an episode, a book and a song that isn't here have none`() {
        assertNull(albumOf(song()))
        assertNull(albumOf(song(parent = "12", type = "podcast_episode")))
        assertNull(albumOf(song(parent = "12", type = "audiobook")))
    }
}
