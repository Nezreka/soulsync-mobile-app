package net.ssync.player

/**
 * what a live airing's guide feed says, as the guide shows it: LIVE, NEW,
 * REPEAT, PREMIERE, HD and 4K, and the colour family of its category. the
 * same rules as the web player (webui live-marks.ts, SoulSync #2693 #2694): a
 * mark the feed leaves out isn't guessed, marks never contradict each other,
 * one the title already says isn't said twice, and a placeholder for a
 * channel with no guide data has none.
 */
object LiveTvMarks {
    enum class Mark(val label: String) { LIVE("LIVE"), PREMIERE("PREMIERE"), NEW("NEW"), REPEAT("REPEAT"), HD("HD"), UHD("4K") }

    enum class Tone { SPORTS, MOVIE, KIDS, NEWS, OTHER }

    fun marks(p: LiveTvProgram, title: String = p.title): List<Mark> {
        if (p.placeholder) return emptyList()
        val live = p.isLive != 0
        val isNew = p.isNew != 0
        val premiere = p.isPremiere != 0
        val out = ArrayList<Mark>()
        if (live) out += Mark.LIVE
        if (premiere) out += Mark.PREMIERE
        if (isNew && !premiere) out += Mark.NEW
        if (p.isRepeat != 0 && !isNew && !live) out += Mark.REPEAT
        when (p.videoQuality?.uppercase()) {
            "UHD" -> out += Mark.UHD
            "HD" -> out += Mark.HD
        }
        val said = title.uppercase()
        return out.filterNot { m -> Regex("""[(\[]\s*${Regex.escape(m.label)}\s*[)\]]""").containsMatchIn(said) }
    }

    /** "LIVE · HD · " before a cell's title, or "" */
    fun prefix(marks: List<Mark>): String = if (marks.isEmpty()) "" else marks.joinToString(" · ") { it.label } + " · "

    private val STATION_EXTRA = Regex("""\b(east|west|hd|sd|us)\b""", RegexOption.IGNORE_CASE)

    /** a station without a logo, in short ("AMC East HD" is AMC), as the web guide writes it */
    fun stationText(name: String): String {
        val clean = name.replace(STATION_EXTRA, "").trim().ifEmpty { name.trim() }
        val first = clean.split(Regex("""\s+""")).first()
        return (if (first.length <= 6) first else clean.take(5)).uppercase()
    }

    private val TONE_WORDS: List<Pair<Tone, Regex>> = listOf(
        Tone.SPORTS to Regex(
            """\b(sports?|football|soccer|baseball|basketball|hockey|golf|tennis|racing|motorsports?|boxing|mma|wrestling|olympics?|nfl|nba|mlb|nhl|ncaa|cricket|rugby)\b""",
            RegexOption.IGNORE_CASE,
        ),
        Tone.KIDS to Regex("""\b(kids?|children'?s?|family|animation|animated|cartoons?|preschool|educational)\b""", RegexOption.IGNORE_CASE),
        Tone.NEWS to Regex("""\b(news|newsmagazine|public affairs|politics|weather|business|talk)\b""", RegexOption.IGNORE_CASE),
        Tone.MOVIE to Regex("""\b(movies?|film|feature film|cinema)\b""", RegexOption.IGNORE_CASE),
    )

    /** the first of an airing's categories, in the feed's order, that names a family */
    fun tone(categories: List<String>): Tone {
        for (cat in categories) for ((tone, words) in TONE_WORDS) if (words.containsMatchIn(cat)) return tone
        return Tone.OTHER
    }

    /** the airing's categories: the list, else the single category, none for a placeholder */
    fun categories(p: LiveTvProgram): List<String> =
        if (p.placeholder) emptyList() else p.categories.ifEmpty { listOfNotNull(p.category?.takeIf { it.isNotBlank() }) }
}
