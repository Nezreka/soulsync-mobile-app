package net.ssync.player

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * the watched / unwatched marks this device made, either way. the server
 * forgets the place on both (watched starts over, unwatched starts over), so
 * nothing the app still holds may bring an old spot back: a page's cached
 * position, plex's offset on next up, a download's own place. PlayerApiClient
 * notes each mark the server took; the app listens and drops what it holds.
 *
 * a new position saved for the item ends its mark (it's being watched again).
 */
object WatchedMarks {
    /** one mark: [itemType] as sent (season, show, youtube_channel...), every id it named */
    data class Mark(val itemType: String, val ids: List<String>, val watched: Boolean) {
        /** does this mark reset [itemType]/[itemId] (an episode under a marked show, a video under its channel) */
        fun covers(itemType: String, itemId: String, parentId: String? = null): Boolean {
            if (itemType == this.itemType && itemId in ids) return true
            if (parentId.isNullOrBlank()) return false
            return when (this.itemType) {
                "show" -> itemType == "episode" && parentId in ids
                "youtube_channel" -> itemType == "youtube" && parentId in ids
                else -> false
            }
        }
    }

    /** the friend whose place these marks are made at, null at home */
    @Volatile
    var place: Int? = null
        private set

    /** somewhere else now: what was marked there means nothing here */
    fun moveTo(friendId: Int?) {
        place = friendId
        clear()
    }

    private val latest = ConcurrentHashMap<String, Boolean>()
    // when each mark and each later play happened, in order: a show's mark
    // stops wiping an episode once that episode is played again
    private val seq = java.util.concurrent.atomic.AtomicLong(0L)
    private val markedAt = ConcurrentHashMap<String, Long>()
    private val playedAt = ConcurrentHashMap<String, Long>()
    private val listeners = CopyOnWriteArrayList<(Mark) -> Unit>()

    private fun key(itemType: String, itemId: String) = "${itemType.trim().lowercase()}:$itemId"

    /** the server took a mark: one id, or [itemIds] when the call named many */
    fun note(itemType: String, itemId: String, itemIds: List<String>?, watched: Boolean, from: Int? = place) {
        // a mark on a friend's title, landing after you left: its number is something else here
        if (from != place) return
        val ids = (itemIds?.takeIf { it.isNotEmpty() } ?: listOf(itemId)).filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return
        val type = itemType.trim().lowercase()
        val at = seq.incrementAndGet()
        ids.forEach {
            latest[key(type, it)] = watched
            markedAt[key(type, it)] = at
        }
        val mark = Mark(type, ids, watched)
        listeners.forEach { runCatching { it(mark) } }
    }

    /** the last mark made here for this item, null when there was none */
    fun watched(itemType: String, itemId: String): Boolean? = latest[key(itemType, itemId)]

    /**
     * marked here (either way) since its last play: it starts at 0, whatever
     * position a page still holds. [groups] the show / season / channel it
     * sits in, as (type, id), for a mark made on the whole of it
     */
    fun startsOver(itemType: String, itemId: String?, groups: List<Pair<String, String>> = emptyList()): Boolean {
        if (itemId.isNullOrBlank()) return false
        if (markedAt.containsKey(key(itemType, itemId))) return true
        val played = playedAt[key(itemType, itemId)] ?: 0L
        return groups.any { (t, id) -> id.isNotBlank() && (markedAt[key(t, id)] ?: 0L) > played }
    }

    /** a new position was saved for it: the mark no longer wipes it */
    fun played(itemType: String, itemId: String) {
        val k = key(itemType, itemId)
        latest.remove(k)
        markedAt.remove(k)
        playedAt[k] = seq.incrementAndGet()
    }

    fun addListener(listener: (Mark) -> Unit) {
        if (listener !in listeners) listeners.add(listener)
    }

    fun removeListener(listener: (Mark) -> Unit) {
        listeners.remove(listener)
    }

    /** tests, and a profile switch: what one profile marked isn't the next one's */
    fun clear() {
        latest.clear()
        markedAt.clear()
        playedAt.clear()
    }
}
