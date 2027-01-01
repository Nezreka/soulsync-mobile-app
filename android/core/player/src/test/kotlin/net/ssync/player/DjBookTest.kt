package net.ssync.player

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val BRIDGE = DjMode("bridge", "Bridge", "", holds = false)
private val TWIN = DjMode("twin", "Sound-alikes", "", holds = false)
private val ARTIST = DjMode("artist", "Same artist", "", holds = true)

/** a queue the DJ works on, with a server that always has a song */
private class DjParty(vararg songs: Int, var at: Int = 0) {
    val book = DjBook()
    var rows = songs.map { DjRow("r$it", it) }
    var mixed = false
    var fresh = 1000
    private var names = 0
    val asks = ArrayList<DjAsk>()
    /** the songs there are to pick from. null: always another one */
    var shelf: List<Int>? = null

    val songs: List<Int?> get() = rows.map { it.song }
    /** the queue as somebody would write it down: its picks in brackets */
    val line: String get() = rows.joinToString(" ") { if (it.pick) "(${it.song})" else "${it.song ?: "-"}" }

    fun choose(mode: DjMode?) {
        change(book.choose(mode, rows, at))
        settle()
    }

    fun change(out: Set<String>, put: List<DjPut> = emptyList()) {
        val now = rows[at].row
        val to = rows.filterTo(ArrayList()) { it.row !in out }
        for (p in put) to.add(to.indexOfFirst { it.row == p.after } + 1, DjRow(p.row, p.pick.song.id, pick = true))
        rows = to
        at = rows.indexOfFirst { it.row == now }
    }

    /** one look. gives the question, when there is one */
    fun look(): DjAsk? {
        repeat(20) {
            val todo = book.look(rows, at, mixed)
            if (todo.out.isEmpty()) return todo.ask
            change(todo.out)
        }
        error("it never stops taking songs out")
    }

    /** a song after each it was asked about */
    fun answer(ask: DjAsk): DjAnswer {
        asks += ask
        val holds = book.mode?.holds == true
        shelf?.let { all ->
            val picks = all.filter { it !in ask.exclude && it !in ask.queue }.take(ask.count).map { DjPick(0, ask.mode, ArtistTopTrack(it, "t")) }
            return DjAnswer(picks, 1, null, "Nothing else fits.".takeIf { picks.isEmpty() })
        }
        val picks = if (holds) List(ask.count) { DjPick(0, ask.mode, song()) } else ask.rows.indices
            .filter { ask.mode != DjBook.BRIDGE || it + 1 < ask.queue.size }.map { DjPick(it, ask.mode, song()) }
        return DjAnswer(picks, if (holds) 1 else picks.size, null, null)
    }

    private fun song() = ArtistTopTrack(fresh++, "t")

    fun settle() {
        repeat(30) {
            val ask = look() ?: return
            change(emptySet(), book.take(ask, answer(ask), rows, at) { "p${names++}" })
        }
        error("it never stops asking")
    }

    fun play(by: Int = 1) {
        at = (at + by).coerceAtMost(rows.lastIndex)
        settle()
    }
}

/** what the DJ does to a queue */
class DjBookTest {
    @Test
    fun aSongGoesBetweenTheNextOnesAndMoreComeAsItPlays() {
        val p = DjParty(1, 2, 3, 4, 5, 6, 7, 8, 9)
        p.choose(BRIDGE)
        // four at a time, and the fifth is only told so that the fourth knows where it leads
        assertEquals(listOf(1, 2, 3, 4, 5), p.asks.single().queue)
        assertEquals("1 (1000) 2 (1001) 3 (1002) 4 (1003) 5 6 7 8 9", p.line)
        p.play(2)
        assertEquals("not yet", 1, p.asks.size)
        p.play(2)
        assertEquals(listOf(5, 6, 7, 8, 9), p.asks.last().queue)
        assertTrue(p.line.endsWith("5 (1004) 6 (1005) 7 (1006) 8 (1007) 9"))
    }

    @Test
    fun whatItIsToldNotToPick() {
        val p = DjParty(1, 2, 3, 4, 5, 6, 7, 8, 9, at = 2)
        p.choose(TWIN)
        val ask = p.asks.first()
        assertEquals(listOf(3, 4, 5, 6, 7), ask.queue)
        assertEquals(listOf(2, 1), ask.recent)
        assertEquals(setOf(1, 2, 8, 9), ask.exclude.toSet())
        assertEquals(false, ask.last)
    }

    @Test
    fun theLastSongHasNothingToBridgeToButCanHaveASoundAlike() {
        val bridge = DjParty(1, 2)
        bridge.choose(BRIDGE)
        assertEquals("1 (1000) 2", bridge.line)
        bridge.play(2)
        assertEquals("nothing to ask about the last one", 1, bridge.asks.size)
        val twin = DjParty(1, 2)
        twin.choose(TWIN)
        assertEquals("1 (1000) 2 (1001)", twin.line)
        assertTrue(twin.asks.single().last)
    }

    @Test
    fun songsThatArentInTheLibraryAreLeftAlone() {
        val p = DjParty(1, 2, 3, 4)
        p.rows = p.rows.mapIndexed { i, r -> if (i == 2) r.copy(song = null) else r }
        p.choose(TWIN)
        assertEquals("1 (1000) 2 (1001) - 4", p.line)
        assertTrue("nothing of ours comes after the second", p.asks.single().last)
        // the one behind it has its turn once it's near
        p.play(2)
        assertEquals("1 (1000) 2 (1001) - 4 (1002)", p.line)
    }

    @Test
    fun somethingElseOrOffTakesItsSongsOutAgain() {
        val p = DjParty(1, 2, 3)
        p.choose(TWIN)
        p.play()
        assertEquals("1 (1000) 2 (1001) 3 (1002)", p.line)
        // its song is on: it plays to the end, and the next one is picked for it
        p.choose(BRIDGE)
        assertEquals("1 (1000) (1003) 2 (1004) 3", p.line)
        assertEquals(listOf(1000, 2, 3), p.asks.last().queue)
        p.choose(null)
        assertEquals("1 (1000) 2 3", p.line)
        assertNull(p.book.mode)
    }

    /** the queue had moved on, so Undo can't put it where it stood */
    @Test
    fun aSongBroughtBackSomewhereElseIsTheirs() {
        val p = DjParty(1, 2, 3, 4)
        p.choose(TWIN)
        val taken = p.rows[1]
        p.change(setOf(taken.row))
        p.settle()
        repeat(2) { p.play() }
        p.rows = p.rows.take(p.at + 1) + taken + p.rows.drop(p.at + 1)
        p.settle()
        assertEquals(1, p.songs.count { it == taken.song })
        p.choose(null)
        assertEquals(1, p.songs.count { it == taken.song })
    }

    @Test
    fun aSongTakenOutByHandDoesntComeBackAndNeitherDoesAnother() {
        val p = DjParty(1, 2, 3, 4, 5, 6, 7, 8)
        p.choose(TWIN)
        p.rows = p.rows.filter { it.song != 1000 }
        p.settle()
        assertEquals("1 2 (1001) 3 (1002) 4 (1003) 5 6 7 8", p.line)
        p.play(4)
        assertTrue(1000 in p.asks.last().exclude)
    }

    @Test
    fun otherSongsMeansNoneOfTheseAgain() {
        val p = DjParty(1, 2, 3)
        p.choose(BRIDGE)
        assertEquals("1 (1000) 2 (1001) 3", p.line)
        p.change(p.book.others(p.rows, p.at))
        p.settle()
        assertEquals("1 (1002) 2 (1003) 3", p.line)
        assertTrue(p.asks.last().exclude.containsAll(listOf(1000, 1001)))
    }

    @Test
    fun whenThereAreNoOthersTheSameOnesStay() {
        val p = DjParty(1, 2)
        p.shelf = listOf(50, 51, 52)
        p.choose(ARTIST)
        assertEquals("1 (50) (51) (52) 2", p.line)
        p.change(p.book.others(p.rows, p.at))
        p.settle()
        assertEquals("1 (50) (51) (52) 2", p.line)
        assertEquals(ARTIST, p.book.mode)
        // one taken out by hand doesn't come along
        p.change(setOf(p.rows.first { it.song == 51 }.row))
        p.settle()
        p.change(p.book.others(p.rows, p.at))
        p.settle()
        assertEquals("1 (50) (52) 2", p.line)
    }

    @Test
    fun aSongOfItsMovedByHandIsYours() {
        val p = DjParty(1, 2, 3)
        p.choose(TWIN)
        val row = p.rows.first { it.song == 1000 }
        p.book.moved(row.row)
        p.rows = p.rows - row + row
        p.settle()
        p.choose(null)
        assertEquals("1 2 3 1000", p.rows.joinToString(" ") { "${it.song}" })
    }

    @Test
    fun aBridgeWhoseOtherEndIsGoneIsPickedAgainAndASoundAlikeStays() {
        for ((mode, want) in listOf(BRIDGE to "1 (1003) 3 (1002) 4", TWIN to "1 (1000) 3 (1002) 4 (1003)")) {
            val p = DjParty(1, 2, 3, 4)
            p.choose(mode)
            p.rows = p.rows.filter { it.song != 2 }
            p.settle()
            assertEquals(mode.id, want, p.line)
        }
    }

    @Test
    fun playNextGoesRightAfterTheSongAndTheGapsAreFilledAgain() {
        val p = DjParty(1, 2, 3)
        p.choose(TWIN)
        p.rows = p.rows.take(1) + DjRow("x", 50, next = true) + p.rows.drop(1)
        p.settle()
        assertEquals("1 (1003) 50 (1004) 2 (1001) 3 (1002)", p.line)
    }

    @Test
    fun aShuffleStartsItsGapsOver() {
        val p = DjParty(1, 2, 3, 4, 5, 6)
        p.choose(BRIDGE)
        p.rows = p.rows.take(1) + p.rows.drop(1).shuffled(Random(3))
        p.mixed = true
        p.settle()
        val own = p.rows.filter { !it.pick }
        assertEquals(6, own.size)
        own.zipWithNext().take(4).forEach { (a, b) ->
            assertEquals("one between ${a.song} and ${b.song}", 2, p.rows.indexOf(b) - p.rows.indexOf(a))
        }
    }

    @Test
    fun staysWithOneArtistUntilTheresNothingMore() {
        val p = DjParty(1, 2, 3)
        p.choose(ARTIST)
        assertEquals("1 (1000) (1001) (1002) (1003) (1004) 2 3", p.line)
        p.play(4)
        // more come behind the last of them, and the song it's about stays the same
        assertEquals("1 (1000) (1001) (1002) (1003) (1004) (1005) (1006) (1007) (1008) (1009) 2 3", p.line)
        assertEquals(1, p.asks.last().start)
        assertTrue(p.asks.last().exclude.containsAll(listOf(1, 2, 3, 1000, 1004)))
        // the server has none left: what's there still plays, then the queue goes on
        p.at = p.rows.indexOfFirst { it.song == 1008 }
        val ask = p.look()!!
        assertEquals(emptyList<DjPut>(), p.book.take(ask, DjAnswer(emptyList(), 1, "no_more", "none"), p.rows, p.at))
        assertEquals(DjTodo(), p.book.look(p.rows, p.at, false))
        p.at++
        assertTrue(p.book.look(p.rows, p.at, false).done)
    }

    @Test
    fun whatYouPutNextComesBeforeTheArtistsSongs() {
        val p = DjParty(1, 2, 3)
        p.rows = p.rows.take(1) + DjRow("x", 50, next = true) + p.rows.drop(1)
        p.choose(ARTIST)
        assertEquals("1 50 (1000) (1001) (1002) (1003) (1004) 2 3", p.line)
    }

    @Test
    fun shuffledTheArtistsSongsAreNextAgain() {
        val p = DjParty(1, 2, 3)
        p.choose(ARTIST)
        p.rows = p.rows.take(1) + p.rows.drop(1).shuffled(Random(1))
        p.mixed = true
        p.settle()
        assertTrue(p.rows.subList(1, 6).all { it.pick })
        assertEquals(setOf(1, 2, 3), p.rows.filter { !it.pick }.map { it.song }.toSet())
    }

    @Test
    fun aServerWithNothingIsAskedOncePerSong() {
        val p = DjParty(1, 2, 3)
        p.book.choose(BRIDGE, p.rows, 0)
        val ask = p.look()
        assertNotNull(ask)
        assertNull("the same question again", p.look())
        assertEquals(emptyList<DjPut>(), p.book.take(ask!!, DjAnswer(emptyList(), 0, "no_next", ""), p.rows, 0))
        assertNull(p.look())
        p.at = 1
        assertNotNull(p.look())
    }

    @Test
    fun anAnswerThatComesLateOnlyFillsWhatStillFits() {
        val p = DjParty(1, 2, 3, 4, 5)
        p.book.choose(BRIDGE, p.rows, 0)
        val ask = p.look()!!
        val got = p.answer(ask)
        // it went on to the second, and the fourth was taken out
        p.at = 1
        p.rows = p.rows.filter { it.song != 4 }
        p.change(emptySet(), p.book.take(ask, got, p.rows, p.at))
        assertEquals("1 2 (1001) 3 5", p.line)
        // another queue altogether, and another mode
        val other = DjParty(7, 8)
        assertEquals(emptyList<DjPut>(), p.book.take(ask, got, other.rows, 0))
        p.book.choose(TWIN, p.rows, p.at)
        assertEquals(emptyList<DjPut>(), p.book.take(ask, got, p.rows, p.at))
    }

    @Test
    fun aSongThatsInTheQueueByNowIsntPutInTwice() {
        val p = DjParty(1, 2, 3)
        p.book.choose(TWIN, p.rows, 0)
        val ask = p.look()!!
        val twice = ArtistTopTrack(60, "t")
        p.rows = p.rows + DjRow("x", 50)
        val got = DjAnswer(listOf(DjPick(0, "twin", ArtistTopTrack(50, "t")), DjPick(1, "twin", twice), DjPick(1, "twin", twice)), 2, null, null)
        assertEquals(listOf(60), p.book.take(ask, got, p.rows, 0).map { it.pick.song.id })
    }

    @Test
    fun afterTheAppWasClosedItGoesOnWhereItWas() {
        val p = DjParty(1, 2, 3, 4, 5, 6)
        p.choose(BRIDGE)
        val before = p.line
        val (mode, start) = DjBook.read(DjBook.write(p.book.mode, p.book.start))!!
        assertEquals(BRIDGE.copy(about = ""), mode)
        assertNull(start)
        p.book.resume(mode, start, p.rows, p.at)
        p.asks.clear()
        p.settle()
        assertEquals("its songs stay", before, p.line)
        p.play(3)
        assertEquals(listOf(5, 6), p.asks.single().queue)
        val artist = DjBook.read(DjBook.write(ARTIST, 7))
        assertEquals(ARTIST to 7, artist)
        for (nothing in listOf(null, "", "bridge", "|||")) assertNull(DjBook.read(nothing))
        assertNull(DjBook.write(null, 3))
    }

    @Test
    fun whateverIsDoneToTheQueueItsOwnSongsAreAllThere() {
        var picked = 0
        for (seed in 0 until 600) {
            val random = Random(seed)
            var made = 100
            val p = DjParty(*IntArray(random.nextInt(1, 14)) { it + 1 })
            val own = p.rows.map { it.row }.toMutableSet()
            val yours = HashSet<String>()
            repeat(30) {
                when (random.nextInt(9)) {
                    0, 1 -> p.at = (p.at + 1).coerceAtMost(p.rows.lastIndex)
                    2 -> p.choose(listOf(BRIDGE, TWIN, ARTIST, null).random(random).also { if (p.rows[p.at].pick) yours += p.rows[p.at].row })
                    3 -> { // somebody moves a song
                        val from = (p.at + 1..p.rows.lastIndex).randomOrNull(random)
                        if (from != null) {
                            val row = p.rows[from]
                            p.book.moved(row.row)
                            if (row.pick) yours += row.row
                            p.rows = (p.rows - row).toMutableList().apply { add(random.nextInt(p.at + 1, size + 1), row) }
                        }
                    }
                    4 -> (p.at + 1..p.rows.lastIndex).randomOrNull(random)?.let { i -> own -= p.rows[i].row; yours -= p.rows[i].row; p.rows = p.rows - p.rows[i] }
                    5 -> p.rows = p.rows + DjRow("n$made", if (random.nextInt(4) == 0) null else made).also { own += it.row; made++ }
                    6 -> p.rows = p.rows.take(p.at + 1) + DjRow("n$made", made, next = true).also { own += it.row; made++ } + p.rows.drop(p.at + 1)
                    7 -> { p.rows = p.rows.take(p.at + 1) + p.rows.drop(p.at + 1).shuffled(random); p.mixed = !p.mixed }
                }
                p.settle()
                val there = p.rows.map { it.row }
                assertEquals("every row once", there.size, there.toSet().size)
                assertTrue("none of its own songs is lost", there.containsAll(own + yours))
                assertEquals("no song twice", p.songs.filterNotNull().size, p.songs.filterNotNull().toSet().size)
                val ahead = p.rows.drop(p.at + 1)
                picked += ahead.count { it.pick && it.row !in yours }
                if (p.book.mode == null) assertTrue("off, and none of its songs wait", ahead.none { it.pick && it.row !in yours })
                if (p.book.mode?.holds == false) (listOf(p.rows[p.at]) + ahead).zipWithNext().forEach { (a, b) ->
                    assertTrue("two of its songs in a row: ${p.line}", !(a.pick && b.pick) || a.row in yours || b.row in yours)
                }
            }
        }
        assertTrue("$picked picks", picked > 20_000)
    }
}
