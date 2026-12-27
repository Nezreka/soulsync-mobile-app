package net.ssync.player.car

import java.io.File
import kotlin.random.Random
import net.ssync.player.CarArt
import net.ssync.player.DownloadTask
import net.ssync.player.LibAlbum
import net.ssync.player.LibArtist
import net.ssync.player.LibSong
import net.ssync.player.MusicChannel
import net.ssync.player.MusicChannelTrack
import net.ssync.player.MusicPlaylist
import net.ssync.player.MusicQuickSearch
import net.ssync.player.OfflineCodec
import net.ssync.player.TaskState
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** ids, pages, covers, downloads and the voice's pick: the car's parts that need no server */
class CarPartsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun idsReadBackAsWhatTheyWere() {
        assertEquals(CarIds.How.RADIO to CarIds.Thing("artist", "7"), CarIds.playing("radio:artist:7"))
        assertEquals(CarIds.How.PLAY to CarIds.Thing("album", "12"), CarIds.playing("album:12"))
        assertEquals(CarIds.How.SHUFFLE to CarIds.Thing("artist", "7"), CarIds.playing("artist:7"))
        assertEquals(CarIds.How.SHUFFLE to CarIds.Thing("kept", ""), CarIds.playing("shuffle:kept"))
        assertEquals(CarIds.How.PLAY to CarIds.Thing("kept", "playlist:user:3"), CarIds.playing("play:kept:playlist:user:3"))
        assertEquals(5 to CarIds.Thing("album", "12"), CarIds.picked("track:5@album:12"))
        assertEquals(5 to null, CarIds.picked("track:5"))
        assertNull(CarIds.picked("track:x"))
        assertNull(CarIds.playing("shuffle"))
        assertNull(CarIds.playing(""))
    }

    @Test
    fun aCarThatAsksForEverythingGetsIt() {
        val all = (1..5).toList()
        assertEquals(all, CarIds.page(all, 0, Int.MAX_VALUE))
        assertEquals(emptyList<Int>(), CarIds.page(all, 1, Int.MAX_VALUE))
        assertEquals(listOf(3, 4), CarIds.page(all, 1, 2))
        assertEquals(listOf(5), CarIds.page(all, 2, 2))
        assertEquals(all, CarIds.page(all, 0, 0))
    }

    @Test
    fun coversComeFromTheServerOrAStoreAndNowhereElse() {
        assertEquals("/api/library/v2/artwork/artist/7?size=thumb", CarArt.source("artist", "7"))
        assertEquals("/api/x/1.jpg", CarArt.source("cover", "/api/x/1.jpg"))
        assertEquals("https://i.scdn.co/image/ab", CarArt.source("cover", "https://i.scdn.co/image/ab"))
        for (bad in listOf("http://10.0.0.1/x", "/etc/hosts", "/api/../secret", "file:///data/x", "")) assertNull(bad, CarArt.source("cover", bad))
        assertNull(CarArt.source("album", "12/../../x"))
        assertNull(CarArt.source("track", "12"))
        // album 12 of another server is another album
        assertNotEquals(CarArt.name("aa", "/api/x"), CarArt.name("bb", "/api/x"))
    }

    @Test
    fun aSavedCoverIsTheOnlyFileItHandsOut() {
        val files = tmp.newFolder("files")
        val dir = File(files, "soulsync_offline").apply { mkdirs() }
        val cover = File(dir, "a.jpg").apply { writeText("x") }
        assertEquals(cover.canonicalFile, CarArt.kept(files, cover.path))
        assertNull(CarArt.kept(files, File(files, "vault.bin").path))
        assertNull(CarArt.kept(files, File(dir, "../vault.bin").path))
        assertNull(CarArt.kept(files, File(dir, "downloads.json").path))
    }

    private fun kept(vararg songs: DownloadTask): KeptMenu {
        val dir = tmp.newFolder()
        File(dir, "downloads.json").writeText(OfflineCodec.encodeTasks(songs.toList()))
        return KeptMenu(KeptSongs(dir), Random(1))
    }

    private fun song(id: Int, album: Int?, state: TaskState = TaskState.DOWNLOADED, n: Int = id) = DownloadTask(
        key = "track:$id", itemType = "track", itemId = "$id", title = "Song $id", artist = "Bicep", albumId = album?.toString().orEmpty(),
        groupType = if (album == null) "track" else "album", groupId = album?.toString() ?: "$id", groupTitle = if (album == null) "" else "Isles",
        sortIndex = n, state = state, localPath = "/x/$id.flac", localArtwork = "/x/$id.jpg",
    )

    @Test
    fun downloadsAreThereWithNoServer() {
        val menu = kept(song(1, 12), song(2, 12), song(3, 12, TaskState.QUEUED), song(4, null))
        assertTrue(menu.any())
        val rows = menu.rows("kept")!!
        assertEquals(setOf("shuffle:kept", "kept:album:12", "kept:songs:all"), rows.map { it.id }.toSet())
        assertEquals("3 songs", rows[0].about)
        assertEquals(listOf("shuffle:kept:album:12", "track:1@kept:album:12", "track:2@kept:album:12"), menu.rows("kept:album:12")!!.map { it.id })
        val queue = menu.play("track:2@kept:album:12")!!
        assertEquals(listOf(1, 2) to 1, queue.songs.map { it.id } to queue.start)
        assertEquals("/x/1.jpg", queue.songs[0].cover)
        assertEquals(setOf(1, 2, 4), menu.play("shuffle:kept")!!.songs.map { it.id }.toSet())
        // what isn't kept is the server's to answer
        assertNull(menu.rows("album:12"))
        assertNull(menu.play("track:2@album:12"))
        assertNull(menu.play("play:album:12"))
    }

    @Test
    fun withNoServerAPickPlaysFromTheDownloads() {
        val menu = kept(song(1, 12), song(2, 12), song(4, null))
        assertEquals(listOf(1, 2) to 1, menu.instead("track:2@album:12")!!.let { q -> q.songs.map { it.id } to q.start })
        assertEquals(listOf(1, 2), menu.instead("play:album:12")!!.songs.map { it.id })
        assertEquals(3, menu.instead("play:album:99")!!.songs.size)
        assertEquals(3, menu.instead(null)!!.songs.size)
        assertEquals(listOf("track:2@kept:album:12"), menu.search("song 2").map { it.id })
        assertNull(kept().instead("shuffle"))
        assertFalse(kept().any())
        assertEquals(listOf("again:kept"), kept().rows("kept")!!.map { it.id })
    }

    @Test
    fun withNoServerSomethingSaidIsLookedForInTheDownloads() {
        val menu = kept(song(1, 12), song(2, 12), song(4, null).copy(title = "Kyoto", artist = "Phoebe Bridgers"))
        assertEquals(listOf(1, 2), menu.asked(CarAsk("isles"))!!.songs.map { it.id })
        assertEquals(listOf(1, 2), menu.asked(CarAsk("Isles by Bicep"))!!.songs.map { it.id })
        assertEquals(setOf(1, 2), menu.asked(CarAsk("bicep"))!!.songs.map { it.id }.toSet())
        assertEquals(4, menu.asked(CarAsk("kyoto"))!!.let { it.songs[it.start].id })
        assertEquals(3, menu.asked(CarAsk("something else"))!!.songs.size)
        assertNull(kept().asked(CarAsk("isles")))
    }

    // ── what the voice meant ──

    private val hits = MusicQuickSearch(
        artists = listOf(LibArtist(1, "The Beatles"), LibArtist(2, "Beyoncé"), LibArtist(3, "Weezer")),
        albums = listOf(LibAlbum(10, "Abbey Road", artistName = "The Beatles", tracksPresent = 17), LibAlbum(11, "Weezer", artistName = "Weezer", tracksPresent = 10), LibAlbum(12, "Lemonade", artistName = "Beyoncé")),
        songs = listOf(LibSong(20, "Stand", "Me First"), LibSong(21, "Stand by Me", "Ben E. King"), LibSong(22, "Something", "The Beatles"), LibSong(23, "Something", "Lasgo")),
    )
    private val lists = listOf(MusicPlaylist(JsonPrimitive(3), "Road Trip", trackCount = 9))
    private val channels = listOf(MusicChannel("g:jazz", "Jazz", trackItems = listOf(MusicChannelTrack(1, "a", "b", 9, null))))
    private fun pick(said: String, vararg extras: Pair<String, String>) =
        CarSearch.pick(CarSearch.heard(said) { extras.toMap()[it.removePrefix("android.intent.extra.")] }, hits, lists, channels)

    @Test
    fun aNameSaidInFullIsWhatPlays() {
        assertEquals("shuffle:artist:1", pick("beatles"))
        assertEquals("shuffle:artist:2", pick("beyonce"))
        assertEquals("play:album:10", pick("abbey road"))
        assertEquals("play:album:10", pick("Abbey Road by The Beatles"))
        assertEquals("track:21", pick("stand by me"))
        assertEquals("track:23", pick("something by lasgo"))
        assertEquals("play:playlist:3", pick("road trip playlist"))
        assertEquals("shuffle:channel:g:jazz", pick("jazz music"))
        // nobody has a song of it: not an album to play
        assertNotEquals("play:album:12", pick("lemonade"))
    }

    @Test
    fun whatTheAssistantAlreadyKnowsCounts() {
        assertEquals("shuffle:artist:3", pick("weezer"))
        assertEquals("play:album:11", pick("weezer weezer", "focus" to "vnd.android.cursor.item/album", "album" to "Weezer", "artist" to "Weezer"))
        assertEquals("track:22", pick("something the beatles", "focus" to "vnd.android.cursor.item/audio", "title" to "Something", "artist" to "The Beatles"))
        assertEquals("shuffle:artist:2", pick("beyoncé", "focus" to "vnd.android.cursor.item/artist", "artist" to "Beyoncé"))
        assertEquals("shuffle:channel:g:jazz", pick("some jazz", "focus" to "vnd.android.cursor.item/genre", "genre" to "Jazz"))
        assertNull(CarSearch.pick(CarAsk("nothing at all"), MusicQuickSearch(), emptyList(), emptyList()))
    }
}
