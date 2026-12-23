package net.ssync.player

import java.util.concurrent.Executor

/**
 * hands the newest of what it's given to [work] on [thread], never on the
 * caller's. what comes in while that is still busy is folded into one
 * ([merge]), so a slow disk isn't handed a pile of old news.
 */
internal class LatestOnly<T : Any>(
    private val thread: Executor,
    private val merge: (before: T, now: T) -> T,
    private val work: (T) -> Unit,
) {
    private var waiting: T? = null

    fun put(now: T) {
        val alone = synchronized(this) {
            val before = waiting
            waiting = if (before == null) now else merge(before, now)
            before == null
        }
        if (!alone) return
        thread.execute {
            val next = synchronized(this) { waiting.also { waiting = null } }
            if (next != null) runCatching { work(next) }
        }
    }
}

/** what the now playing widget shows. [art] null: the cover isn't there yet, or didn't change */
internal data class WidgetSong<A : Any>(
    val key: String?,
    val title: String?,
    val subtitle: String?,
    val playing: Boolean,
    val art: A?,
) {
    /** in place of [before], which wasn't saved yet: the same item keeps its cover */
    fun after(before: WidgetSong<A>): WidgetSong<A> =
        if (art == null && key != null && key == before.key) copy(art = before.art) else this
}
