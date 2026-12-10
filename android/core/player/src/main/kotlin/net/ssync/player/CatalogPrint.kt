package net.ssync.player

/** a cheap fingerprint of an answer's text: its length and two hashes (64 bits, no allocation) */
object CatalogPrint {
    fun of(body: String): Long {
        var h1 = 1125899906842597L
        var h2 = 0L
        for (i in body.indices) {
            val c = body[i].code.toLong()
            h1 = 31 * h1 + c
            h2 = h2 * 1_000_003L + c
        }
        return h1 xor (h2 * 0x9E3779B97F4A7C15uL.toLong()) xor body.length.toLong()
    }
}
