package net.ssync.player.desktop

/** a cover, small and in few colours */
class OldPicture(val w: Int, val h: Int, val px: IntArray)

/** a picture of [w] x [h] dots that moves to the music. nothing but numbers, so it's drawn the same everywhere */
abstract class OldScreen(val w: Int, val h: Int) {
    val px = IntArray(w * h)

    /** the covers of the queue, the one playing first. they come when they're loaded */
    var pictures: List<OldPicture> = emptyList()

    /** what's painted in a colour of its own takes one of these */
    var colours: IntArray = intArrayOf(0xFFE23B3B.toInt(), 0xFF2FB344.toInt(), 0xFF3B6FE2.toInt(), 0xFFE2B93B.toInt(), 0xFFB23BE2.toInt(), 0xFF2FC4C4.toInt())

    /** [dt] seconds later. true: [px] is another picture now */
    abstract fun step(sound: OldSound, dt: Float): Boolean

    protected fun dot(x: Int, y: Int, c: Int) {
        if (x in 0 until w && y in 0 until h) px[y * w + x] = c
    }

    protected fun box(x: Int, y: Int, bw: Int, bh: Int, c: Int) {
        for (yy in y.coerceAtLeast(0) until (y + bh).coerceAtMost(h)) {
            val from = yy * w + x.coerceIn(0, w)
            val to = yy * w + (x + bw).coerceIn(0, w)
            if (to > from) px.fill(c, from, to)
        }
    }

    companion object {
        const val BLACK = 0xFF000000.toInt()

        /** [c] at [k] of its light, 1 is as it is */
        fun dim(c: Int, k: Float): Int {
            val m = (k * 256).toInt().coerceIn(0, 256)
            return BLACK or (((c shr 16 and 255) * m shr 8) shl 16) or (((c shr 8 and 255) * m shr 8) shl 8) or ((c and 255) * m shr 8)
        }
    }
}

/** what the monitor can show */
enum class OldShow(val key: String, val label: String) {
    LAMPS("lamps", "Lamps"), SCOPE("scope", "Scope"), STARS("stars", "Stars"), MAZE("maze", "Maze"), PIPES("pipes", "Pipes"), COVERS("covers", "Covers");

    fun make(w: Int, h: Int): OldScreen = when (this) {
        LAMPS -> Lamps(w, h)
        SCOPE -> Scope(w, h)
        STARS -> Stars(w, h)
        MAZE -> Maze(w, h)
        PIPES -> Pipes(w, h)
        COVERS -> FlyingCovers(w, h)
    }

    companion object {
        fun of(key: String?): OldShow = entries.firstOrNull { it.key == key } ?: LAMPS
    }
}
