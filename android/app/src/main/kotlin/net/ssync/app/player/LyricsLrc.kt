package net.ssync.app.player

/**
 * one lyric line. [timeMs] is null for plain (unsynced) lyrics. [sub] holds
 * the other lines on the same stamp: a translation, a romanisation.
 */
internal data class SyncedLyricLine(
    val timeMs: Long?,
    val text: String,
    val sub: List<String> = emptyList(),
)

/**
 * synced lyrics (LRC), the same rules as the web player (webui lyrics.ts).
 * a line with several stamps (a chorus) becomes one entry per stamp so a seek
 * lands right; tags like [ti:] and [ar:] aren't lyrics. lines that share one
 * stamp (the words and their translation, the way bilingual LRC files write
 * them) are one line: the first is the line, the rest its sub. no stamps at
 * all: plain lyrics, one line each.
 */
internal object LyricsLrc {
    /** two stamps this close are the same moment (LRC writes hundredths) */
    const val SAME_STAMP_MS = 5L

    private val STAMP = Regex("""\[(\d+):(\d+(?:\.\d+)?)]""")
    private val LEADING_TAG = Regex("""^\[[^]]*]\s*""")

    fun parse(raw: String?): List<SyncedLyricLine> {
        if (raw.isNullOrBlank()) return emptyList()
        val rows = raw.split(Regex("\r?\n"))
        val out = ArrayList<SyncedLyricLine>()
        for (row in rows) {
            val stamps = STAMP.findAll(row).mapNotNull { m ->
                val minutes = m.groupValues[1].toLongOrNull()
                val seconds = m.groupValues[2].toDoubleOrNull()
                if (minutes == null || seconds == null) null
                else minutes * 60_000L + Math.round(seconds * 1000.0)
            }.toList()
            if (stamps.isEmpty()) continue
            val text = row.replace(STAMP, "").trim()
            for (t in stamps) out.add(SyncedLyricLine(t, text))
        }
        if (out.isEmpty()) return plain(rows)
        out.sortBy { it.timeMs } // stable: a file's own order stays
        val grouped = ArrayList<SyncedLyricLine>()
        for (line in out) {
            val last = grouped.lastOrNull()
            if (last != null && kotlin.math.abs(line.timeMs!! - last.timeMs!!) < SAME_STAMP_MS) {
                if (line.text.isEmpty()) continue
                grouped[grouped.lastIndex] = when {
                    last.text.isEmpty() -> last.copy(text = line.text)
                    line.text != last.text -> last.copy(sub = last.sub + line.text)
                    else -> last
                }
                continue
            }
            grouped.add(line)
        }
        // a stamp with no words is a pause: nothing to show
        return grouped.filter { it.text.isNotEmpty() }
    }

    /** any line carries a translation */
    fun hasSubLines(lines: List<SyncedLyricLine>): Boolean = lines.any { it.sub.isNotEmpty() }

    private fun plain(rows: List<String>): List<SyncedLyricLine> = rows.mapNotNull { row ->
        val cleaned = row.trim().replace(LEADING_TAG, "").trim()
        if (cleaned.isEmpty()) null else SyncedLyricLine(null, cleaned)
    }
}
