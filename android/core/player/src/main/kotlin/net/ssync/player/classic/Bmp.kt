package net.ssync.player.classic

/** a picture as plain numbers, 0xAARRGGBB, row after row from the top */
class Picture(val width: Int, val height: Int, val pixels: IntArray) {
    fun at(x: Int, y: Int): Int = pixels[y * width + x]
}

/**
 * the bmp files old skins are made of. every kind paint programs of that time
 * wrote: 1, 4, 8, 16, 24 and 32 bits, packed (rle) or not, upside down or not.
 * a file that ends early gives what was there, one that isn't a picture null.
 */
object Bmp {
    /** no sheet of a skin is near this, and nothing bigger is given room */
    private const val MOST_PIXELS = 4_000_000

    fun read(b: ByteArray): Picture? = runCatching { Reader(b).picture() }.getOrNull()

    private class Reader(val b: ByteArray) {
        fun u8(i: Int) = b[i].toInt() and 0xFF
        fun u16(i: Int) = u8(i) or (u8(i + 1) shl 8)
        fun i32(i: Int) = u16(i) or (u16(i + 2) shl 16)

        fun picture(): Picture? {
            if (b.size < 26 || u8(0) != 0x42 || u8(1) != 0x4D) return null
            val head = i32(14)
            val old = head == 12
            val width = if (old) u16(18) else i32(18)
            val tall = if (old) u16(20) else i32(22)
            val height = kotlin.math.abs(tall)
            val bits = if (old) u16(24) else u16(28)
            val packed = if (old) 0 else i32(30)
            if (width <= 0 || height <= 0 || width.toLong() * height > MOST_PIXELS) return null
            // the three masks sit after the short header, or are part of a longer one
            val masks = packed == 3 && (bits == 16 || bits == 32)
            val after = 14 + head + if (masks && head == 40) 12 else 0
            val table = if (bits <= 8) {
                val told = if (old || head < 36) 0 else i32(46)
                val n = if (told in 1..256) told else 1 shl bits
                val step = if (old) 3 else 4
                IntArray(256) { i ->
                    val at = after + i * step
                    if (i < n && at + 2 < b.size) BLACK or (u8(at + 2) shl 16) or (u8(at + 1) shl 8) or u8(at) else BLACK
                }
            } else null
            val out = IntArray(width * height) { BLACK }
            val from = i32(10).takeIf { it in 26 until b.size } ?: (after + if (table != null) (1 shl bits) * (if (old) 3 else 4) else 0)
            fun row(y: Int) = (if (tall < 0) y else height - 1 - y) * width
            when {
                packed == 1 && bits == 8 || packed == 2 && bits == 4 -> rle(from, bits, width, height, table!!, out, ::row)
                packed == 0 || masks -> plain(from, bits, width, height, table, if (masks) IntArray(3) { i32(54 + it * 4) } else null, out, ::row)
                else -> return null
            }
            return Picture(width, height, out)
        }

        private fun plain(from: Int, bits: Int, width: Int, height: Int, table: IntArray?, masks: IntArray?, out: IntArray, row: (Int) -> Int) {
            val stride = ((width.toLong() * bits + 31) / 32 * 4).toInt()
            val m = masks ?: if (bits == 16) intArrayOf(0x7C00, 0x3E0, 0x1F) else intArrayOf(0xFF0000, 0xFF00, 0xFF)
            for (y in 0 until height) {
                val at = from + y * stride
                val to = row(y)
                for (x in 0 until width) {
                    val i = at + (x * bits ushr 3)
                    if (i + (bits + 7) / 8 > b.size) return
                    out[to + x] = when (bits) {
                        1 -> table!![u8(i) ushr (7 - (x and 7)) and 1]
                        4 -> table!![if (x and 1 == 0) u8(i) ushr 4 else u8(i) and 15]
                        8 -> table!![u8(i)]
                        24 -> BLACK or (u8(i + 2) shl 16) or (u8(i + 1) shl 8) or u8(i)
                        16, 32 -> {
                            val v = if (bits == 16) u16(i) else i32(i)
                            BLACK or (part(v, m[0]) shl 16) or (part(v, m[1]) shl 8) or part(v, m[2])
                        }
                        else -> return
                    }
                }
            }
        }

        /** one colour out of a number, stretched to 0..255 */
        private fun part(v: Int, mask: Int): Int {
            if (mask == 0) return 0
            val low = Integer.numberOfTrailingZeros(mask)
            val most = mask ushr low
            return (((v and mask) ushr low).toLong().and(0xFFFFFFFFL) * 255 / (most.toLong() and 0xFFFFFFFFL)).toInt()
        }

        private fun rle(from: Int, bits: Int, width: Int, height: Int, table: IntArray, out: IntArray, row: (Int) -> Int) {
            var i = from
            var x = 0
            var y = 0
            fun put(v: Int) {
                if (x < width && y < height) out[row(y) + x] = table[v]
                x++
            }
            while (i + 1 < b.size && y < height) {
                val n = u8(i)
                val v = u8(i + 1)
                i += 2
                if (n > 0) {
                    for (k in 0 until n) put(if (bits == 8) v else if (k and 1 == 0) v ushr 4 else v and 15)
                } else when (v) {
                    0 -> { x = 0; y++ }
                    1 -> return
                    2 -> { if (i + 1 >= b.size) return; x += u8(i); y += u8(i + 1); i += 2 }
                    else -> {
                        val size = if (bits == 8) v else (v + 1) / 2
                        if (i + size > b.size) return
                        for (k in 0 until v) put(if (bits == 8) u8(i + k) else if (k and 1 == 0) u8(i + k / 2) ushr 4 else u8(i + k / 2) and 15)
                        i += size + (size and 1)
                    }
                }
            }
        }
    }

    private const val BLACK = 0xFF shl 24
}
