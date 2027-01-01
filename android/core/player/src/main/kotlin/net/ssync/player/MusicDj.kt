package net.ssync.player

import android.content.SharedPreferences
import androidx.media3.common.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import okhttp3.Call

/** the DJ as the player's pages show it */
data class DjState(
    /** null: nothing is on */
    val mode: DjMode? = null,
    /** what there is to pick from. null: nobody asked the server yet, or it didn't say */
    val modes: List<DjMode>? = null,
    /** it's looking for songs */
    val busy: Boolean = false,
    /** how many of its songs are still to come */
    val ahead: Int = 0,
    /** why there's nothing from it just now */
    val line: String? = null,
    /** the server is from before the DJ */
    val old: Boolean = false,
)

/**
 * puts the DJ's songs into the queue: DjBook says what and where, the server
 * picks. in the service and not the page, so it goes on with the screen off.
 * it follows the queue it was switched on for: playing something else is the
 * end of it, as it is for a radio.
 */
class MusicDj internal constructor(
    private val http: Call.Factory,
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val homeBase: suspend () -> String?,
) {
    private val book = DjBook()
    private val asking = LastAsk(scope)
    /** counts the questions, so that an old one doesn't say the new one is done */
    private var turn = 0
    private var known: Set<String> = emptySet()
    /** what the server said when it had nothing */
    private var words: String? = null

    internal suspend fun follow() {
        MusicQueue.shot.collect {
            // the player is still telling the others about this change
            yield()
            see(MusicQueue.shot.value)
        }
    }

    private fun see(shot: QueueShot?) {
        // stopped, or the service goes: what's on the shelf can still come back
        if (shot == null) {
            known = emptySet()
            return end()
        }
        val coming = shot.items.drop(shot.now + 1).count { it.isPick() }
        if (coming != MusicQueue.dj.value.ahead) show { copy(ahead = coming) }
        val rows = shot.items.map(MusicQueue::rowOf)
        val another = rows.none(known::contains)
        known = rows.toHashSet()
        if (another) {
            end()
            if (MusicQueue.last?.isBack(rows) != true) remember() else back(shot)
        }
        look(shot)
    }

    private fun end() {
        asking.cancel()
        turn++
        book.forget()
        show { copy(mode = null, busy = false, line = null) }
    }

    /** the queue from the last time: on with it, when its songs are still in there */
    private fun back(shot: QueueShot) {
        val (mode, start) = DjBook.read(prefs.getString(PREF, null)) ?: return
        if (shot.items.drop(shot.now + 1).none { it.isPick() && (mode.holds || it.mediaMetadata.extras?.getString(QueueMarks.DJ_MODE) == mode.id) }) return remember()
        book.resume(mode, start, rowsOf(shot), shot.now)
        show { copy(mode = modes?.firstOrNull { it.id == mode.id } ?: mode) }
        offer()
    }

    /** the queue rested since the app was closed and plays again */
    internal fun woke() {
        MusicQueue.shot.value?.let(::look)
    }

    private fun look(shot: QueueShot) {
        if (book.mode == null || MusicQueue.resting) return
        val todo = book.look(rowsOf(shot), shot.now, shot.shuffled)
        // the queue tells when they're out, and then it looks again
        if (todo.out.isNotEmpty()) MusicQueue.editor?.picks(todo.out, emptyList())
        else if (todo.done) off(words ?: NO_MORE)
        else todo.ask?.let { ask(it, shot.items[shot.now]) }
    }

    private fun ask(ask: DjAsk, now: MediaItem) {
        val mine = ++turn
        show { copy(busy = true, line = null) }
        asking.ask {
            val base = SongPlaysClient.baseOf(now.localConfiguration?.uri?.toString().orEmpty()) ?: homeBase()
            val got = if (base == null) Reply.Unreachable else MusicNextClient(base, http).dj(ask)
            if (turn != mine) return@ask
            show { copy(busy = false) }
            when (got) {
                is Reply.Ok -> put(ask, got.data, now, base.orEmpty())
                is Reply.Refused -> if (got.code == 404 || got.code == 403) off(refusal(got.code), old = got.code == 404) else show { copy(line = refusal(got.code)) }
                // it asks again with the next song
                Reply.Unreachable -> show { copy(line = AWAY) }
            }
        }
    }

    private fun put(ask: DjAsk, got: DjAnswer, now: MediaItem, base: String) {
        val shot = MusicQueue.shot.value ?: return
        val same = book.noOthers
        val puts = book.take(ask, got, rowsOf(shot), shot.now)
        words = got.message.takeIf { got.picks.isEmpty() }
        show { copy(line = words ?: NO_OTHERS.takeIf { same }) }
        // nothing to put in: on to the songs after these
        if (puts.isEmpty()) return look(shot)
        val from = now.mediaMetadata.extras
        MusicQueue.editor?.picks(
            emptySet(),
            puts.map { p ->
                val t = p.pick.song
                Triple(
                    p.after, p.row,
                    songItem(base, t.id, t.title, t.artist, t.albumId) {
                        putString(QueueMarks.ROW, p.row)
                        putString(QueueMarks.ADDED, QueueMarks.DJ)
                        putString(QueueMarks.DJ_MODE, ask.mode)
                        putString(QueueMarks.DJ_WAY, p.pick.mode.ifEmpty { ask.mode })
                        // from a playlist whose plays don't count, these don't either
                        from?.getInt(QueueMarks.PLAYLIST, 0)?.takeIf { it > 0 }?.let { putInt(QueueMarks.PLAYLIST, it) }
                        from?.getString(QueueMarks.MIX)?.let { putString(QueueMarks.MIX, it) }
                    },
                )
            },
        )
    }

    /** what's picked on the page. null: off. its songs that haven't played go out of the queue */
    fun choose(mode: DjMode?) = change(mode) { rows, at -> book.choose(mode, rows, at) }

    /** the same, with other songs */
    fun others() = change(book.mode) { rows, at -> book.others(rows, at) }

    private fun change(mode: DjMode?, how: (List<DjRow>, Int) -> Set<String>) {
        val shot = MusicQueue.shot.value
        asking.cancel()
        turn++
        if (shot == null) return end()
        val rows = rowsOf(shot)
        val cant = mode != null && (if (mode.holds) rows[shot.now].song == null else rows.drop(shot.now).none { it.song != null })
        val out = if (cant) book.choose(null, rows, shot.now) else how(rows, shot.now)
        show { copy(mode = book.mode, busy = false, line = NEEDS_A_SONG.takeIf { cant }) }
        remember()
        if (out.isEmpty() || MusicQueue.editor?.picks(out, emptyList()) != true) look(shot)
    }

    /** it's done here: the queue goes on as it is */
    private fun off(line: String, old: Boolean = false) {
        val shot = MusicQueue.shot.value
        val out = if (shot == null) emptySet() else book.choose(null, rowsOf(shot), shot.now)
        show { copy(mode = null, busy = false, line = line, old = old) }
        remember()
        if (out.isNotEmpty()) MusicQueue.editor?.picks(out, emptyList())
    }

    internal fun moved(row: String) = book.moved(row)

    /** what was next is gone, its songs too: it would only fill up again */
    internal fun cleared() {
        end()
        remember()
    }

    /** the page wants to show what there is */
    fun offer() {
        if (MusicQueue.dj.value.modes != null) return
        scope.launch {
            val base = homeBase()
            when (val got = if (base == null) Reply.Unreachable else MusicNextClient(base, http).djModes()) {
                is Reply.Ok -> show { copy(modes = got.data, old = false, mode = got.data.firstOrNull { it.id == mode?.id } ?: mode) }
                is Reply.Refused -> show { copy(old = got.code == 404, line = refusal(got.code)) }
                Reply.Unreachable -> show { copy(line = AWAY) }
            }
        }
    }

    private fun remember() = prefs.edit().putString(PREF, DjBook.write(book.mode, book.start)).apply()

    private fun show(how: DjState.() -> DjState) = MusicQueue.djShows(MusicQueue.dj.value.how())

    private fun rowsOf(shot: QueueShot) = shot.items.map { item ->
        val marks = item.mediaMetadata.extras
        DjRow(
            row = MusicQueue.rowOf(item),
            song = libraryNumber(item).takeIf { marks?.getBoolean(QueueMarks.CLOSED) != true && marks?.containsKey(QueueMarks.ROOM) != true },
            pick = item.isPick(),
            next = marks?.getBoolean(QueueMarks.NEXT) == true,
        )
    }

    internal companion object {
        const val PREF = "music_dj"
        const val NEEDS_A_SONG = "The DJ needs a song from your library."
        const val AWAY = "Couldn't reach your server. It tries again with the next song."
        const val NO_OTHERS = "There are no others that fit, so the same ones stay."
        const val NO_MORE = "The DJ has nothing more to play here."

        fun refusal(code: Int) = when (code) {
            404 -> "Your SoulSync server doesn't know the DJ yet. Update it to use this."
            403 -> "This profile can't use the DJ."
            else -> "The DJ couldn't pick a song."
        }
    }
}
