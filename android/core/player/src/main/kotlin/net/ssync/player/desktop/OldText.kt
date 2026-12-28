package net.ssync.player.desktop

/** short words for narrow places */
object OldText {
    /** "FLAC · 24-bit · 96 kHz" is "FLAC 24/96" in a status bar, "MP3 · 320 kbps" is "MP3 320" */
    fun sound(quality: String?): String? {
        val parts = quality?.split("·")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val name = parts.firstOrNull() ?: return null
        val bits = parts.firstNotNullOfOrNull { BITS.find(it) }?.groupValues?.get(1)
        val khz = parts.firstNotNullOfOrNull { KHZ.find(it) }?.groupValues?.get(1)?.replace(',', '.')
        val kbps = parts.firstNotNullOfOrNull { KBPS.find(it) }?.groupValues?.get(1)
        val number = if (bits != null && khz != null) "$bits/$khz" else khz?.let { "$it kHz" } ?: bits?.let { "$it-bit" } ?: kbps
        return listOfNotNull(name, number).joinToString(" ")
    }

    /** "1:47", and "1:02:47" for a long one. what isn't known is dashes */
    fun clock(ms: Long): String {
        if (ms < 0) return "-:--"
        val s = ms / 1000
        val rest = "%02d".format(s % 60)
        return if (s >= 3600) "${s / 3600}:${"%02d".format(s / 60 % 60)}:$rest" else "${s / 60}:$rest"
    }

    private val BITS = Regex("(\\d+)-bit")
    private val KHZ = Regex("([\\d.,]+) kHz")
    private val KBPS = Regex("(\\d+) kbps")
}

/** a number on a glass display: which of its seven bars are lit, from the top, clockwise, the middle one last */
object OldDigits {
    private val LIT = listOf("ABCDEF", "BC", "ABGED", "ABGCD", "FGBC", "AFGCD", "AFGEDC", "ABC", "ABCDEFG", "AFGBCD")

    fun lit(c: Char): String = when (c) {
        in '0'..'9' -> LIT[c - '0']
        '-' -> "G"
        else -> ""
    }
}
