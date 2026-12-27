package net.ssync.app.player

import java.io.File
import net.ssync.player.LibSong
import net.ssync.player.PlaylistTrackItem
import net.ssync.player.QueueMarks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Smart album gapless" knows an album by its number: every song queued carries it */
class QueuedAlbumsTest {
    private val api = net.ssync.player.PlayerApiClient("http://localhost", okhttp3.OkHttpClient())

    @Test
    fun aPlaylistsSongsCarryTheirAlbum() {
        assertEquals("77", PlaylistTrackItem(title = "Geyser", artist = "Mitski", trackId = 5, albumId = 77).playable(api)!!.parentId)
        assertNull(PlaylistTrackItem(title = "Geyser", artist = "Mitski", trackId = 5).playable(api)!!.parentId)
        val page = PlaylistPage(
            name = "Mix", about = null, download = DownloadTarget("playlist", "1", "Mix"),
            songs = listOf(PlaylistTrackItem(title = "a", trackId = 1, albumId = 9), PlaylistTrackItem(title = "b", trackId = 2, albumId = 9)),
        )
        assertEquals(listOf("9", "9"), page.queue(api, missing = false).map { it.second.parentId })
    }

    @Test
    fun theLibrarysSongsCarryTheirs() {
        assertEquals(listOf("4", null), listOf(LibSong(1, albumId = 4), LibSong(2)).toPlayables(api).map { it.parentId })
    }

    /** a song made without it is a crossfade inside an album: every place that makes one says its album */
    @Test
    fun everyPlaceThatQueuesASongSaysItsAlbum() {
        val without = File("src/main/kotlin/net/ssync/app/player").listFiles()!!.filter { it.extension == "kt" }.flatMap { file ->
            val src = file.readText().replace("\r\n", "\n")
            Regex("""ActivePlayable\(\n\s*itemType = "track",\n(?:(?!\n\s*\)).)*""", RegexOption.DOT_MATCHES_ALL).findAll(src)
                .filterNot { it.value.contains("parentId = ") }
                .map { file.name + ": " + it.value.lines().first { l -> "itemId" in l }.trim() }
        }
        // the server's list of songs played lately has no album, and each plays alone
        // a missing one is told by its album's name (SameAlbum)
        assertEquals(listOf("MissingPlays.kt: itemId = song.id,", "MusicScreens.kt: itemId = row.itemId,"), without.sorted())
    }

    @Test
    fun anAlbumInsideAPlaylistIsNotAskedToBeRated() {
        val song = ActivePlayable(itemType = "track", itemId = "1", title = "a", streamUrl = "s", parentId = "9")
        assertEquals("9", RatePrompts.playedAlbum(song))
        assertNull(RatePrompts.playedAlbum(song.copy(playlistId = 3)))
        assertNull(RatePrompts.playedAlbum(song.copy(mixKey = "daily")))
        assertNull(RatePrompts.playedAlbum(song.copy(added = QueueMarks.RADIO)))
        assertTrue(File("src/main/kotlin/net/ssync/app/player/RatePrompt.kt").readText().contains("AlbumListen.Song(it.itemId, playedAlbum(it))"))
    }
}
