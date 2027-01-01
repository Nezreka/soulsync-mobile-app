package net.ssync.player

/** one way the DJ picks songs. the names and what each does are the server's (core/player/dj.py) */
data class DjMode(
    val id: String,
    val name: String,
    val about: String,
    /** it stays with the song it was switched on with: its songs play first and the queue waits. the others go in between */
    val holds: Boolean,
)

/** a song of the DJ's, and which song of the question it goes after */
data class DjPick(val at: Int, val mode: String, val song: ArtistTopTrack)

data class DjAnswer(
    val picks: List<DjPick>,
    /** how many songs of the question had their turn, with or without one after them */
    val planned: Int,
    val reason: String?,
    val message: String?,
)

/** a song of the queue as the DJ looks at it */
data class DjRow(
    val row: String,
    /** its number in this library. null: a podcast, a friend's song, one that isn't here */
    val song: Int?,
    /** the DJ put it there */
    val pick: Boolean = false,
    /** "Play next" put it there: it stays in front */
    val next: Boolean = false,
)

/** what the server is asked. [rows] are the songs it plans for, [nexts] the song after each of them */
data class DjAsk(
    val mode: String,
    val queue: List<Int>,
    val last: Boolean = false,
    val start: Int? = null,
    val count: Int = 0,
    val recent: List<Int> = emptyList(),
    val exclude: List<Int> = emptyList(),
    val rows: List<String> = emptyList(),
    val nexts: List<String?> = emptyList(),
)

data class DjTodo(
    val out: Set<String> = emptySet(),
    val ask: DjAsk? = null,
    /** the last of its songs is on or gone, and there are no more */
    val done: Boolean = false,
)

/** a song on its way into the queue, as [row], right after the row [after] */
data class DjPut(val after: String, val row: String, val pick: DjPick)

/**
 * what the DJ does to a queue, whatever plays it: which songs to ask about,
 * where its songs go, and which of them go again. it only ever takes out songs
 * it put in itself and that haven't played. the queue is looked at after every
 * change ([look]), so it doesn't matter who made it: a song dragged somewhere
 * else, a shuffle or a radio that goes on all come down to the same few rules.
 */
class DjBook {
    /** [next]: the song it was picked for, besides the one before it */
    private class Gap(val next: String?, val picks: List<String>)

    private data class Asked(val now: String, val mode: String, val rows: List<String>, val nexts: List<String?>, val last: Boolean, val refused: Int)

    var mode: DjMode? = null
        private set

    /** the song a mode that holds on goes by */
    var start: Int? = null
        private set

    /** the server has nothing more for it. what it put in still plays */
    private var over = false

    /** by the queue's own songs: what was picked to go after each. one without a song had its turn too */
    private val gaps = HashMap<String, Gap>()
    /** the DJ's songs that are the person's now: moved by hand, or playing when something else was picked */
    private val kept = HashSet<String>()
    /** taken out by hand: they don't come again */
    private val refused = LinkedHashSet<Int>()
    /** sent away for others. there are none: they come back */
    private var swapped: Set<Int> = emptySet()
    /** ...and that's what just happened */
    var noOthers = false
        private set
    /** ...and the rows they were: one that's back was brought back */
    private val gone = HashSet<String>()
    /** the picks that were still to come when it last looked */
    private var coming: Map<String, Int> = emptyMap()
    private var asked: Asked? = null
    private var shuffled: Boolean? = null

    private fun mine(r: DjRow) = r.pick && r.row !in kept

    /** something else, or nothing at all: gives the rows that go */
    fun choose(new: DjMode?, rows: List<DjRow>, at: Int): Set<String> {
        val out = rows.drop(at + 1).filter(::mine).mapTo(LinkedHashSet()) { it.row }
        rows.getOrNull(at)?.let { if (it.pick) kept += it.row }
        mode = new
        start = rows.getOrNull(at)?.song?.takeIf { new?.holds == true }
        over = false
        shuffled = null
        swapped = emptySet()
        noOthers = false
        asked = null
        gaps.clear()
        coming = emptyMap()
        return out
    }

    /** the same again with other songs: the ones waiting go and don't come back. gives their rows */
    fun others(rows: List<DjRow>, at: Int): Set<String> {
        val out = rows.drop(at + 1).filter(::mine)
        swapped = out.mapNotNullTo(HashSet()) { it.song }
        noOthers = false
        refused += swapped
        over = false
        asked = null
        gaps.clear()
        coming = emptyMap()
        return out.mapTo(LinkedHashSet()) { it.row }
    }

    /** another queue: nothing of the one before counts */
    fun forget() {
        choose(null, emptyList(), 0)
        kept.clear()
        refused.clear()
        gone.clear()
    }

    /** the queue from the last time is back, with its picks in it */
    fun resume(was: DjMode, from: Int?, rows: List<DjRow>, at: Int) {
        forget()
        mode = was
        start = from
        if (was.holds) return
        val own = (at downTo 0).firstOrNull { !rows[it].pick } ?: return
        var i = own
        while (i < rows.size) {
            val picks = rows.drop(i + 1).takeWhile { it.pick }.map { it.row }
            if (picks.isNotEmpty()) gaps[rows[i].row] = Gap(rows.getOrNull(i + picks.size + 1)?.row, picks)
            i += picks.size + 1
        }
    }

    /** a person put it where it is now */
    fun moved(row: String) {
        kept += row
    }

    /** the queue as it is now, [at] the song playing: what to take out first, or else what to ask */
    fun look(rows: List<DjRow>, at: Int, mixed: Boolean): DjTodo {
        val m = mode ?: return DjTodo()
        val now = rows.getOrNull(at) ?: return DjTodo()
        val there = rows.mapTo(HashSet()) { it.row }
        for ((row, song) in coming) if (row !in there) {
            refused += song
            gone += row
        }
        val turned = shuffled != null && shuffled != mixed
        shuffled = mixed
        val ahead = rows.drop(at + 1)
        val out = when {
            !m.holds -> astray(rows, at, m)
            // shuffled, they'd be anywhere in the queue
            turned -> ahead.filter(::mine).mapTo(LinkedHashSet()) { it.row }
            else -> emptySet()
        }
        coming = ahead.filter { mine(it) && it.song != null && it.row !in out }.associate { it.row to it.song!! }
        if (out.isNotEmpty()) {
            asked = null
            return DjTodo(out)
        }
        if (over && ahead.none(::mine)) return DjTodo(done = true)
        val ask = (if (m.holds) more(rows, at, m) else between(rows, at, m)) ?: return DjTodo()
        // once for each song that plays, or it would ask a server that has nothing over and over
        val asking = Asked(now.row, ask.mode, ask.rows, ask.nexts, ask.last, refused.size)
        if (asking == asked) return DjTodo()
        asked = asking
        return DjTodo(ask = ask)
    }

    /** picks that don't stand where they were put: the song before them is another one, or the one they lead to is */
    private fun astray(rows: List<DjRow>, at: Int, m: DjMode): Set<String> {
        val own = (at downTo 0).map(rows::get).firstOrNull { !mine(it) }
        val line = listOfNotNull(own) + rows.drop(at + 1).filter { !mine(it) }
        if (m.id in PAIRS) line.forEachIndexed { i, r ->
            val next = gaps[r.row]?.next
            if (next != null && next != line.getOrNull(i + 1)?.row) gaps.remove(r.row)
        }
        val out = LinkedHashSet<String>()
        var before = own
        for (r in rows.drop(at + 1)) {
            when {
                !mine(r) -> before = r
                r.row in gaps[before?.row]?.picks.orEmpty() -> Unit
                // an undo put it somewhere else, as the queue had moved on: it's theirs now
                r.row in gone -> { kept += r.row; before = r }
                else -> out += r.row
            }
        }
        // the songs they were for get another
        gaps.values.removeAll { gap -> gap.picks.any(out::contains) }
        return out
    }

    /** the queue's own songs from the one playing on */
    private fun own(rows: List<DjRow>, at: Int) = rows.drop(at).filter { !mine(it) }

    private fun between(rows: List<DjRow>, at: Int, m: DjMode): DjAsk? {
        val own = own(rows, at)
        val first = own.indexOfFirst { it.song != null && it.row !in gaps }
        if (first < 0 || first > NEAR) return null
        val run = own.drop(first).takeWhile { it.song != null && it.row !in gaps }.take(AT_ONCE)
        // the one after them is only told, so that the last of them knows where it leads
        val after = own.getOrNull(first + run.size)
        val queue = (run + listOfNotNull(after)).mapNotNull { it.song }
        if (m.id == BRIDGE && queue.size < 2) return null
        val before = rows.take(rows.indexOfFirst { it.row == run.first().row }).asReversed().mapNotNull { it.song }
        return DjAsk(
            mode = m.id,
            queue = queue,
            last = after?.song == null,
            recent = before.distinct().take(MusicNextClient.MOST_RECENT),
            exclude = out(rows, at, queue),
            rows = run.map { it.row },
            nexts = run.indices.map { own.getOrNull(first + it + 1)?.row },
        )
    }

    private fun more(rows: List<DjRow>, at: Int, m: DjMode): DjAsk? {
        if (over || rows.drop(at + 1).count(::mine) >= HELD_AHEAD) return null
        val queue = listOfNotNull(rows[at].song)
        return DjAsk(
            mode = m.id,
            queue = queue,
            start = start ?: return null,
            count = HELD,
            recent = rows.take(at).asReversed().mapNotNull { it.song }.distinct().take(MusicNextClient.MOST_RECENT),
            exclude = out(rows, at, queue),
            rows = listOf(rows[at].row),
        )
    }

    /** what it isn't to pick: what's in the queue, the nearest first, and what was taken out */
    private fun out(rows: List<DjRow>, at: Int, queue: List<Int>): List<Int> =
        (refused.toList().asReversed().take(MusicNextClient.MOST_EXCLUDED / 2) +
            rows.withIndex().sortedBy { (i, _) -> kotlin.math.abs(i - at) }.mapNotNull { it.value.song })
            .distinct().filter { it !in queue }.take(MusicNextClient.MOST_EXCLUDED)

    /**
     * the answer to [ask], put into the queue as it is by now: a song that
     * played or went meanwhile gets nothing, nor one that leads somewhere else
     */
    fun take(ask: DjAsk, got: DjAnswer, rows: List<DjRow>, at: Int, name: () -> String = QueueRows::next): List<DjPut> {
        val m = mode?.takeIf { it.id == ask.mode } ?: return emptyList()
        // another queue by now
        if (at !in rows.indices || rows.none { it.row in ask.rows }) return emptyList()
        if (got.picks.isEmpty() && swapped.isNotEmpty()) {
            refused -= swapped
            swapped = emptySet()
            noOthers = true
            return emptyList()
        }
        swapped = emptySet()
        noOthers = false
        val there = rows.mapNotNullTo(HashSet()) { it.song }
        val fresh = got.picks.filter { there.add(it.song.id) }
        if (m.holds) {
            over = got.picks.isEmpty()
            val ahead = rows.drop(at + 1)
            var after = ahead.lastOrNull(::mine)?.row ?: (ahead.takeWhile { it.next }.lastOrNull() ?: rows[at]).row
            return fresh.map { pick -> DjPut(after, name(), pick).also { after = it.row } }
        }
        val own = own(rows, at)
        val put = ArrayList<DjPut>()
        for (n in 0 until minOf(got.planned, ask.rows.size)) {
            val row = ask.rows[n]
            val i = own.indexOfFirst { it.row == row }
            if (i < 0 || row in gaps || own.getOrNull(i + 1)?.row != ask.nexts[n]) continue
            var after = row
            val here = fresh.filter { it.at == n }.map { pick -> DjPut(after, name(), pick).also { after = it.row } }
            gaps[row] = Gap(ask.nexts[n], here.map { it.row })
            put += here
        }
        return put
    }

    companion object {
        /** songs it plans for at a time: what comes later can still change */
        const val AT_ONCE = 4
        /** it asks again once one this near has nothing planned */
        const val NEAR = 2
        /** songs of a mode that holds on, and how many are left when it's time for more */
        const val HELD = 5
        const val HELD_AHEAD = 2

        const val BRIDGE = "bridge"
        /** picked for the song after it too */
        private val PAIRS = setOf(BRIDGE, "double")

        /** what was on when the app closed, as one line. null: nothing */
        fun write(mode: DjMode?, start: Int?): String? = mode?.let { listOf(it.id, if (it.holds) "holds" else "", start ?: "", it.name).joinToString("|") }

        fun read(line: String?): Pair<DjMode, Int?>? {
            val parts = line?.split('|', limit = 4)?.takeIf { it.size == 4 && it[0].isNotEmpty() } ?: return null
            return DjMode(parts[0], parts[3], "", parts[1] == "holds") to parts[2].toIntOrNull()
        }
    }
}
