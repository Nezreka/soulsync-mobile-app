package net.ssync.player.year

import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/** one page of the story. what there's nothing to say about has no page */
sealed interface YearPage {
    /** the first thing on it, and what a shared picture is called */
    val title: String

    data class Opening(override val title: String, val first: String?, val covers: List<String>) : YearPage
    data class Minutes(override val title: String, val minutes: Int, val inOther: String, val songs: Int, val artists: Int, val days: Int) : YearPage
    data class Months(override val title: String, val months: List<YearStory.Month>, val best: Int) : YearPage
    data class TopArtist(override val title: String, val artist: YearStory.Entry, val share: Int) : YearPage
    data class Artists(override val title: String, val rows: List<YearStory.Entry>) : YearPage
    data class Race(override val title: String, val names: List<String>, val months: List<Pair<String, List<Int>>>) : YearPage
    data class Albums(override val title: String, val rows: List<YearStory.Entry>) : YearPage

    /** which of these did you play most? the answer is the next page */
    data class Guess(override val title: String, val options: List<YearStory.Entry>, val right: Int) : YearPage
    data class TopSong(override val title: String, val song: YearStory.Entry, val since: String?) : YearPage
    data class Songs(override val title: String, val rows: List<YearStory.Entry>) : YearPage
    data class Genres(override val title: String, val rows: List<YearStory.Genre>) : YearPage
    data class Decades(override val title: String, val rows: List<YearStory.Decade>, val average: Int?) : YearPage
    data class Found(override val title: String, val rows: List<YearStory.Entry>) : YearPage
    data class Calendar(override val title: String, val days: Map<LocalDate, Int>, val from: LocalDate, val to: LocalDate, val streak: Int, val peak: String?) : YearPage
    data class Clock(override val title: String, val hours: List<Int>, val peakHour: Int, val weekday: String?) : YearPage
    data class You(override val title: String, val self: YearSelf) : YearPage
    data class Card(override val title: String, val year: Int, val story: YearStory, val self: YearSelf) : YearPage
}

object YearPages {
    fun of(answer: YearAnswer): List<YearPage> {
        val s = answer.story
        if (!s.hasData || s.totals.plays <= 0) return emptyList()
        val self = YearSelf.of(s)
        val name = name(answer)
        return buildList {
            add(YearPage.Opening(name, first(s.first), (s.albums + s.tracks + s.artists).mapNotNull { it.image }.distinct().take(12)))
            add(YearPage.Minutes("You listened for", s.totals.minutes.roundToInt(), YearWords.long(s.totals.minutes), s.totals.tracks, s.totals.artists, s.totals.days))
            val best = s.months.indices.maxByOrNull { s.months[it].plays } ?: -1
            if (s.months.count { it.plays > 0 } >= 3) add(YearPage.Months("${YearWords.month(s.months[best].month)} was your month", s.months, best))
            s.artists.firstOrNull()?.let { add(YearPage.TopArtist("Your number one", it, percent(it.plays, s.totals.plays))) }
            if (s.artists.size >= 3) add(YearPage.Artists("Your top artists", s.artists.take(5)))
            race(s)?.let(::add)
            if (s.albums.size >= 2) add(YearPage.Albums("The albums you lived in", s.albums.take(4)))
            guess(s.tracks)?.let(::add)
            s.tracks.firstOrNull()?.let { add(YearPage.TopSong("Your song of the year", it, YearWords.day(it.firstPlayed))) }
            if (s.tracks.size >= 3) add(YearPage.Songs("Your top songs", s.tracks.take(5)))
            if (s.genres.size >= 2) add(YearPage.Genres("Your sound", s.genres.take(5)))
            if (s.decades.count { it.plays > 0 } >= 2) add(YearPage.Decades("Your music was born in", s.decades.filter { it.plays > 0 }.sortedBy { it.decade }, s.releaseYear?.roundToInt()))
            if (s.discoveries.isNotEmpty()) add(YearPage.Found(if (s.discoveries.size == 1) "You found someone new" else "You found new favorites", s.discoveries.take(4)))
            calendar(s)?.let(::add)
            clock(s)?.let(::add)
            add(YearPage.You("This year you were", self))
            add(YearPage.Card(name, answer.year, s, self))
        }
    }

    /** "Your 2026" while it's that year's twelve months, a month short at most. in june it's half of one and half of the next */
    private fun name(answer: YearAnswer): String =
        YearWords.date(answer.story.period.start).let { if (it == null || (it.year == answer.year && it.monthValue <= 2)) "Your ${answer.year}" else "Your year" }

    private fun percent(part: Int, whole: Int) = if (whole <= 0) 0 else (part * 100.0 / whole).roundToInt()

    private fun first(song: YearStory.Bookend?): String? = song?.takeIf { it.name.isNotBlank() }?.let { b ->
        YearWords.day(b.date)?.let { "It started on $it with \u201C${b.name}\u201D" + (if (b.artist.isBlank()) "." else " by ${b.artist}.") }
    }

    private fun guess(tracks: List<YearStory.Entry>): YearPage.Guess? {
        val four = tracks.take(4)
        // two songs with the same plays have no right answer
        if (four.size < 3 || four[0].plays == four[1].plays) return null
        // the same order every time it's opened, and the right one not always first
        val turn = (four[0].name.length * 7 + four[0].plays * 13) % four.size
        val options = four.indices.map { four[(it + turn) % four.size] }
        return YearPage.Guess("Which one did you play most?", options, options.indexOf(four[0]))
    }

    /** the four who ran ahead, month by month */
    private fun race(s: YearStory): YearPage.Race? {
        val names = s.race.lastOrNull()?.entries.orEmpty().sortedByDescending { it.cumulative }.take(4).map { it.name }
        val months = s.race.map { m -> m.label to names.map { n -> m.entries.firstOrNull { it.name == n }?.cumulative ?: 0 } }
        return if (names.size < 2 || months.count { m -> m.second.any { it > 0 } } < 3) null else YearPage.Race("The race to the top", names, months)
    }

    private fun calendar(s: YearStory): YearPage.Calendar? {
        val days = s.days.mapNotNull { d -> YearWords.date(d.date)?.let { it to d.plays } }.toMap()
        val from = YearWords.date(s.period.start) ?: return null
        val to = YearWords.date(s.period.end) ?: return null
        if (days.size < 7 || to < from) return null
        val peak = YearWords.day(s.peakDay.date)?.let { "$it was your biggest day, with ${YearWords.count(s.peakDay.plays)} songs" + (s.peakDay.artist?.let { a -> ", mostly $a" } ?: "") + "." }
        val title = if (s.streak.days >= 3) "${s.streak.days} days in a row" else "${YearWords.count(days.size)} days with music"
        return YearPage.Calendar(title, days, from, to, s.streak.days, peak)
    }

    private fun clock(s: YearStory): YearPage.Clock? {
        if (s.hours.size != 24 || s.hours.sum() < 24) return null
        val peak = s.hours.indices.maxBy { s.hours[it] }
        val day = s.weekdays.takeIf { it.size == 7 && it.sum() > 0 }?.let { w -> DayOfWeek.of(w.indices.maxBy { w[it] } + 1) }
        return YearPage.Clock("${YearWords.hour(peak)} was your hour", s.hours, peak, day?.let(YearWords::weekday))
    }
}

/** what the year says about the person. the web's story has the same eight, by the same rules */
data class YearSelf(val name: String, val line: String, val why: String, val color: Long) {
    companion object {
        fun of(s: YearStory): YearSelf {
            val plays = s.totals.plays.coerceAtLeast(1)
            val top = s.artists.firstOrNull()
            val song = s.tracks.firstOrNull()
            val album = s.albums.firstOrNull()
            val loyal = ((top?.plays ?: 0) * 100.0 / plays).roundToInt()
            val found = s.discoveries.size
            val foundShare = (s.discoveries.sumOf { it.plays } * 100.0 / plays).roundToInt()
            val hours = s.hours.takeIf { it.size == 24 && it.sum() > 0 }
            val peak = hours?.let { h -> h.indices.maxBy { h[it] } }
            fun share(of: List<Int>) = hours?.let { h -> of.sumOf { h[it] } * 100 / h.sum() } ?: 0
            val night = share(listOf(22, 23, 0, 1, 2, 3, 4)) >= 28 || (peak != null && (peak >= 22 || peak <= 3))
            val morning = share((5..11).toList()) >= 34 || (peak != null && peak in 5..9)
            fun n(i: Int) = YearWords.count(i)
            return when {
                s.streak.days >= 21 || s.totals.days >= 260 -> YearSelf("The Unstoppable Rhythm", "Music isn't background noise to you. It's the pulse of the day.", "You played something on ${n(s.totals.days)} days" + (if (s.streak.days >= 2) ", ${s.streak.days} of them in a row." else "."), 0xFFFB923C)
                loyal >= 30 || (song?.plays ?: 0) >= 60 -> YearSelf("The True Devotee", "When a record gets to you, you live inside it.", if (top != null) "${top.name} had $loyal% of your year." else "You go deep on the songs that matter most.", 0xFFF43F5E)
                night -> YearSelf("The Midnight Architect", "Your best records come alive after everyone else has gone to bed.", "The late hours carried your year.", 0xFF818CF8)
                foundShare >= 22 || found >= 8 -> YearSelf("The Crate-Digging Scout", "Always after the next obsession, before anyone else catches on.", "You let ${n(found)} new artists in, and they got $foundShare% of your plays.", 0xFF14B8A6)
                s.totals.artists >= 80 && plays / s.totals.artists < 12 -> YearSelf("The Sonic Nomad", "No single lane can hold your taste for long.", "You wandered across ${n(s.totals.artists)} artists and ${n(s.totals.albums)} albums.", 0xFFEC4899)
                morning -> YearSelf("The Dawn Chaser", "You set the tone of the day before the first coffee cools.", "Your mornings led the clock.", 0xFFFACC15)
                album != null && (album.plays >= 60 || plays / s.totals.albums.coerceAtLeast(1) >= 10) -> YearSelf("The Album Purist", "From track one to the closing fade.", "\u201C${album.name}\u201D anchored your year with ${n(album.plays)} plays.", 0xFFEAB308)
                else -> YearSelf("The Curated Collector", "A balanced shelf, on your own terms.", "${n(plays)} plays across ${n(s.totals.artists)} artists.", 0xFF22C55E)
            }
        }
    }
}

object YearWords {
    fun count(n: Int): String = String.format(Locale.US, "%,d", n)

    /** minutes in something people can feel */
    fun long(minutes: Double): String {
        val hours = minutes / 60
        return when {
            hours < 2 -> "${minutes.roundToInt()} minutes"
            hours < 48 -> "${hours.roundToInt()} hours"
            else -> "%s days and nights".format((hours / 24).let { if (it < 10) String.format(Locale.US, "%.1f", it).removeSuffix(".0") else it.roundToInt().toString() })
        }
    }

    fun date(iso: String?): LocalDate? = iso?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** "March 4" */
    fun day(iso: String?): String? = date(iso)?.let { "${MONTHS[it.monthValue - 1]} ${it.dayOfMonth}" }

    /** "2026-03" -> "March" */
    fun month(key: String): String = key.drop(5).take(2).toIntOrNull()?.let { MONTHS.getOrNull(it - 1) } ?: key

    fun hour(h: Int): String = when (h) {
        0 -> "Midnight"
        12 -> "Noon"
        else -> "${if (h % 12 == 0) 12 else h % 12} ${if (h < 12) "am" else "pm"}"
    }

    fun weekday(d: DayOfWeek): String = d.name.lowercase().replaceFirstChar(Char::uppercase)

    private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
}

/** which of the year's songs plays under which page */
object YearTunes {
    /**
     * an index into [songs] for every page. your song of the year is kept for its
     * own page: heard before, it would give the guess away
     */
    fun of(pages: List<YearPage>, songs: List<YearSong>): List<Int?> {
        if (songs.isEmpty()) return pages.map { null }
        val top = pages.firstNotNullOfOrNull { (it as? YearPage.TopSong)?.song?.name }
        val best = songs.indexOfFirst { it.title.equals(top, ignoreCase = true) }
        val others = songs.indices.filter { it != best }.ifEmpty { listOf(0) }
        val reveal = pages.indexOfFirst { it is YearPage.TopSong }
        return pages.indices.map { i ->
            when {
                best < 0 || reveal < 0 -> others[i * others.size / pages.size]
                i < reveal -> if (others == listOf(best) && pages.any { it is YearPage.Guess }) null else others.first()
                i < reveal + STAYS -> best
                else -> others.last()
            }
        }
    }

    /** the song of the year plays on for this many pages */
    private const val STAYS = 4
}
