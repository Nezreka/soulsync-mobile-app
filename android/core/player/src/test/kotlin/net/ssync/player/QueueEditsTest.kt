package net.ssync.player

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** a song as the player holds it: its row, its number, and whether the service put it there */
private data class Song(val row: String, val id: Int, val own: Boolean = false)

/**
 * a player that keeps its list the way ExoPlayer does: the shuffle order is the
 * real one, a move leaves it as it is, a swap puts the new ones in and then
 * takes the old ones out, and the song playing is a place in the list
 */
private class FakePlayer(songs: List<Song>, at: Int = 0, var shuffled: Boolean = false, random: Random = Random(1)) : QueueDeck<Song> {
    val list = songs.toMutableList()
    var index = at
    var turns = QueueOrder.startingWith(at, songs.size, random)
    var cleared: Set<String>? = null
    var moved: String? = null
    var steps = 0
    private var inside = false

    val now: Song get() = list[index]
    val order: List<Song> get() = if (shuffled) turns.places.map { list[it] } else list.toList()
    val rows: List<String> get() = order.map { it.row }
    val ahead: List<String> get() = rows.drop(rows.indexOf(now.row) + 1)

    override fun look(): PlayQueue? =
        if (list.isEmpty()) null else PlayQueue(list.map { it.row }, rows, now.row, shuffled)

    override fun item(row: String): Song? = list.firstOrNull { it.row == row }

    private fun step() {
        assertTrue("the steps of an edit belong together", inside)
        steps++
    }

    override fun remove(from: Int, to: Int) {
        step()
        take(from, to)
    }

    fun take(from: Int, to: Int) {
        assertTrue("nothing to take out", from < to && to <= list.size)
        assertFalse("the song playing was taken out", index in from until to)
        list.subList(from, to).clear()
        turns = turns.cloneAndRemove(from, to) as QueueOrder
        if (index >= to) index -= to - from
    }

    override fun move(from: Int, to: Int) {
        step()
        assertFalse("the song playing was moved", index == from)
        val playing = now
        list.add(to, list.removeAt(from))
        index = list.indexOf(playing)
    }

    override fun put(at: Int, items: List<Song>) {
        step()
        add(at, items)
    }

    fun add(at: Int, items: List<Song>) {
        list.addAll(at, items)
        turns = turns.cloneAndInsert(at, items.size) as QueueOrder
        if (index >= at) index += items.size
    }

    override fun swap(from: Int, to: Int, items: List<Song>) {
        step()
        add(to, items)
        take(from, to)
    }

    override fun order(places: List<Int>) {
        step()
        assertEquals("a place for every song, once", list.indices.toList(), places.sorted())
        turns = QueueOrder(places, Random(2))
    }

    override fun together(steps: () -> Unit) {
        inside = true
        steps()
        inside = false
    }

    override fun cleared(rows: Set<String>) {
        cleared = rows
    }

    override fun moved(row: String) {
        moved = row
    }

    fun skip() {
        val at = turns.takeIf { shuffled }?.getNextIndex(index) ?: (index + 1)
        if (at in list.indices) index = at
    }
}

private fun songs(vararg ids: Int) = ids.map { Song("r$it", it) }
private fun editorOf(player: FakePlayer) = QueueEditor(player, song = { s -> s.id.takeIf { it < 900 } }, ownPick = { it.own })

/** the queue on Now Playing: what each change does, and that none of them breaks it */
class QueueEditsTest {
    private fun rows(vararg ids: Int) = ids.map { "r$it" }

    @Test
    fun playNextPlaysNextWhereverTheSongIs() {
        val p = FakePlayer(songs(1, 2, 3, 4, 5), at = 1)
        val e = editorOf(p)
        assertTrue(e.next("r5"))
        assertEquals(rows(1, 2, 5, 3, 4), p.rows)
        // one that played already plays again
        assertTrue(e.next("r1"))
        assertEquals(rows(2, 1, 5, 3, 4), p.rows)
        assertEquals("r2", p.now.row)
        // it is next already, or it's the one playing: nothing to do
        assertFalse(e.next("r1"))
        assertFalse(e.next("r2"))
    }

    @Test
    fun aRowGoesWhereItsDropped() {
        val p = FakePlayer(songs(1, 2, 3, 4, 5))
        val e = editorOf(p)
        assertTrue(e.after("r2", "r4"))
        assertEquals(rows(1, 3, 4, 2, 5), p.rows)
        assertTrue(e.after("r5", "r3"))
        assertEquals(rows(1, 3, 5, 4, 2), p.rows)
        // above the one playing there's no place
        assertTrue(e.after("r2", null))
        assertEquals(rows(1, 2, 3, 5, 4), p.rows)
        p.skip()
        assertTrue(e.after("r4", "r1"))
        assertEquals(rows(1, 2, 4, 3, 5), p.rows)
        assertFalse(e.after("r2", "r5"))
        assertFalse(e.after("nobody", "r5"))
    }

    @Test
    fun upAndDownGoOneStepAndStopAtTheEnds() {
        val p = FakePlayer(songs(1, 2, 3, 4))
        val e = editorOf(p)
        assertTrue(e.up("r4"))
        assertEquals(rows(1, 2, 4, 3), p.rows)
        assertTrue(e.up("r4"))
        assertEquals(rows(1, 4, 2, 3), p.rows)
        assertFalse(e.up("r4"))
        assertTrue(e.down("r4"))
        assertEquals(rows(1, 2, 4, 3), p.rows)
        assertFalse(e.down("r3"))
        assertFalse(e.up("r1"))
        assertFalse(e.down("r1"))
    }

    @Test
    fun removeAndClearLeaveTheOnePlayingAndWhatPlayed() {
        val p = FakePlayer(songs(1, 2, 3, 4, 5), at = 1)
        val e = editorOf(p)
        assertFalse(e.remove("r2"))
        assertTrue(e.remove("r4"))
        assertEquals(rows(1, 2, 3, 5), p.rows)
        assertNull(p.cleared)
        assertTrue(e.clear())
        assertEquals(rows(1, 2), p.rows)
        assertEquals("r2", p.now.row)
        assertEquals(rows(1, 2).toSet(), p.cleared)
        assertFalse(e.clear())
    }

    @Test
    fun shuffledAMoveChangesWhatPlaysAndNotTheQueuesOwnOrder() {
        val p = FakePlayer(songs(1, 2, 3, 4, 5, 6), at = 2, shuffled = true)
        val e = editorOf(p)
        val last = p.rows.last()
        val own = p.list.toList()
        assertTrue(e.next(last))
        assertEquals("r3", p.now.row)
        assertEquals(last, p.ahead.first())
        assertEquals(own, p.list)
        // shuffle off: back in its own order at the same song
        p.shuffled = false
        assertEquals(own.map { it.row }, p.rows)
        assertEquals(listOf("r4", "r5", "r6"), p.ahead)
    }

    @Test
    fun aSongPutNextWhileTheQueueMovedOnStillPlaysNext() {
        // it was put behind song 1, and song 2 had just started
        val q = PlayQueue(rows(1, 9, 2, 3), now = "r2")
        assertEquals(rows(1, 2, 9, 3), QueueEdits.lead(q, rows(9))!!.order)
        // two of them keep their order; there already: nothing to do
        val two = PlayQueue(rows(1, 8, 9, 2, 3), now = "r2")
        assertEquals(rows(1, 2, 8, 9, 3), QueueEdits.lead(two, rows(8, 9))!!.order)
        assertNull(QueueEdits.lead(PlayQueue(rows(1, 9, 2), now = "r1"), rows(9)))
        // shuffled it went on the end of the list: it plays next, the list stays
        val mixed = PlayQueue(rows(1, 2, 3, 9), order = rows(3, 1, 2, 9), now = "r3", shuffled = true)
        val got = QueueEdits.lead(mixed, rows(9))!!
        assertEquals(rows(3, 9, 1, 2), got.order)
        assertEquals(mixed.list, got.list)
    }

    // ── order by sound, by the web player's rules ──

    private fun sorted(p: FakePlayer, answer: List<Int>, meanwhile: () -> Unit = {}): Boolean {
        val e = editorOf(p)
        val ask = e.soundAsk()!!
        meanwhile()
        return e.arrange(ask, answer)
    }

    @Test
    fun orderBySoundAsksForTheSongsToCome() {
        val p = FakePlayer(songs(1, 2, 3, 950, 4), at = 1)
        assertEquals(SoundAsk(2, rows(3, 950, 4).toSet(), listOf(2, 3, 4)), editorOf(p).soundAsk())
        // one song to come has no order
        assertNull(editorOf(FakePlayer(songs(1, 2))).soundAsk())
        assertNull(editorOf(FakePlayer(songs(1, 2, 950))).soundAsk())
        // the one playing isn't in the library: the others still have an order
        assertEquals(listOf(2, 3), editorOf(FakePlayer(songs(950, 2, 3))).soundAsk()!!.songs)
        assertEquals(200, editorOf(FakePlayer((1..400).map { Song("r$it", it) })).soundAsk()!!.songs.size)
    }

    @Test
    fun theSongsToComeTakeTheOrderAndTheRestGoAfter() {
        val p = FakePlayer(songs(1, 2, 3, 950, 4, 5), at = 1)
        assertTrue(sorted(p, listOf(2, 5, 3, 4)))
        assertEquals(rows(1, 2, 5, 3, 4, 950), p.rows)
        // a song the server left out goes after
        val less = FakePlayer(songs(1, 2, 3, 4))
        assertTrue(sorted(less, listOf(1, 4, 2)))
        assertEquals(rows(1, 4, 2, 3), less.rows)
        // no order worth the name
        assertFalse(sorted(FakePlayer(songs(1, 2, 3)), listOf(1)))
    }

    @Test
    fun aSongPutNextWhileItWasAskedStaysNext() {
        val p = FakePlayer(songs(1, 2, 3, 4))
        assertTrue(sorted(p, listOf(1, 4, 3, 2)) { p.add(1, songs(8)) })
        assertEquals(rows(1, 8, 4, 3, 2), p.rows)
        // one put on the end goes after, and one that played since isn't back
        val on = FakePlayer(songs(1, 2, 3, 4, 5))
        assertTrue(sorted(on, listOf(1, 5, 4, 2, 3)) { on.add(5, songs(9)); on.skip() })
        assertEquals(rows(1, 2, 5, 4, 3, 9), on.rows)
    }

    @Test
    fun aSongQueuedTwiceKeepsBothRows() {
        val p = FakePlayer(listOf(Song("a", 1), Song("b", 2), Song("c", 3), Song("d", 2), Song("e", 1)))
        assertTrue(sorted(p, listOf(1, 3, 2)))
        assertEquals(listOf("a", "c", "b", "d", "e"), p.rows)
    }

    @Test
    fun anotherQueueAltogetherIsLeftAlone() {
        val p = FakePlayer(songs(1, 2, 3))
        assertFalse(
            sorted(p, listOf(1, 3, 2)) {
                p.list.clear()
                p.list += songs(1, 2, 3).map { it.copy(row = "new" + it.row) }
            },
        )
        assertEquals(listOf("newr1", "newr2", "newr3"), p.rows)
    }

    // ── undo ──

    @Test
    fun undoPutsAnEditBackOnce() {
        val p = FakePlayer(songs(1, 2, 3, 4))
        val e = editorOf(p)
        assertFalse(e.undo())
        e.clear()
        assertTrue(e.undo())
        assertEquals(rows(1, 2, 3, 4), p.rows)
        assertFalse(e.undo())
    }

    @Test
    fun undoKeepsWhatHappenedSince() {
        // the next song plays already, and one was put on the end: both stay
        val p = FakePlayer(songs(1, 2, 3, 4, 5))
        val e = editorOf(p)
        val ask = e.soundAsk()!!
        e.arrange(ask, listOf(1, 5, 4, 3, 2))
        p.skip()
        p.add(5, songs(9))
        assertTrue(e.undo())
        assertEquals("r5", p.now.row)
        assertEquals(rows(1, 5, 2, 3, 4, 9), p.rows)
        // songs the service put there when it was cleared come after the ones that are back
        val c = FakePlayer(songs(1, 2, 3))
        val ce = editorOf(c)
        ce.clear()
        c.add(1, listOf(Song("own1", 70, own = true), Song("own2", 71, own = true)))
        c.add(1, songs(8))
        assertTrue(ce.undo())
        assertEquals(listOf("r1", "r8", "r2", "r3", "own1", "own2"), c.rows)
        // one the service took out itself (nobody has it) stays out
        val m = FakePlayer(songs(1, 2, 3, 4))
        val me = editorOf(m)
        me.remove("r2")
        m.take(1, 2)
        assertTrue(me.undo())
        assertEquals(rows(1, 2, 4), m.rows)
    }

    @Test
    fun undoOfAPlayedSongPutNextPutsItBackWhereItPlayed() {
        val p = FakePlayer(songs(1, 2, 3, 4), at = 2)
        val e = editorOf(p)
        e.next("r1")
        assertEquals(rows(2, 3, 1, 4), p.rows)
        assertTrue(e.undo())
        assertEquals(rows(1, 2, 3, 4), p.rows)
        // it played by then: it stays where it was heard
        e.next("r1")
        p.skip()
        assertFalse(e.undo())
        assertEquals(rows(2, 3, 1, 4), p.rows)
        assertEquals("r1", p.now.row)
    }

    @Test
    fun undoLeavesAnotherQueueAlone() {
        val p = FakePlayer(songs(1, 2, 3))
        val e = editorOf(p)
        e.clear()
        p.list.clear()
        p.list += songs(7, 8)
        assertFalse(e.undo())
        assertEquals(rows(7, 8), p.rows)
        // shuffled since: the order it had is gone
        val s = FakePlayer(songs(1, 2, 3, 4))
        val se = editorOf(s)
        se.next("r4")
        s.shuffled = true
        assertFalse(se.undo())
    }

    // ── the DJ's songs ──

    @Test
    fun aPickGoesRightAfterItsSongInTheListAndInAShuffle() {
        for (shuffled in listOf(false, true)) {
            val p = FakePlayer(songs(1, 2, 3, 4, 5), at = 1, shuffled = shuffled)
            val before = p.rows
            val e = editorOf(p)
            assertTrue(e.picks(emptySet(), listOf(Triple("r2", "p1", Song("p1", 91)), Triple("p1", "p2", Song("p2", 92)), Triple("r4", "p3", Song("p3", 93)))))
            assertEquals(before.flatMap { r -> listOf(r) + when (r) { "r2" -> listOf("p1", "p2"); "r4" -> listOf("p3"); else -> emptyList() } }, p.rows)
            assertEquals(Song("p3", 93), p.item("p3"))
            assertEquals("r2", p.now.row)
            // out again, and it's as it was
            assertTrue(e.picks(setOf("p1", "p2", "p3"), emptyList()))
            assertEquals(before, p.rows)
            assertFalse("nothing to take out", e.picks(setOf("p1"), emptyList()))
            assertFalse("its song is gone", e.picks(emptySet(), listOf(Triple("gone", "p4", Song("p4", 94)))))
        }
    }

    @Test
    fun undoIsStillTheLastThingSomebodyDid() {
        val p = FakePlayer(songs(1, 2, 3, 4), at = 0)
        val e = editorOf(p)
        assertTrue(e.remove("r3"))
        assertEquals("a row somebody moved is theirs", null, p.moved)
        assertTrue(e.picks(emptySet(), listOf(Triple("r1", "p1", Song("p1", 91)))))
        assertTrue(e.undo())
        assertEquals(listOf("r1", "r2", "r3", "r4"), p.rows.filter { it != "p1" })
        assertTrue("p1" in p.rows)
        assertTrue(e.after("p1", "r4"))
        assertEquals("p1", p.moved)
        assertEquals(listOf("r1", "r2", "r3", "r4", "p1"), p.rows)
    }

    // ── nothing is ever lost or doubled, and the song playing plays on ──

    private fun anyEdit(e: QueueEditor<Song>, p: FakePlayer, random: Random): Set<String>? {
        val row = p.rows.random(random)
        val gone = when (random.nextInt(8)) {
            0 -> return if (e.next(row)) emptySet() else null
            1 -> return if (e.up(row)) emptySet() else null
            2 -> return if (e.down(row)) emptySet() else null
            3, 4 -> return if (e.after(row, p.rows.random(random))) emptySet() else null
            5 -> {
                val ask = e.soundAsk() ?: return null
                // some left out, some that aren't there
                val answer = (ask.songs + (200..203)).shuffled(random).drop(random.nextInt(3))
                return if (e.arrange(ask, answer)) emptySet() else null
            }
            6 -> if (random.nextInt(6) == 0) p.ahead.toSet().takeIf { e.clear() } else null
            else -> setOf(row).takeIf { e.remove(row) }
        }
        return gone
    }

    private fun check(p: FakePlayer, want: Set<String>, playing: Song, was: Map<String, Song>) {
        assertEquals("every row once", p.rows.size, p.rows.toSet().size)
        assertEquals("the same rows", want, p.rows.toSet())
        assertEquals("the song playing", playing, p.now)
        p.list.forEach { assertEquals("each row its own song", was[it.row], it) }
    }

    @Test
    fun noEditLosesOrDoublesASongOrChangesTheOnePlaying() {
        var edits = 0
        for (seed in 0 until 400) for (shuffled in listOf(false, true)) {
            val random = Random(seed)
            // some songs are in it twice, some aren't in the library
            var made = 0
            fun song(own: Boolean = false) = Song("s${made++}", if (random.nextInt(10) == 0) 950 else random.nextInt(1, 30), own)
            val start = List(random.nextInt(1, 25)) { song() }
            val p = FakePlayer(start, at = random.nextInt(start.size), shuffled = shuffled, random = random)
            val e = editorOf(p)
            val all = start.associateBy { it.row }.toMutableMap()
            var there = start.map { it.row }.toSet()
            repeat(40) {
                val before = p.look()!!
                val playing = p.now
                val gone = anyEdit(e, p, random)
                if (gone != null) edits++
                there = there - gone.orEmpty()
                check(p, there, playing, all)
                if (gone == null) assertEquals("no edit, no change", before, p.look())
                // straight back is exactly how it was
                if (gone != null && random.nextBoolean()) {
                    assertTrue(e.undo())
                    assertEquals(before, p.look())
                    there = there + gone
                    check(p, there, playing, all)
                }
                // meanwhile the queue goes on: a skip, songs on the end, one put next, old ones let go
                when (random.nextInt(6)) {
                    0 -> p.skip()
                    1 -> List(random.nextInt(1, 4)) { song(own = random.nextBoolean()) }.let { new ->
                        val last = p.rows.last()
                        p.add(p.list.size, new)
                        assertEquals("songs on the end play last", listOf(last) + new.map { it.row }, p.rows.takeLast(new.size + 1))
                        all += new.associateBy { it.row }
                        there = there + new.map { it.row }
                    }
                    2 -> song().let { new ->
                        p.add(p.index + 1, listOf(new))
                        all[new.row] = new
                        there = there + new.row
                    }
                    3 -> if (!p.shuffled && p.index > 2) {
                        there = there - p.list.take(2).map { it.row }.toSet()
                        p.take(0, 2)
                    }
                }
                check(p, there, p.now, all)
            }
        }
        assertTrue("$edits edits", edits > 10_000)
    }

    @Test
    fun aLateUndoLosesAndDoublesNothingEither() {
        var undone = 0
        for (seed in 0 until 1500) for (shuffled in listOf(false, true)) {
            val random = Random(seed)
            val start = List(random.nextInt(2, 14)) { Song("s$it", it + 1) }
            val p = FakePlayer(start, at = random.nextInt(start.size), shuffled = shuffled, random = random)
            val e = editorOf(p)
            val before = p.rows.toSet()
            val gone = anyEdit(e, p, random) ?: continue
            var there = before - gone
            val all = start.associateBy { it.row }.toMutableMap()
            repeat(random.nextInt(1, 5)) { n ->
                val new = Song("n$n", 100 + n, own = random.nextBoolean())
                when (random.nextInt(4)) {
                    0 -> p.skip()
                    1 -> { p.add(p.list.size, listOf(new)); all[new.row] = new; there = there + new.row }
                    2 -> { p.add(p.index + 1, listOf(new)); all[new.row] = new; there = there + new.row }
                    else -> p.list.indices.filter { it != p.index }.randomOrNull(random)?.let { at ->
                        there = there - p.list[at].row
                        p.take(at, at + 1)
                    }
                }
            }
            val heard = p.rows.take(p.rows.indexOf(p.now.row) + 1)
            val playing = p.now
            if (e.undo()) {
                undone++
                check(p, there + gone, playing, all)
                // what was heard stays heard: nothing still to come went above the song playing
                val above = p.rows.take(p.rows.indexOf(playing.row) + 1)
                assertEquals(heard, above.filter { it in heard })
                assertTrue((above - heard.toSet()).all { it in start.map(Song::row) })
            } else {
                check(p, there, playing, all)
            }
        }
        assertTrue("$undone undone", undone > 1_000)
    }

    @Test
    fun aBigShuffledQueueIsClearedInAFewSteps() {
        val p = FakePlayer(List(500) { Song("s$it", it + 1) }, at = 250, shuffled = true)
        repeat(200) { p.skip() }
        val e = editorOf(p)
        val before = p.look()
        assertTrue(e.clear())
        assertTrue("${p.steps} steps", p.steps <= 3)
        assertEquals(201, p.rows.size)
        assertTrue(e.undo())
        assertEquals(before, p.look())
        assertTrue("${p.steps} steps", p.steps <= 6)
    }

    @Test
    fun rowsAreNeverTheSame() {
        assertEquals(1_000, List(1_000) { QueueRows.next() }.toSet().size)
        assertNotNull(QueueRows.next())
    }
}

/** the order a shuffled queue plays in */
class QueueOrderTest {
    private fun walk(o: QueueOrder): List<Int> = generateSequence(o.firstIndex.takeIf { it >= 0 }) { i -> o.getNextIndex(i).takeIf { it >= 0 } }.toList()

    @Test
    fun aNewQueueStartsWithItsFirstSongAndPlaysThemAll() {
        val o = QueueOrder(emptyList(), Random(3)).cloneAndInsert(0, 30) as QueueOrder
        assertEquals(0, o.firstIndex)
        assertEquals((0 until 30).toList(), walk(o).sorted())
        assertTrue("shuffled", walk(o) != (0 until 30).toList())
        // back the same way
        assertEquals(walk(o).reversed(), generateSequence(o.lastIndex) { i -> o.getPreviousIndex(i).takeIf { it >= 0 } }.toList())
        // shuffle turned on at a song: that one, then all the others
        val on = QueueOrder.startingWith(4, 9, Random(3))
        assertEquals(4, on.firstIndex)
        assertEquals((0 until 9).toList(), walk(on).sorted())
        assertEquals(-1, QueueOrder(emptyList()).firstIndex)
        assertEquals(-1, QueueOrder(emptyList()).lastIndex)
    }

    @Test
    fun songsPutOnTheEndPlayLastAndOneInBetweenRightAfterItsNeighbour() {
        val o = QueueOrder(listOf(2, 0, 3, 1))
        assertEquals(listOf(2, 0, 3, 1, 4, 5), walk(o.cloneAndInsert(4, 2) as QueueOrder))
        // behind song 2 of the list
        assertEquals(listOf(2, 3, 0, 4, 1), walk(o.cloneAndInsert(3, 1) as QueueOrder))
        assertEquals(listOf(0, 3, 1, 4, 2), walk(o.cloneAndInsert(0, 1) as QueueOrder))
    }

    @Test
    fun songsTakenOutLeaveTheOthersInTheirOrder() {
        val o = QueueOrder(listOf(2, 4, 0, 3, 1))
        assertEquals(listOf(2, 0, 1), walk(o.cloneAndRemove(1, 3) as QueueOrder))
        assertEquals(5, o.length)
        assertEquals(0, o.cloneAndClear().length)
    }
}
