package net.ssync.app.player

import net.ssync.network.VisitPaths

/** the music queue on its way to a cast device */
internal object MusicCast {
    /**
     * the most songs sent at once: about three hours. each is a request of its
     * own, and what a song is played with there is good for six
     */
    const val MOST_SENT = 50

    /** a cast device can't reach a friend's place, or look for a song that isn't in the library */
    fun reaches(item: ActivePlayable): Boolean = item.inLibrary && VisitPaths.friendId(item.streamUrl) == null

    /** what goes along with the song playing: the ones after it, in the order they play */
    fun rest(queue: List<ActivePlayable>, current: ActivePlayable): List<ActivePlayable> =
        QueueText.after(queue, current).filter(::reaches)

    /** how many follow the first right away (it goes with the song itself) */
    fun more(isVideo: Boolean): Int = if (isVideo) 6 else MOST_SENT - 2

    fun key(item: ActivePlayable): String = "${item.itemType}:${item.itemId}"

    /** the song the device plays now, from [current] on. a song queued twice: the nearer one */
    fun playing(queue: List<ActivePlayable>, current: ActivePlayable, key: String?): ActivePlayable? {
        if (key == null || key == key(current)) return null
        return QueueText.after(queue, current).firstOrNull { key(it) == key }
    }

    /** the one after the song the device plays; nothing when it isn't one of these */
    fun next(queue: List<ActivePlayable>, current: ActivePlayable, key: String?): ActivePlayable? {
        val on = if (key == key(current)) current else playing(queue, current, key) ?: return null
        return rest(queue, on).firstOrNull()
    }
}
