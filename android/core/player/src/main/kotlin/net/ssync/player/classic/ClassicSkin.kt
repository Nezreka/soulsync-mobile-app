package net.ssync.player.classic

import java.io.InputStream
import java.util.zip.ZipInputStream

/** the pictures a classic skin can bring. what it leaves out comes from ours */
enum class Sheet(vararg val files: String) {
    MAIN("main"), TITLE("titlebar"), BUTTONS("cbuttons"), NUMBERS("nums_ex", "numbers"), STATE("playpaus"), CHANNELS("monoster"),
    PLACE("posbar"), SWITCHES("shufrep"), VOLUME("volume"), BALANCE("balance"), TEXT("text"),
}

/**
 * a skin for the 275 x 116 player: a zip of bmp files and a few lines of text,
 * as winamp 2 read them. [colors] is viscolor.txt: ground, dots, 16 for the
 * bars from the top down, 5 for the wave, the peaks.
 */
class ClassicSkin(val sheets: Map<Sheet, Picture>, val colors: List<Int>) {

    /** the letters' colour, for words the skin has no letters for */
    val ink: Int by lazy {
        val t = sheets[Sheet.TEXT] ?: return@lazy WHITE
        val ground = most(t.pixels.asList())
        most(t.pixels.filter { it != ground }) ?: WHITE
    }

    private fun most(of: List<Int>): Int? = of.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

    fun over(ours: ClassicSkin) = ClassicSkin(ours.sheets + sheets, colors.ifEmpty { ours.colors })

    companion object {
        private const val MOST_FILES = 600
        private const val MOST_BYTES = 6_000_000
        private const val MOST_IN_ALL = 32_000_000L
        private const val WHITE = -1

        /** a skin, or in words why it isn't one. a zip that unpacks without an end is put down */
        fun read(from: InputStream): Result<ClassicSkin> = runCatching {
            val found = mutableMapOf<String, ByteArray>()
            val deep = mutableMapOf<String, Int>()
            var all = 0L
            var n = 0
            ZipInputStream(from).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (++n > MOST_FILES) error("That skin has too many files.")
                    if (e.isDirectory) continue
                    // made on windows: any case, sometimes a folder around it all, sometimes backslashes
                    val path = e.name.replace('\\', '/')
                    val name = path.substringAfterLast('/').lowercase()
                    val wanted = name == "viscolor.txt" || name.endsWith(".bmp") && Sheet.entries.any { name.removeSuffix(".bmp") in it.files }
                    val bytes = take(zip, if (wanted) MOST_BYTES else 0)
                    all += bytes.second
                    if (all > MOST_IN_ALL) error("That skin is too big.")
                    // twice the same name: unpacked on windows the later one stayed. one in a folder further down is a spare
                    val depth = path.count { it == '/' }
                    if (wanted && depth <= (deep[name] ?: depth)) {
                        found[name] = bytes.first
                        deep[name] = depth
                    }
                }
            }
            val sheets = Sheet.entries.mapNotNull { s ->
                s.files.firstNotNullOfOrNull { f -> found["$f.bmp"]?.let(Bmp::read) }?.let { s to it }
            }.toMap().toMutableMap()
            // old skins have one picture for both
            sheets[Sheet.VOLUME]?.let { sheets.putIfAbsent(Sheet.BALANCE, it) }
            if (Sheet.MAIN !in sheets) error(if (n == 0) "That isn't a skin file." else "There is no classic Winamp skin in that file.")
            ClassicSkin(sheets, found["viscolor.txt"]?.let { colors(String(it, Charsets.ISO_8859_1)) }.orEmpty())
        }

        /** what's in an entry, [keep] bytes of it at most, and how long it was */
        private fun take(zip: ZipInputStream, keep: Int): Pair<ByteArray, Long> {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16_384)
            var size = 0L
            while (true) {
                val got = zip.read(buffer)
                if (got < 0) break
                size += got
                if (size > MOST_IN_ALL) error("That skin is too big.")
                if (out.size() < keep) out.write(buffer, 0, minOf(got, keep - out.size()))
            }
            return out.toByteArray() to size
        }

        /** "24,33,41, // color 1 = dots" twenty-four times. a few lines short: the last one again. without its bars it counts as none */
        fun colors(text: String): List<Int> = text.lineSequence()
            .map { line -> NUMBER.findAll(line.substringBefore("//")).map { it.value.toInt().coerceIn(0, 255) }.take(3).toList() }
            .filter { it.size == 3 }
            .map { (r, g, b) -> (0xFF shl 24) or (r shl 16) or (g shl 8) or b }
            .take(24).toList().takeIf { it.size >= BARS }?.let { l -> l + List(24 - l.size) { l.last() } }.orEmpty()

        /** the back, the dots and sixteen steps of a bar */
        private const val BARS = 18
        private val NUMBER = Regex("""\d{1,3}""")
    }
}
