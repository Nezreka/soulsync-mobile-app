package net.ssync.app.player.city

/**
 * the cast's pictures, kept by last use under a byte [budget]. anything asked
 * for within [keepNs] is on the screen, so it stays even over the budget: the
 * next frame needs it again, and letting it go only loads it once more. the
 * railway's scene is bigger than the budget was, and the sky (drawn first, so
 * the oldest use) went out and came back frame after frame
 */
class SpriteShelf<T : Any>(
    private val budget: Long,
    private val keepNs: Long = KEEP_NS,
    private val bytesOf: (T) -> Long,
) {
    private class Held<T>(val item: T, val bytes: Long, var used: Long)

    // oldest use first
    private val held = LinkedHashMap<String, Held<T>>(64, 0.75f, true)
    private var bytes = 0L

    /** the picture, now in use, or null when it isn't held */
    @Synchronized
    fun get(file: String, now: Long): T? {
        val h = held[file] ?: return null
        h.used = now
        return h.item
    }

    /** takes a loaded picture in, then lets go of the longest unused ones while over the budget */
    @Synchronized
    fun put(file: String, item: T, now: Long) {
        val size = bytesOf(item)
        held.put(file, Held(item, size, now))?.let { bytes -= it.bytes }
        bytes += size
        val it = held.values.iterator()
        while (bytes > budget && it.hasNext()) {
            val oldest = it.next()
            if (now - oldest.used < keepNs) break
            bytes -= oldest.bytes
            it.remove()
        }
    }

    /** how many it holds, and their bytes */
    @Synchronized
    fun size(): Pair<Int, Long> = held.size to bytes

    @Synchronized
    fun clear() {
        held.clear()
        bytes = 0
    }

    companion object {
        /** longer than a shop window's eight pictures take to come round (3.5 s) */
        const val KEEP_NS = 5_000_000_000L
    }
}
