package net.ssync.player

import java.io.File
import net.ssync.network.VisitPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** what's written down of a queue, and what comes back of it */
class SavedQueueTest {
    private val home = "https://192-168-1-9.abc.example:8009"
    private val away = "https://music.example.com"

    private fun song(n: Int, vararg marks: Pair<String, Any>, uri: String = "$home/api/player/stream/track/$n") = SavedSong(
        id = "$n",
        uri = uri,
        key = "track:$n",
        title = "Song \"$n\"",
        artist = "Sigur Rós",
        cover = "$home/api/library/v2/artwork/album/$n",
        marks = mapOf(QueueMarks.TYPE to "track", QueueMarks.ROW to "old-$n", QueueMarks.STREAM to uri) + marks,
    )

    private fun queue(count: Int, order: List<Int>? = null) = SavedQueue((0 until count).map { song(it) }, order)

    @Test
    fun itComesBackAsItWas() {
        val was = SavedQueue(
            listOf(song(1, QueueMarks.PLAYLIST to 7, "since" to 5_000_000_000L, QueueMarks.NEXT to true), song(2, QueueMarks.ADDED to QueueMarks.RADIO)),
            order = listOf(1, 0),
        )
        assertEquals(was, SavedQueue.read(was.write(listOf(home)), home))
        val bare = SavedQueue(listOf(SavedSong("3", "file:///x/3.flac")))
        assertEquals(bare, SavedQueue.read(bare.write(listOf(home)), home))
    }

    @Test
    fun theServerMovedInTheMeantime() {
        val missing = MissingSong("Hoppípolla", "Sigur Rós", durationMs = 1)
        val was = SavedQueue(listOf(song(1), song(2, uri = missing.uri(home))))
        val text = was.write(listOf(away, home))
        val back = SavedQueue.read(text, away)!!
        assertEquals("$away/api/player/stream/track/1", back.songs[0].uri)
        assertEquals("$away/api/player/stream/track/1", back.songs[0].marks[QueueMarks.STREAM])
        assertEquals("$away/api/library/v2/artwork/album/1", back.songs[0].cover)
        assertEquals(away to missing, MissingSong.read(back.songs[1].uri))
        // another server's address stays, also one that only begins like this one's
        val near = SavedQueue(listOf(SavedSong("1", "${home}1/api/x", cover = "https://shop.example/c.jpg")))
        assertEquals(near, SavedQueue.read(near.write(listOf(home)), away))
    }

    @Test
    fun aBrokenFileIsNoQueue() {
        for (text in listOf("", "{", "[]", "{\"songs\":[]}", "{\"songs\":[{\"uri\":\"x\"}]}")) assertNull(text, SavedQueue.read(text, home))
        // an order that doesn't fit the songs would play some twice and others never
        for (order in listOf(listOf(0, 1), listOf(0, 1, 1), listOf(1, 2, 3))) {
            assertNull(SavedQueue.read(queue(3, order).write(emptyList()), home)!!.order)
        }
    }

    @Test
    fun aQueueWithoutAnEndIsKeptAroundTheSongThatIsOn() {
        val short = queue(5)
        assertEquals(short, short.cut("old-3"))
        val long = queue(5_000).cut("old-3000")
        assertEquals(SavedQueue.MOST, long.songs.size)
        assertEquals(SavedQueue.BEFORE, long.at("old-3000"))
        // near an end there's more of the other side
        assertEquals("old-0", queue(5_000).cut("old-10").songs.first().row)
        assertEquals("old-4999", queue(5_000).cut("old-4990").songs.last().row)
        assertEquals("old-0", queue(5_000).cut("nowhere").songs.first().row)
    }

    @Test
    fun shuffledItKeepsTheSongsThatPlayNext() {
        val order = (0 until 5_000).shuffled(kotlin.random.Random(3))
        val was = queue(5_000, order)
        val kept = was.cut("old-${order[1_000]}")
        assertEquals(order.subList(800, 2_800).map { "old-$it" }, kept.order!!.map { kept.songs[it].row })
        assertEquals(kept.songs.indices.toList(), kept.order!!.sorted())
        // the list itself stays in its own order
        assertEquals(kept.songs.map { it.id.toInt() }.sorted(), kept.songs.map { it.id.toInt() })
    }

    @Test
    fun rowsAreNewAndCountOnAsBefore() {
        // put in the queue as 9, 11 and 10
        val was = SavedQueue(listOf(9, 11, 10).map { song(it) })
        val before = QueueRows.next()
        val rows = was.renewed().songs.map { it.row }
        val after = QueueRows.next()
        val numbers = (listOf(before) + rows + after).map(QueueRows::number)
        assertEquals(listOf(rows[0], rows[2], rows[1]), rows.sortedBy(QueueRows::number))
        assertTrue(numbers.first() < numbers.drop(1).dropLast(1).min() && numbers.dropLast(1).max() < numbers.last())
        assertTrue(rows.none { it in was.songs.map(SavedSong::row) })
    }

    @Test
    fun aPlaceIsFoundAgainWhenTheQueueWasOnlyLookedAt() {
        // opened, not played, closed: the shelf still has the rows of before
        val shelf = SavedQueue(listOf(9, 11, 10).map { song(it) })
        val shown = shelf.renewed()
        val names = shown.namesIn(shelf)
        assertEquals(listOf(0, 1, 2), shown.songs.map { shelf.at(names.getValue(it.row)) })
        assertEquals(listOf(-1, -1, -1), shown.songs.map { shelf.at(it.row) })
    }

    @Test
    fun onlyYourOwnMusicIsKept() {
        assertTrue(SavedQueue.worth(listOf(song(1), song(2))))
        assertTrue(SavedQueue.worth(listOf(SavedSong("1", "$home/x"))))
        assertFalse(SavedQueue.worth(emptyList()))
        assertFalse(SavedQueue.worth(listOf(song(1), song(2, QueueMarks.TYPE to "audiobook"))))
        assertFalse(SavedQueue.worth(listOf(song(1, QueueMarks.CLOSED to true))))
        assertFalse(SavedQueue.worth(listOf(song(1, QueueMarks.ROOM to 4L))))
        assertFalse(SavedQueue.worth(listOf(song(1, uri = "${VisitPaths.base(home, 3)}/api/player/stream/track/1"))))
    }

    @Test
    fun theSpot() {
        val spot = SavedSpot("run-12", 61_000, 240_000, 2)
        assertEquals(spot, SavedSpot.read(spot.write()))
        assertEquals(SavedSpot("", 0, 0, 0), SavedSpot.read("\t0\t0\t0"))
        for (text in listOf("", "a\tb", "a\tb\t0\t0", "a\t1\t2")) assertNull(text, SavedSpot.read(text))
        assertEquals(-1, SavedQueue(listOf(SavedSong("1", "x"))).at(""))
    }

    @Test
    fun aShelfForEachProfile() {
        val dir = File.createTempFile("queue", "").apply { delete() }
        val shelf = QueueShelf(dir)
        assertNull(shelf.songs("1"))
        shelf.putSongs("1", "one")
        shelf.putSpot("1", "at one")
        shelf.putSongs("2", "two")
        shelf.putSongs("2", "two again")
        assertEquals(listOf("one", "at one", "two again", null), listOf(shelf.songs("1"), shelf.spot("1"), shelf.songs("2"), shelf.spot("2")))
        // nothing half written is left lying about, and no name leads out of the folder
        shelf.putSongs("../3", "three")
        assertEquals(setOf("1.json", "1.at", "2.json", "3.json"), dir.list()!!.toSet())
        shelf.clear("1")
        assertNull(shelf.songs("1"))
        assertEquals("two again", shelf.songs("2"))
        shelf.clear()
        assertFalse(dir.exists())
    }

    @Test
    fun nobodyIsToldAboutAQueueThatOnlyCameBack() {
        fun src(name: String) = File("src/main/kotlin/net/ssync/player/$name.kt").readText()
        for (name in listOf("MusicKeeper", "MissingSongSource", "SoulSyncPlaybackService")) assertTrue(name, src(name).contains("MusicQueue.resting) return"))
        val app = File("../../app/src/main/kotlin/net/ssync/app/player/PlaybackCoordinator.kt").readText()
        assertTrue(app.contains(">= 10_000L && !MusicQueue.resting) {"))
        // a tv doesn't take the play button
        assertTrue(File("../../app/src/main/AndroidManifest.xml").readText().contains("android:enabled=\"@bool/ss_keeps_last_queue\""))
        assertTrue(File("src/main/res/values-television/last_queue.xml").readText().contains(">false</bool>"))
    }
}
