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
        val q = p.queue(api, missing = false)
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
        assertEquals("1 song", PlaylistText.count(listOf(kyoto), 1))
        assertEquals("2 songs · 1 not in your library", PlaylistText.count(listOf(kyoto, gone), 1))
        val hidden = gone.copy(unplayable = "explicit")
        assertEquals("3 songs · 1 not in your library · 1 explicit, hidden for this profile", PlaylistText.count(listOf(kyoto, gone, hidden), 1))
    }

    @Test
    fun aSongThatIsntHereStandsInItsPlaceWhenItCanBeFound() {
        val hidden = icu.copy(trackId = null, unplayable = "explicit")
        val q = page(kyoto, gone, hidden, icu).queue(api, missing = true)
        assertEquals(listOf("9", "missing:mitski|geyser", "10"), q.map { it.second.itemId })
        val song = q[1].second
        assertEquals("Mitski · Not in your library", song.subtitle)
        assertEquals("https://box" to gone.missing, net.ssync.player.MissingSong.read(song.streamUrl))
        assertEquals(3, song.playlistId)
        assertEquals(false, song.inLibrary)
        // once only a clip was found, it says so
        assertEquals("Mitski · 30 s clip", MissingPlays.line(song, mapOf(song.itemId to true)))
        assertEquals("Mitski · Not in your library", MissingPlays.line(song, mapOf(song.itemId to false)))
    }

    @Test
    fun aRowSaysWhyItCantPlay() {
        assertEquals("Phoebe Bridgers", PlaylistText.line(kyoto, clip = false))
        assertEquals("Mitski · Not in your library", PlaylistText.line(gone, clip = false))
        assertEquals("Mitski · 30 s clip", PlaylistText.line(gone, clip = true))
        assertEquals("Mitski · Explicit, hidden for this profile", PlaylistText.line(gone.copy(unplayable = "explicit"), clip = false))
    }
}
