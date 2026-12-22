package net.ssync.app.player

import net.ssync.player.PlaylistTrackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** a playlist's page: what plays from which row, and what it says */
class PlaylistPageTest {
    private val api = FakeServer { null }.api
    private fun page(vararg songs: PlaylistTrackItem) =
        PlaylistPage("Mix", null, songs.toList(), DownloadTarget("playlist", "user:3", "Mix"), playlistId = 3)

    private val kyoto = PlaylistTrackItem(title = "Kyoto", artist = "Phoebe Bridgers", trackId = 9)
    private val icu = PlaylistTrackItem(title = "ICU", artist = "Phoebe Bridgers", trackId = 10)
    private val gone = PlaylistTrackItem(title = "Geyser", artist = "Mitski")

    @Test
    fun aRowPlaysFromItselfOnAlsoWhenTheSongIsInThePlaylistTwice() {
        val p = page(kyoto, gone, icu, kyoto)
        val q = p.queue(api)
        assertEquals(listOf(0, 2, 3), q.map { it.first })
        assertEquals(listOf("9", "10", "9"), p.from(0, q).map { it.itemId })
        // the second time round, not from the first
        assertEquals(listOf("9"), p.from(3, q).map { it.itemId })
        // a song that doesn't play starts nothing
        assertTrue(p.from(1, q).isEmpty())
        assertTrue(q.all { it.second.playlistId == 3 })
    }

    @Test
    fun itSaysHowManySongsAndHowManyArentThere() {
        assertEquals("24 songs", PlaylistText.count(24, 24))
        assertEquals("24 songs · 3 not in your library", PlaylistText.count(24, 21))
        assertEquals("1 song", PlaylistText.count(1, 1))
    }
}
