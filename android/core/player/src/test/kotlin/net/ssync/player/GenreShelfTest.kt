package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class GenreShelfTest {
    private fun channel(name: String, kind: String = "genre", songs: Int = 1) = MusicChannel(
        id = name, name = name, kind = kind,
        trackItems = List(songs) { MusicChannelTrack(it, "t$it", "a", 200, it) },
    )

    private fun album(id: Int, artist: Int?, name: String?, here: Int = 10) =
        LibAlbum(id = id, title = "Album $id", artistId = artist, artistName = name, tracksPresent = here, trackCount = 10)

    @Test
    fun aGenreIsTheSameHoweverItsSpelled() {
        assertEquals(GenreShelf.key("Rap/Hip Hop"), GenreShelf.key("hip-hop / Rap"))
        assertEquals("b r", GenreShelf.key("R&B"))
        val channels = listOf(channel("Hip-Hop/Rap", "vibe"), channel("Jazz", songs = 0), channel("Rap/Hip Hop"))
        assertEquals("Rap/Hip Hop", GenreShelf.channel(channels, "hip hop rap")?.name)
        // nothing to play in it, or no such channel
        assertNull(GenreShelf.channel(channels, "jazz"))
        assertNull(GenreShelf.channel(channels, "polka"))
        assertEquals(listOf("Hip-Hop/Rap"), GenreShelf.moods(channels).map { it.name })
        assertEquals(listOf("Rap/Hip Hop"), GenreShelf.genres(channels).map { it.name })
    }

    @Test
    fun itsArtistsAreTheOnesWithTheMostAlbums() {
        val albums = listOf(
            album(1, 7, "Mara Vale"), album(2, 8, "Okada"), album(3, 8, "Okada"),
            album(4, 9, "Various Artists"), album(5, null, "Nobody"), album(6, 10, null),
        )
        assertEquals(listOf("Okada" to 2, "Mara Vale" to 1), GenreShelf.artists(albums).map { it.name to it.albums })
        assertEquals(1, GenreShelf.artists(albums, most = 1).size)
    }

    @Test
    fun onlyAlbumsWithSongsAreShuffled() {
        val albums = List(20) { album(it, 1, "a", here = if (it % 2 == 0) 5 else 0) }
        val some = GenreShelf.some(albums, 6, Random(3))
        assertEquals(6, some.size)
        assertEquals(emptyList<Int>(), some.map { it.id }.filter { it % 2 == 1 })
    }

    @Test
    fun theLineNeverCountsWhatIsntLoaded() {
        assertEquals("412 albums", GenreShelf.line(412, 60, 40, all = false))
        assertEquals("12 albums · 9 artists", GenreShelf.line(12, 12, 9, all = true))
        assertEquals("60+ albums", GenreShelf.line(null, 60, 40, all = false))
        assertEquals("1 album", GenreShelf.line(1, 1, 1, all = true))
    }
}
