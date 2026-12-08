package net.ssync.app.player

/**
 * one lyric line. [timeMs] is null for plain (unsynced) lyrics. [sub] holds
 * the other lines on the same stamp: a translation, a romanisation.
 */
internal data class SyncedLyricLine(
    val timeMs: Long?,
    val text: String,
    val sub: List<String> = emptyList(),
    /** word timings (enhanced lrc), empty for line-synced lyrics */
    val words: List<LyricWord> = emptyList(),
    /** a duet's second voice ("v2") sits on the other side */
    val agent: String? = null,
    /** backing vocals sung under the line ([bg:...]) */
    val bg: String? = null,
    val bgWords: List<LyricWord> = emptyList(),
) {
    val secondVoice: Boolean get() = agent == "v2"
}

/** one sung word: lights at [timeMs]. [text] keeps its own spacing, so joining them gives the line */
internal data class LyricWord(val timeMs: Long, val text: String)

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
    private val WORD_STAMP = Regex("""<(\d+):(\d+(?:\.\d+)?)>""")
    private val AGENT = Regex("""^(v[12])\s*:\s*""", RegexOption.IGNORE_CASE)
    private val BG = Regex("""\[bg:\s*(.*?)]\s*$""", RegexOption.IGNORE_CASE)
    private val OFFSET_TAG = Regex("""^\s*\[offset:\s*([+-]?\d+)\s*]\s*$""", RegexOption.IGNORE_CASE)
    private val LEADING_TAG = Regex("""^\[[^]]*]\s*""")

    fun parse(raw: String?): List<SyncedLyricLine> {
        if (raw.isNullOrBlank()) return emptyList()
        // a byte-order mark would hide the first line's tag ([offset:] or a stamp)
        val rows = raw.removePrefix("\uFEFF").split(Regex("\r?\n"))
        val out = ArrayList<SyncedLyricLine>()
        // [offset:+ms] in the file: positive shows the lyrics sooner (the lrc rule, the server's too)
        val fileOffset = rows.firstNotNullOfOrNull { OFFSET_TAG.find(it)?.groupValues?.get(1)?.toLongOrNull() } ?: 0L
        for (row in rows) {
            val stamps = STAMP.findAll(row).mapNotNull { m ->
                val minutes = m.groupValues[1].toLongOrNull()
                val seconds = m.groupValues[2].toDoubleOrNull()
                if (minutes == null || seconds == null) null
                else minutes * 60_000L + Math.round(seconds * 1000.0)
            }.toList()
            if (stamps.isEmpty()) continue
            var body = row.replace(STAMP, "").trim()
            val agent = AGENT.find(body)?.let { m ->
                body = body.substring(m.range.last + 1).trim()
                m.groupValues[1].lowercase()
            }
            var bg: Pair<String, List<LyricWord>>? = null
            BG.find(body)?.let { m ->
                body = body.substring(0, m.range.first).trim()
                val (bgText, bgWords) = words(m.groupValues[1])
                if (bgText.isNotEmpty()) bg = bgText to bgWords
            }
            val (text, sung) = words(body)
            for (t in stamps) {
                // a repeated line (a chorus): its word times move with it, they were written for the first stamp
                val by = t - stamps[0]
                out.add(
                    SyncedLyricLine(
                        t, text,
                        words = moved(sung, by), agent = agent,
                        bg = bg?.first, bgWords = moved(bg?.second.orEmpty(), by),
                    ),
                )
            }
        }
        if (out.isEmpty()) return plain(rows.filterNot { OFFSET_TAG.matches(it) })
        if (fileOffset != 0L) {
            for (i in out.indices) out[i] = shifted(out[i], -fileOffset)
        }
        out.sortBy { it.timeMs } // stable: a file's own order stays
        val grouped = ArrayList<SyncedLyricLine>()
        for (line in out) {
            val last = grouped.lastOrNull()
            if (last != null && kotlin.math.abs(line.timeMs!! - last.timeMs!!) < SAME_STAMP_MS) {
                if (line.text.isEmpty() && line.bg.isNullOrEmpty()) continue
                // backing vocals alone on the same stamp: they belong under that line
                if (line.text.isEmpty()) {
                    if (last.bg.isNullOrEmpty()) grouped[grouped.lastIndex] = last.copy(bg = line.bg, bgWords = line.bgWords)
                    continue
                }
                grouped[grouped.lastIndex] = when {
                    last.text.isEmpty() -> line.copy(
                        bg = line.bg ?: last.bg,
                        bgWords = if (line.bg != null) line.bgWords else last.bgWords,
                    )
                    line.text != last.text -> last.copy(sub = last.sub + line.text)
                    else -> last
                }
                continue
            }
            grouped.add(line)
        }
        // a stamp with no words is a pause: nothing to show (backing vocals alone still show)
        return grouped.filter { it.text.isNotEmpty() || !it.bg.isNullOrEmpty() }
    }

    /**
     * a line body with <mm:ss.xx> word stamps: the words and the plain line.
     * text before the first stamp joins the first word; a stamp with nothing
     * after it only ends the word before (it lights nothing new).
     */
    internal fun words(body: String): Pair<String, List<LyricWord>> {
        val stamps = WORD_STAMP.findAll(body).toList()
        if (stamps.isEmpty()) return body.trim() to emptyList()
        val out = ArrayList<LyricWord>()
        val prefix = body.substring(0, stamps[0].range.first)
        stamps.forEachIndexed { i, m ->
            val minutes = m.groupValues[1].toLongOrNull() ?: return@forEachIndexed
            val seconds = m.groupValues[2].toDoubleOrNull() ?: return@forEachIndexed
            val end = if (i + 1 < stamps.size) stamps[i + 1].range.first else body.length
            var chunk = body.substring(m.range.last + 1, end)
            if (i == 0 && prefix.isNotBlank()) chunk = prefix + chunk
            if (chunk.isEmpty()) return@forEachIndexed
            out.add(LyricWord(minutes * 60_000L + Math.round(seconds * 1000.0), chunk))
        }
        // the first word carries no leading space, the last no trailing one
        if (out.isNotEmpty()) {
            out[0] = out[0].copy(text = out[0].text.trimStart())
            out[out.lastIndex] = out.last().copy(text = out.last().text.trimEnd())
        }
        val kept = out.filter { it.text.isNotEmpty() }
        return kept.joinToString("") { it.text }.trim() to kept
    }

    private fun moved(words: List<LyricWord>, byMs: Long): List<LyricWord> =
        if (byMs == 0L) words else words.map { it.copy(timeMs = (it.timeMs + byMs).coerceAtLeast(0L)) }

    private fun shifted(line: SyncedLyricLine, byMs: Long): SyncedLyricLine = line.copy(
        timeMs = line.timeMs?.let { (it + byMs).coerceAtLeast(0L) },
        words = line.words.map { it.copy(timeMs = (it.timeMs + byMs).coerceAtLeast(0L)) },
        bgWords = line.bgWords.map { it.copy(timeMs = (it.timeMs + byMs).coerceAtLeast(0L)) },
    )

    /** the word sung at [positionMs] (-1 before the first); line-synced lines have none */
    fun activeWord(line: SyncedLyricLine, positionMs: Long): Int =
        line.words.indexOfLast { it.timeMs <= positionMs }

    /** any line has word timings */
    fun hasWords(lines: List<SyncedLyricLine>): Boolean = lines.any { it.words.isNotEmpty() }

    /** any line carries a translation */
    fun hasSubLines(lines: List<SyncedLyricLine>): Boolean = lines.any { it.sub.isNotEmpty() }

    private fun plain(rows: List<String>): List<SyncedLyricLine> = rows.mapNotNull { row ->
        val cleaned = row.trim().replace(LEADING_TAG, "").trim()
        if (cleaned.isEmpty()) null else SyncedLyricLine(null, cleaned)
    }
}
