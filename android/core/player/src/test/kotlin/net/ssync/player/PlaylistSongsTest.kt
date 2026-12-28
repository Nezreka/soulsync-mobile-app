package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** a playlist's songs listed another way, and what an edited one asks the server for */
class PlaylistSongsTest {
    private fun song(n: Int, title: String, artist: String = "A", album: String? = null, ms: Long = 1000L * n, added: String? = null, track: Int? = n) =
        PlaylistTrackItem(title = title, artist = artist, album = album, trackId = track, durationMs = ms, position = n, key = "k$n", addedAt = added)

    private val songs = listOf(
        song(1, "Élan", "Zoe", "Two", ms = 9000, added = "2026-01-02"),
        song(2, "apple", "beth", "One", ms = 3000),
        song(3, "Drums", "Beth", "Album", ms = 5000, added = "2026-05-01"),
        song(4, "Zebra", "Amy", null, ms = 1000, added = "2025-01-01"),
    )
    private val placed = PlaylistSongs.placed(songs)
    private fun places(list: List<PlacedSong>) = list.map { it.place }

    @Test
    fun everyWayToListThem() {
        fun by(sort: SongSort) = places(PlaylistSongs.sorted(placed, sort))
        assertEquals(listOf(1, 2, 3, 4), by(SongSort.ORDER))
        assertEquals(listOf(3, 1, 4, 2), by(SongSort.ADDED))
        // big letters and accents don't count
        assertEquals(listOf(2, 3, 1, 4), by(SongSort.TITLE))
        assertEquals(listOf(4, 3, 2, 1), by(SongSort.ARTIST))
        assertEquals(listOf(4, 3, 2, 1), by(SongSort.ALBUM))
        assertEquals(listOf(4, 2, 3, 1), by(SongSort.LENGTH))
    }

    @Test
    fun bySoundGoesByTheServersPlaces() {
        assertEquals(listOf(1, 2, 3, 4), places(PlaylistSongs.sorted(placed, SongSort.SOUND, null)))
        // a song added since has no place in it: it stays at the end
        val flow = SoundOrder(order = listOf(3, 1, 2), analysed = 3, total = 3)
        assertEquals(listOf(3, 1, 2, 4), places(PlaylistSongs.sorted(placed, SongSort.SOUND, flow)))
        assertTrue(PlaylistSongs.hasFlow(flow))
        assertFalse(PlaylistSongs.hasFlow(flow.copy(tooLong = true)))
        assertFalse(PlaylistSongs.hasFlow(flow.copy(analysed = 2)))
        assertFalse(PlaylistSongs.hasFlow(null))
    }

    @Test
    fun onlyWhatMakesSenseIsOffered() {
        assertEquals(SongSort.entries, PlaylistSongs.sorts(songs, byServer = true))
        val bare = songs.map { it.copy(addedAt = null) }
        assertEquals(SongSort.entries - SongSort.ADDED - SongSort.SOUND, PlaylistSongs.sorts(bare, byServer = false))
        assertFalse(SongSort.SOUND in PlaylistSongs.sorts(songs.map { it.copy(trackId = null) }, byServer = true))
    }

    @Test
    fun findingLooksAtTitleArtistAndAlbum() {
        fun find(what: String) = places(PlaylistSongs.find(placed, what))
        assertEquals(listOf(1, 2, 3, 4), find("  "))
        assertEquals(listOf(1), find("elan"))
        assertEquals(listOf(2, 3), find("BETH"))
        assertEquals(listOf(3), find("beth dru"))
        assertEquals(listOf(2), find("one"))
        assertEquals(emptyList<Int>(), find("nope"))
    }

    @Test
    fun aDraftAsksForWhatWentAndTheNewOrder() {
        val draft = PlaylistDraft(placed)
        assertFalse(draft.changed)
        assertEquals(PlaylistDraft.Plan(emptyList(), null), draft.plan())
        val gone = draft.without(2)
        assertTrue(gone.changed)
        assertEquals(PlaylistDraft.Plan(listOf(PlaylistPick(2, "k2")), null), gone.plan())
        // the ones left are 1, 3 and 4: 1, 2 and 3 for the server by then
        assertEquals(PlaylistDraft.Plan(listOf(PlaylistPick(2, "k2")), listOf(3, 1, 2)), gone.after(4, null).plan())
        assertEquals(listOf(1, 4, 3), places(gone.after(4, 1).now))
        // behind a song that isn't there: nothing moves
        assertEquals(gone, gone.after(4, 2))
        assertEquals(listOf(2, 3, 4, 1), PlaylistDraft(placed).after(1, 4).plan().order)
        assertFalse(draft.after(4, null).after(4, 3).changed)
    }

    @Test
    fun aSongTheServerCantTellApartStays() {
        val odd = PlaylistDraft(PlaylistSongs.placed(listOf(song(1, "a").copy(key = null), song(2, "b"))))
        assertEquals(odd, odd.without(1))
        assertEquals(listOf(1), places(odd.without(2).now))
    }

    @Test
    fun anOldServersSongsGoByWhereTheyStand() {
        assertEquals(listOf(1, 2), places(PlaylistSongs.placed(songs.take(2).map { it.copy(position = null) })))
        assertNull(songs[1].addedAt)
    }

    @Test
    fun theWordsUnderBySound() {
        assertEquals("Working out an order…", PlaylistSongs.soundLine(null, failed = false))
        assertEquals("Couldn't work out an order. Try again in a moment.", PlaylistSongs.soundLine(null, failed = true))
        assertEquals("Each song leads into the next, by sound, key and tempo.", PlaylistSongs.soundLine(SoundOrder(listOf(1, 2, 3), 3, 3), false))
        assertEquals(
            "Ordered by the sound of 3 of 5 songs. The rest aren't in your library, or SoulSync doesn't know their sound yet.",
            PlaylistSongs.soundLine(SoundOrder(listOf(1, 2, 3, 4, 5), 3, 5), false),
        )
        assertEquals("SoulSync doesn't know the sound of enough of these songs yet.", PlaylistSongs.soundLine(SoundOrder(listOf(1, 2), 1, 2), false))
    }
}
