package net.ssync.player

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class MusicFoldersTest {
    private lateinit var server: MockWebServer
    private lateinit var folders: FolderClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        folders = FolderClient(server.url("/").toString(), OkHttpClient())
    }

    @After
    fun tearDown() = server.shutdown()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    @Test
    fun aFolderWithFoldersAndSongs() = runTest {
        answer(
            """{"success": true, "name": "Live & rare", "path": "ab12/Rock/Live & rare", "up": [{"name": "Music", "path": "ab12"},
               {"name": "Rock", "path": "ab12/Rock"}], "folders": [{"name": "1999", "path": "ab12/Rock/Live & rare/1999", "songs": 12}],
               "folder_count": 1, "page": 1, "pages": 1, "song_count": 2, "songs": [{"id": 7, "title": "One", "artist_name": "A",
               "album_id": 3, "duration": 1000, "somewhere": "else"}, {"id": 8, "title": "Two"}]}""",
        )
        val here = folders.level("ab12/Rock/Live & rare", page = 2, search = " li ").orNull()!!
        val asked = server.takeRequest().requestUrl!!
        assertEquals("/api/library/v2/folders", asked.encodedPath)
        // whatever a folder is called, it arrives as it is
        assertEquals("ab12/Rock/Live & rare", asked.queryParameter("path"))
        assertEquals("2" to "li", asked.queryParameter("page") to asked.queryParameter("search"))
        assertEquals(listOf("Music", "Rock"), here.up.map { it.name })
        assertEquals(12, here.folders.single().songs)
        assertEquals(listOf(7, 8), here.songs.map { it.id })
        assertEquals("1 folder · 2 songs here", here.line())
        assertEquals("1 folder · 1,014 songs", here.line(below = 1014))
    }

    @Test
    fun allItsSongs() = runTest {
        answer("""{"success": true, "songs": [{"id": 1}], "next": 500}""")
        assertEquals(FolderSongs(listOf(LibSong(1)), 500), folders.songs("ab12").orNull())
        assertEquals("/api/library/v2/folders/songs?path=ab12&count=500&after=0", server.takeRequest().path)
        answer("""{"success": true, "songs": [], "next": null}""")
        assertEquals(FolderSongs(), folders.songs("ab12", shuffled = true).orNull())
        assertEquals("/api/library/v2/folders/songs?path=ab12&count=500&shuffle=1", server.takeRequest().path)
    }

    @Test
    fun aServerWithoutThem() = runTest {
        answer("<html>nothing here</html>", 404)
        assertEquals(404, (folders.level() as Reply.Refused).code)
    }

    @Test
    fun theLineUnderItsName() {
        assertEquals("", FolderLevel().line())
        assertEquals("1 song", FolderLevel(songCount = 1).line())
        assertEquals("6,100 folders", FolderLevel(folderCount = 6100).line())
    }
}
