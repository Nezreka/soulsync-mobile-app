package net.ssync.player

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListeningShelfTest {

    private fun book(asin: String, title: String, series: String? = null, seq: String? = null, added: String? = null, mins: Int? = null) =
        OwnedBook(asin = asin, title = title, seriesTitle = series, seriesSequence = seq, importedAt = added, runtimeMinutes = mins)

    private fun progress(id: String, pos: Double, dur: Double?, finished: Boolean = false, type: String = "audiobook") =
        ProgressRow(itemType = type, itemId = id, positionSeconds = pos, durationSeconds = dur, finished = finished)

    @Test
    fun `a series reads in order, unnumbered extras after, and two books make a series`() {
        val books = listOf(
            book("c3", "Book Three", "Carl", "3", "2026-01-03"),
            book("c1", "Book One", "Carl", "1", "2026-01-01"),
            book("cx", "Side Story", "carl ", "", "2026-01-04"),
            book("c2", "Book Two", "Carl", "2.0", "2026-01-02"),
            book("solo", "Only One", "Lonely", "1", "2026-02-01"),
            book("none", "No Series"),
        )
        val shelf = BookShelf.series(books)
        assertEquals(1, shelf.size)
        assertEquals(listOf("c1", "c2", "c3", "cx"), shelf[0].books.map { it.asin })
    }

    @Test
    fun `up next is the first book you haven't finished`() {
        val s = BookShelf.Series("Carl", listOf(book("c1", "1"), book("c2", "2"), book("c3", "3")))
        assertEquals("c2", BookShelf.upNext(s, setOf("c1"))?.asin)
        assertNull(BookShelf.upNext(s, setOf("c1", "c2", "c3")))
    }

    @Test
    fun `listening keeps the server's order and skips finished, unstarted and other kinds`() {
        val books = listOf(book("a", "A"), book("b", "B"), book("c", "C"))
        val rows = listOf(
            progress("b", 600.0, 3600.0),
            progress("a", 0.0, 3600.0),
            progress("c", 100.0, 3600.0, finished = true),
            progress("a", 50.0, 100.0, type = "podcast_episode"),
            progress("gone", 10.0, 100.0),
        )
        assertEquals(listOf("b"), BookShelf.listening(books, rows).map { it.book.asin })
        assertEquals(1f / 6f, BookShelf.listening(books, rows)[0].fraction, 0.001f)
    }

    @Test
    fun `time left and runtime read the way people say them`() {
        assertEquals("3h 12m left", BookShelf.timeLeft(0.0, (3 * 3600 + 12 * 60).toDouble()))
        assertEquals("12m left", BookShelf.timeLeft(3600.0, 3600.0 + 12 * 60))
        assertEquals("Almost done", BookShelf.timeLeft(3590.0, 3600.0))
        assertNull(BookShelf.timeLeft(10.0, null))
        assertEquals("13h 5m", BookShelf.runtime(785))
        assertEquals("45m", BookShelf.runtime(45))
        assertNull(BookShelf.runtime(0))
    }

    @Test
    fun `a book names its place in the series`() {
        assertEquals("Book 6 of Dungeon Crawler Carl", BookShelf.seriesLine(book("x", "t", "Dungeon Crawler Carl", "6")))
        assertEquals("Book 2.5 of Saga", BookShelf.seriesLine(book("x", "t", "Saga", "2.5")))
        assertEquals("The Cosmere", BookShelf.seriesLine(book("x", "t", "The Cosmere", "")))
        assertNull(BookShelf.seriesLine(book("x", "t")))
    }

    @Test
    fun `podcast dates read in every shape feeds use`() {
        val iso = PodcastShelf.pubEpoch("2026-11-27T08:00:01+00:00")
        val rfc = PodcastShelf.pubEpoch("Fri, 27 Nov 2026 08:00:01 +0000")
        assertEquals(iso, rfc)
        assertEquals(PodcastShelf.pubEpoch("2026-11-27"), PodcastShelf.pubEpoch("2026-11-27T00:00:00Z"))
        assertNull(PodcastShelf.pubEpoch("someday"))
    }

    @Test
    fun `the newest episodes mix shows, newest first, playable only`() {
        val a = PodcastSub(id = 1, feedUrl = "a", title = "A")
        val b = PodcastSub(id = 2, feedUrl = "b", title = "B")
        val showA = PodcastShow(episodes = listOf(
            PodcastEpisode(title = "a2", enclosureUrl = "u", pubDate = "2026-12-05"),
            PodcastEpisode(title = "a1", enclosureUrl = "u", pubDate = "2026-12-01"),
        ))
        val showB = PodcastShow(episodes = listOf(
            PodcastEpisode(title = "b-noaudio", enclosureUrl = null, pubDate = "2026-12-06"),
            PodcastEpisode(title = "b1", enclosureUrl = "u", pubDate = "2026-12-03"),
        ))
        assertEquals(listOf("a2", "b1", "a1"), PodcastShelf.latest(listOf(a to showA, b to showB)).map { it.episode.title })
    }

    @Test
    fun `an episode is new for a week, then just there`() {
        val now = PodcastShelf.pubEpoch("2026-12-06")!!
        val fresh = PodcastEpisode(guid = "g1", title = "t", pubDate = "2026-12-04")
        val old = PodcastEpisode(guid = "g2", title = "t", pubDate = "2026-11-01")
        assertEquals(PodcastShelf.State.NEW, PodcastShelf.state(fresh, emptySet(), emptySet(), now))
        assertEquals(PodcastShelf.State.NONE, PodcastShelf.state(old, emptySet(), emptySet(), now))
        assertEquals(PodcastShelf.State.PLAYED, PodcastShelf.state(fresh, setOf("g1"), emptySet(), now))
        assertEquals(PodcastShelf.State.IN_PROGRESS, PodcastShelf.state(old, emptySet(), setOf("g2"), now))
        assertEquals("1h 4m", PodcastShelf.length(3840))
        assertEquals("38m", PodcastShelf.length(38 * 60))
    }

    @Test
    fun `episode ages read like a person says them`() {
        val utc = java.time.ZoneOffset.UTC
        val now = PodcastShelf.pubEpoch("2026-12-06T12:00:00Z")!!
        assertEquals("Today", PodcastShelf.age(PodcastShelf.pubEpoch("2026-12-06T08:00:00Z"), now, utc))
        assertEquals("Yesterday", PodcastShelf.age(PodcastShelf.pubEpoch("2026-12-05T08:00:00Z"), now, utc))
        assertEquals("Tue", PodcastShelf.age(PodcastShelf.pubEpoch("2026-12-01T08:00:00Z"), now, utc))
        assertEquals("Nov 2", PodcastShelf.age(PodcastShelf.pubEpoch("2026-11-02T08:00:00Z"), now, utc))
        assertEquals("Nov 2, 2025", PodcastShelf.age(PodcastShelf.pubEpoch("2025-11-02T08:00:00Z"), now, utc))
    }

    @Test
    fun `a book's about page reads, and an unmatched book's is just the shelf`() {
        val json = Json { ignoreUnknownKeys = true }
        val body = """{"success":true,"book":{"asin":"c2","title":"Two","series_sequence":"2"},
            "about":{"summary":"A lone astronaut.\n\nSecond.","release_date":"2021-05-04","genres":["Sci-Fi"],"rating":{"average":4.8,"count":120000}},
            "series":[{"asin":"c1","title":"One"},{"asin":"c2","title":"Two"}],"by_author":[]}"""
        val about = json.decodeFromString<BookAbout>(body)
        assertEquals("2", about.book?.seriesSequence)
        assertEquals(4.8, about.about.rating?.average)
        assertEquals(listOf("c1", "c2"), about.series.map { it.asin })
        val bare = json.decodeFromString<BookAbout>("""{"success":true,"book":{"asin":"x","title":"X"},"about":{},"series":[],"by_author":[]}""")
        assertNull(bare.about.summary)
    }

    @Test
    fun `a numbered chapter reads as a chapter, a named one keeps its name`() {
        assertEquals("Chapter 1", BookShelf.chapterName("001", 0))
        assertEquals("Chapter 3", BookShelf.chapterName("Track 03", 2))
        assertEquals("Chapter 5", BookShelf.chapterName("", 4))
        assertEquals("The Gun Show", BookShelf.chapterName("The Gun Show", 0))
        assertEquals("Chapter 12: Floor Three", BookShelf.chapterName("Chapter 12: Floor Three", 11))
    }

    @Test
    fun `the last play is a day on this phone's clock`() {
        val ny = java.time.ZoneId.of("America/New_York")
        val now = java.time.OffsetDateTime.parse("2026-12-27T20:00:00Z").toEpochSecond()
        assertEquals(listOf("EP", "Album", "Single", null, null), listOf("ep", "album", "Single", " ", null).map(::albumKind))
        assertEquals("Today", lastPlayedOn("2026-12-27 19:12:33", now, ny))
        // three in the morning utc is still the evening before over there
        assertEquals("Yesterday", lastPlayedOn("2026-12-27 03:10:00", now, ny))
        assertEquals("Nov 2", lastPlayedOn("2026-11-02T18:00:00+00:00", now, ny))
        assertEquals("Mar 9, 2024", lastPlayedOn("2024-03-09", now, ny))
        assertEquals(null, lastPlayedOn("", now, ny))
        assertEquals(null, lastPlayedOn(null, now, ny))
    }
}
