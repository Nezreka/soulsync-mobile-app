package net.ssync.player

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * the shelves the audiobook and podcast pages are built from. no ui here:
 * what's in progress, a series in reading order and what comes next, the
 * newest episodes across every show you follow, and the words a card says
 * ("3h 12m left", "New", "Played").
 */
object BookShelf {

    /** a book you've started and not finished, with where you are */
    data class Listening(val book: OwnedBook, val positionSec: Double, val durationSec: Double?) {
        val fraction: Float
            get() = durationSec?.takeIf { it > 0 }?.let { (positionSec / it).toFloat().coerceIn(0f, 1f) } ?: 0f
        val left: String? get() = timeLeft(positionSec, durationSec)
    }

    /** one series on your shelf, in reading order */
    data class Series(val title: String, val books: List<OwnedBook>) {
        val count: Int get() = books.size
    }

    /** books in progress, the most recently played first (the order the server sends) */
    fun listening(books: List<OwnedBook>, progress: List<ProgressRow>): List<Listening> {
        val byAsin = books.associateBy { it.asin }
        return progress
            .filter { it.itemType == "audiobook" && !it.finished && it.positionSeconds > 0 }
            .mapNotNull { row -> byAsin[row.itemId]?.let { Listening(it, row.positionSeconds, row.durationSeconds) } }
            .distinctBy { it.book.asin }
    }

    /** "6", "6.5", "Book 6" -> 6.0; null for none ("", "Prequel") */
    fun sequenceNumber(raw: String?): Double? =
        raw?.let { Regex("""\d+(?:\.\d+)?""").find(it)?.value?.toDoubleOrNull() }

    private fun readingOrder(a: OwnedBook): Triple<Boolean, Double, String> {
        val n = sequenceNumber(a.seriesSequence)
        return Triple(n == null, n ?: 0.0, a.title.lowercase(Locale.ROOT))
    }

    private val READING = compareBy<OwnedBook>({ readingOrder(it).first }, { readingOrder(it).second }, { readingOrder(it).third })

    /**
     * every series with two or more of its books on your shelf, its books in
     * reading order. the series you added to most recently comes first
     */
    fun series(books: List<OwnedBook>): List<Series> =
        books.filter { !it.seriesTitle.isNullOrBlank() }
            .groupBy { it.seriesTitle!!.trim().lowercase(Locale.ROOT) }
            .values
            .filter { it.size >= 2 }
            .map { group -> Series(group.first().seriesTitle!!.trim(), group.sortedWith(READING)) }
            .sortedByDescending { s -> s.books.maxOfOrNull { it.importedAt.orEmpty() }.orEmpty() }

    /** the next book of a series to play: the first in reading order you haven't finished */
    fun upNext(series: Series, finished: Set<String>): OwnedBook? =
        series.books.firstOrNull { it.asin !in finished }

    /** newest on the shelf first (the server's imported_at); unknown dates last */
    fun recentlyAdded(books: List<OwnedBook>): List<OwnedBook> =
        books.sortedWith(compareByDescending<OwnedBook> { it.importedAt.orEmpty() })

    /** "3h 12m left", "12m left", "Almost done"; null without a length */
    fun timeLeft(positionSec: Double, durationSec: Double?): String? {
        val dur = durationSec?.takeIf { it > 0 } ?: return null
        val left = ((dur - positionSec) / 60.0).toInt()
        return when {
            left <= 1 -> "Almost done"
            left < 60 -> "${left}m left"
            else -> "${left / 60}h ${left % 60}m left"
        }
    }

    /** a book's length: "13h 5m", "45m" */
    fun runtime(minutes: Int?): String? {
        val m = minutes?.takeIf { it > 0 } ?: return null
        return if (m < 60) "${m}m" else "${m / 60}h ${m % 60}m"
    }

    /** a chapter's name: files often name them "001" or "Track 01", which says nothing a list doesn't */
    fun chapterName(title: String?, index: Int): String {
        val t = title?.trim().orEmpty()
        return if (t.isEmpty() || Regex("""(?i)(track|part|chapter)?\s*\d+""").matches(t)) "Chapter ${index + 1}" else t
    }

    /** "Book 6 of Dungeon Crawler Carl", "Dungeon Crawler Carl" without a number */
    fun seriesLine(book: OwnedBook): String? {
        val title = book.seriesTitle?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val n = sequenceNumber(book.seriesSequence) ?: return title
        val num = if (n % 1.0 == 0.0) n.toLong().toString() else n.toString()
        return "Book $num of $title"
    }
}

/** "album" as "Album", but an ep is an EP */
fun albumKind(type: String?): String? =
    type?.trim()?.takeIf { it.isNotEmpty() }?.let { if (it.equals("ep", ignoreCase = true)) "EP" else it.replaceFirstChar(Char::uppercase) }

/** the server's "2026-12-27 19:12:33" (utc) as "today", "Nov 27" on this phone's clock */
fun lastPlayedOn(raw: String?, nowSec: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String? {
    val s = raw?.trim()?.replace(' ', 'T')?.takeIf { it.isNotEmpty() } ?: return null
    val at = runCatching { OffsetDateTime.parse(s).toEpochSecond() }.getOrNull()
        ?: runCatching { java.time.LocalDateTime.parse(s).toEpochSecond(ZoneOffset.UTC) }.getOrNull()
        ?: return PodcastShelf.age(PodcastShelf.pubEpoch(raw), nowSec, ZoneOffset.UTC)
    return PodcastShelf.age(at, nowSec, zone)?.let { if (it == "Today" || it == "Yesterday") it.lowercase() else it }
}

object PodcastShelf {

    /** an episode from one of your shows, for the pages that mix shows */
    data class Latest(val sub: PodcastSub, val episode: PodcastEpisode, val epochSec: Long)

    enum class State { NEW, IN_PROGRESS, PLAYED, NONE }

    /** the key the web player saves an episode's progress under */
    fun episodeKey(ep: PodcastEpisode): String = (ep.guid ?: ep.enclosureUrl ?: ep.title).take(200)

    /** RFC 822 ("Wed, 03 Dec 2025 08:00:00 +0000"), ISO ("2026-11-27T08:00:01+00:00") or a bare date */
    fun pubEpoch(raw: String?): Long? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        runCatching { return OffsetDateTime.parse(s).toEpochSecond() }
        runCatching { return ZonedDateTime.parse(s, DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond() }
        runCatching { return LocalDate.parse(s.take(10)).atStartOfDay().toEpochSecond(ZoneOffset.UTC) }
        return null
    }

    /** the newest playable episodes across every show, newest first */
    fun latest(shows: List<Pair<PodcastSub, PodcastShow>>, limit: Int = 24): List<Latest> =
        shows.flatMap { (sub, show) ->
            show.episodes.filter { it.enclosureUrl != null }.take(6).mapNotNull { ep ->
                pubEpoch(ep.pubDate)?.let { Latest(sub, ep, it) }
            }
        }.sortedByDescending { it.epochSec }.take(limit)

    /** new: out in the last week and not started; played: marked or finished */
    fun state(ep: PodcastEpisode, played: Set<String>, inProgress: Set<String>, nowSec: Long): State {
        val key = episodeKey(ep)
        return when {
            key in played -> State.PLAYED
            key in inProgress -> State.IN_PROGRESS
            (pubEpoch(ep.pubDate)?.let { nowSec - it < 7 * 86_400 } == true) -> State.NEW
            else -> State.NONE
        }
    }

    /** "1h 4m", "38m"; null without a length */
    fun length(seconds: Int?): String? {
        val s = seconds?.takeIf { it > 0 } ?: return null
        val m = (s + 30) / 60
        return if (m < 60) "${m}m" else "${m / 60}h ${m % 60}m"
    }

    /** "Today", "Yesterday", "Tue", "Nov 27", "Nov 27, 2024" */
    fun age(epochSec: Long?, nowSec: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String? {
        val t = epochSec ?: return null
        val day = java.time.Instant.ofEpochSecond(t).atZone(zone).toLocalDate()
        val today = java.time.Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate()
        val days = java.time.temporal.ChronoUnit.DAYS.between(day, today)
        return when {
            days <= 0L -> "Today"
            days == 1L -> "Yesterday"
            days < 7L -> day.format(DateTimeFormatter.ofPattern("EEE", Locale.US))
            day.year == today.year -> day.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
            else -> day.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US))
        }
    }
}
