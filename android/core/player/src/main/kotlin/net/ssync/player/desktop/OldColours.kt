package net.ssync.player.desktop

/** how many colours the picture gets, as you'd set it on a computer of 1995 */
enum class OldColours(val key: String, val label: String) {
    TWO("2", "2 colors"), SIXTEEN("16", "16 colors"), MANY("256", "256 colors"), ALL("all", "All colors");

    /** the nearest thing this screen could show, dotted so that far away it looks like more. [px] is changed in place */
    fun paint(px: IntArray, width: Int) {
        if (this == ALL) return
        val range = if (this == TWO) spread(px) else null
        for (i in px.indices) {
            val x = i % width
            val y = i / width
            // -0.5 to 0.5, another one for every dot of an 8 x 8 square
            val dot = (GRID[(y and 7) * 8 + (x and 7)] + 0.5f) / 64f - 0.5f
            val c = px[i]
            val r = c shr 16 and 255
            val g = c shr 8 and 255
            val b = c and 255
            px[i] = when (this) {
                TWO -> {
                    val (low, high) = range!!
                    val grey = (light(r, g, b) - low) / (high - low)
                    if (grey + dot * 0.95f >= 0.5f) WHITE else BLACK
                }
                SIXTEEN -> nearest(r + (dot * 96).toInt(), g + (dot * 96).toInt(), b + (dot * 96).toInt())
                else -> BLACK or (step(r, dot) shl 16) or (step(g, dot) shl 8) or step(b, dot)
            }
        }
    }

    companion object {
        /** two colours that move: the ends stay where they are, or a dark moment would flicker */
        fun glass(px: IntArray, width: Int, dark: Int, lit: Int) {
            for (i in px.indices) {
                val c = px[i]
                val dot = (GRID[(i / width and 7) * 8 + (i % width and 7)] + 0.5f) / 64f
                px[i] = if (light(c shr 16 and 255, c shr 8 and 255, c and 255) * 1.35f > dot * 0.9f + 0.05f) lit else dark
            }
        }

        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()

        /** the sixteen every screen had */
        val SCREEN = intArrayOf(
            0x000000, 0x800000, 0x008000, 0x808000, 0x000080, 0x800080, 0x008080, 0xC0C0C0,
            0x808080, 0xFF0000, 0x00FF00, 0xFFFF00, 0x0000FF, 0xFF00FF, 0x00FFFF, 0xFFFFFF,
        )

        fun of(key: String?): OldColours = entries.firstOrNull { it.key == key } ?: MANY

        /** the order the dots of a square come on in (bayer) */
        private val GRID = IntArray(64).also { g ->
            for (y in 0 until 8) for (x in 0 until 8) {
                var v = 0
                var a = x xor y
                var b = y
                repeat(3) {
                    v = v shl 2 or ((a and 1) shl 1) or (b and 1)
                    a = a shr 1
                    b = b shr 1
                }
                g[y * 8 + x] = v
            }
        }

        /** six steps of each colour, 51 apart: 216 in all, what a browser of the time kept to */
        private fun step(v: Int, dot: Float): Int = ((v / 51f + dot + 0.5f).toInt()).coerceIn(0, 5) * 51

        private fun nearest(r: Int, g: Int, b: Int): Int {
            var best = 0
            var least = Int.MAX_VALUE
            for (c in SCREEN) {
                val dr = (c shr 16) - r
                val dg = (c shr 8 and 255) - g
                val db = (c and 255) - b
                val far = dr * dr * 3 + dg * dg * 6 + db * db
                if (far < least) {
                    least = far
                    best = c
                }
            }
            return BLACK or best
        }

        private fun light(r: Int, g: Int, b: Int) = (r * 299 + g * 587 + b * 114) / 255_000f

        /** a dark cover would be one black square: its own darkest and lightest are the ends */
        private fun spread(px: IntArray): Pair<Float, Float> {
            if (px.isEmpty()) return 0f to 1f
            val all = FloatArray(px.size) { light(px[it] shr 16 and 255, px[it] shr 8 and 255, px[it] and 255) }
            all.sort()
            val low = all[all.size * 3 / 100]
            val high = all[(all.size * 97 / 100).coerceAtMost(all.size - 1)]
            return if (high - low < 0.08f) 0f to 1f else low to high
        }
    }
}
