package net.ssync.app.player

import java.io.File
import kotlinx.coroutines.test.runTest
import net.ssync.player.LibAlbumDetail
import net.ssync.player.LibArtistRef
import net.ssync.player.LibTrack
import net.ssync.player.MissingSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** an album plays all of its songs, the ones that aren't in the library too (#2994) */
class AlbumSongsTest {
    private val album = LibAlbumDetail(
        id = 9,
        title = "Blue",
        primaryArtist = LibArtistRef(1, "Joni"),
        tracks = listOf(
            LibTrack(id = 2, title = "All I Want", fileCount = 1),
            LibTrack(id = 3, title = "Carey", isMissing = true),
            LibTrack(title = ""),
            LibTrack(title = "My Old Man"),
        ),
    )
    private val carey = MissingSong("Carey", "Joni").id

    @Test
    fun everySongPlaysFromItsOwnRow() {
        val queue = album.queue(FakeServer { null }.api, missing = true)
        assertEquals(listOf(0, 1, 3), queue.map { it.first })
        assertEquals(listOf("2", carey, MissingSong("My Old Man", "Joni").id), queue.map { it.second.itemId })
        assertTrue(queue[1].second.streamUrl.orEmpty().startsWith(MissingSong.SCHEME))
        assertEquals("Joni · ${MissingPlays.NOT_HERE}", queue[1].second.subtitle)
    }

    @Test
    fun aProfileThatOnlyPlaysItsLibraryGetsThoseSongs() {
        assertEquals(listOf("2"), album.playables(FakeServer { null }.api).map { it.itemId })
    }

    private fun body(status: String, tracks: String = "") =
        200 to """{"album":{"id":9,"title":"Blue","primary_artist":{"id":1,"name":"Joni"},"tracklist_sync":{"status":"$status"},"tracks":[$tracks]}}"""

    @Test
    fun anAlbumNobodyHasASongOfWaitsForItsTrackList() = runTest {
        var asked = 0
        val server = FakeServer { if (++asked < 3) body("pending") else body("pending", """{"title":"Carey"}""") }
        assertEquals(listOf(carey), server.api.albumSongs(9, missing = true).map { it.itemId })
        assertEquals(List(3) { "GET /api/library/v2/albums/9?resolve=1" }, server.asked)
    }

    @Test
    fun itGivesUpAndNeverWaitsForAProfileThatOnlyPlaysItsLibrary() = runTest {
        val slow = FakeServer { body("pending") }
        assertEquals(emptyList<String>(), slow.api.albumSongs(9, missing = true).map { it.itemId })
        assertEquals(15, slow.asked.size)
        val plain = FakeServer { body("pending") }
        assertEquals(0, plain.api.albumSongs(9, missing = false).size)
        assertEquals(listOf("GET /api/library/v2/albums/9"), plain.asked)
    }

    /** the menus and links play an album the same way its page does */
    @Test
    fun noPlaceBuildsAnAlbumsQueueByItself() {
        val files = File("src/main/kotlin/net/ssync/app/player").listFiles()!!.filter { it.extension == "kt" }
        listOf("MediaContextMenu.kt", "PastedLinks.kt").forEach { name ->
            assertTrue(name, files.first { it.name == name }.readText().contains("api.albumSongs("))
        }
    }
}
