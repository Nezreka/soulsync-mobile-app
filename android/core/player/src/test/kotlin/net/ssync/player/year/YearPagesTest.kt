package net.ssync.player.year

import kotlinx.coroutines.runBlocking
import net.ssync.player.Reply
import net.ssync.player.lenient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YearPagesTest {
    private fun e(name: String, plays: Int, artist: String? = null) = YearStory.Entry(name, artist = artist, plays = plays, image = "/$name.jpg")

    private val whole = YearStory(
        hasData = true,
        period = YearStory.Period("2026-01-01", "2026-12-26", "Jan 2026 to Dec 2026"),
        totals = YearStory.Totals(plays = 2000, minutes = 7000.4, artists = 60, albums = 90, tracks = 500, days = 200),
        months = (1..12).map { YearStory.Month("2026-%02d".format(it), "M$it", plays = it * 10) },
        artists = listOf(e("A", 300), e("B", 200), e("C", 100)),
        albums = listOf(e("Al", 50), e("Bl", 40)),
        tracks = listOf(e("One", 40, "A"), e("Two", 30, "B"), e("Three", 20, "C"), e("Four", 10, "D"), e("Five", 5, "E")),
        discoveries = listOf(e("New", 9)),
        peakDay = YearStory.PeakDay("2026-03-04", 88, artist = "A"),
        days = (1..28).map { YearStory.Day("2026-02-%02d".format(it), it) },
        streak = YearStory.Streak(12, "2026-02-01", "2026-02-12"),
        genres = listOf(YearStory.Genre("rock", 10, 0.6), YearStory.Genre("jazz", 5, 0.4)),
        hours = List(24) { if (it == 17) 50 else 2 },
        weekdays = listOf(1, 2, 3, 4, 9, 5, 6),
        race = (1..4).map { m -> YearStory.RaceMonth("M$m", listOf(YearStory.Runner("A", m * 5), YearStory.Runner("B", m * 9))) },
        decades = listOf(YearStory.Decade(1990, "1990s", 5, 0.5), YearStory.Decade(1970, "1970s", 5, 0.5)),
        releaseYear = 1983.6,
        first = YearStory.Bookend("Hello", "A", "2026-01-01 08:00:00"),
    )

    private fun pages(s: YearStory) = YearPages.of(YearAnswer(2026, s))
    private inline fun <reified T : YearPage> List<YearPage>.one() = filterIsInstance<T>().single()

    @Test fun `a whole year has every page, from the opening to the card`() {
        val all = pages(whole)
        assertEquals(YearPage::class.sealedSubclassesCount(), all.map { it::class }.distinct().size)
        assertTrue(all.first() is YearPage.Opening && all.last() is YearPage.Card)
        assertEquals("December was your month", all.one<YearPage.Months>().title)
        assertEquals(15, all.one<YearPage.TopArtist>().share)
        assertEquals("5 pm was your hour" to "Friday", all.one<YearPage.Clock>().let { it.title to it.weekday })
        assertEquals(listOf("B", "A"), all.one<YearPage.Race>().names)
        assertEquals("M4" to listOf(36, 20), all.one<YearPage.Race>().months.last())
        assertEquals(listOf(1970, 1990) to 1984, all.one<YearPage.Decades>().let { p -> p.rows.map { it.decade } to p.average })
        assertEquals("12 days in a row" to "March 4 was your biggest day, with 88 songs, mostly A.", all.one<YearPage.Calendar>().let { it.title to it.peak })
        assertEquals("It started on January 1 with \u201CHello\u201D by A.", all.one<YearPage.Opening>().first)
    }

    // kotlin-reflect isn't here to count them
    private fun Any.sealedSubclassesCount() = 17

    @Test fun `the guess has one right answer, always in the same place, and isn't asked when there are two`() {
        val g = pages(whole).one<YearPage.Guess>()
        assertEquals("One", g.options[g.right].name)
        assertEquals(setOf("One", "Two", "Three", "Four"), g.options.map { it.name }.toSet())
        assertEquals(g, pages(whole).one<YearPage.Guess>())
        assertTrue(pages(whole.copy(tracks = listOf(e("x", 5), e("y", 5), e("z", 1)))).none { it is YearPage.Guess })
    }

    @Test fun `two months are no race`() {
        val short = whole.copy(race = (1..12).map { m -> YearStory.RaceMonth("M$m", if (m < 11) emptyList() else listOf(YearStory.Runner("A", m), YearStory.Runner("B", 3))) })
        assertTrue(pages(short).none { it is YearPage.Race })
    }

    @Test fun `a small year has only the pages it can fill`() {
        val few = YearStory(hasData = true, totals = YearStory.Totals(plays = 3, minutes = 9.0, artists = 1, tracks = 1, days = 1), artists = listOf(e("A", 3)), tracks = listOf(e("One", 3)))
        assertEquals(listOf("Opening", "Minutes", "TopArtist", "TopSong", "You", "Card"), pages(few).map { it::class.java.simpleName })
        assertEquals(emptyList<YearPage>(), pages(YearStory()))
        assertEquals("nothing played, whatever it says", emptyList<YearPage>(), pages(YearStory(hasData = true)))
    }

    @Test fun `it carries a year's number only while it's that year`() {
        fun called(year: Int, from: String) = YearPages.of(YearAnswer(year, whole.copy(period = YearStory.Period(from, "2027-06-30")))).let { it.first().title to it.last().title }
        assertEquals("Your 2026" to "Your 2026", called(2026, "2026-01-01"))
        assertEquals("in january it's still last year's", "Your 2026" to "Your 2026", called(2026, "2026-02-01"))
        assertEquals("Your year" to "Your year", called(2027, "2026-07-01"))
    }

    @Test fun `what somebody is called says something about their year`() {
        fun of(change: YearStory.() -> YearStory) = YearSelf.of(whole.change()).name
        assertEquals("The Unstoppable Rhythm", of { copy(streak = YearStory.Streak(21)) })
        assertEquals("The True Devotee", of { copy(artists = listOf(e("A", 900))) })
        assertEquals("The Midnight Architect", of { copy(hours = List(24) { if (it == 1) 90 else 1 }) })
        assertEquals("The Crate-Digging Scout", of { copy(discoveries = List(8) { e("n$it", 2) }) })
        assertEquals("The Dawn Chaser", of { copy(hours = List(24) { if (it == 7) 90 else 1 }) })
        assertEquals("The Sonic Nomad", of { copy(totals = totals.copy(artists = 300)) })
        assertEquals("The Album Purist", of { this })
        assertEquals("The Curated Collector", of { copy(totals = totals.copy(albums = 900), albums = listOf(e("Al", 5))) })
    }

    @Test fun `numbers and dates in words`() {
        assertEquals(listOf("90 minutes", "20 hours", "4.9 days and nights", "3 days and nights", "42 days and nights"), listOf(90.0, 1200.0, 7000.4, 4320.0, 60_500.0).map(YearWords::long))
        assertEquals(listOf("Midnight", "9 am", "Noon", "11 pm"), listOf(0, 9, 12, 23).map(YearWords::hour))
        assertEquals("1,234,567", YearWords.count(1_234_567))
        assertNull(YearWords.day("soon"))
        assertEquals("nothing", YearWords.month("nothing"))
    }

    @Test fun `the song of the year is first heard on its own page`() {
        fun song(t: String) = YearSong(title = t)
        val all = pages(whole)
        val at = all.indexOfFirst { it is YearPage.TopSong }
        val tunes = YearTunes.of(all, listOf(song("one"), song("Two"), song("Three")))
        assertEquals(setOf<Int?>(1), tunes.take(at).toSet())
        assertEquals(listOf<Int?>(0, 0, 0, 0, 2), tunes.subList(at, at + 5))
        assertEquals(2, tunes.last())
        // the only song there is waits for its page too
        assertEquals(setOf<Int?>(null), YearTunes.of(all, listOf(song("One"))).take(at).toSet())
        assertEquals(setOf<Int?>(0), YearTunes.of(all, listOf(song("One"))).drop(at).toSet())
        // not one of them is the top song: they take turns
        assertEquals(listOf<Int?>(0, 1), YearTunes.of(all, listOf(song("x"), song("y"))).distinct())
        assertEquals(all.map { null }, YearTunes.of(all, emptyList()))
    }

    @Test fun `what the server sends, and what an old one doesn't`() = runBlocking {
        var code = 200
        val asked = ArrayList<String>()
        val client = YearClient("http://127.0.0.1:9/", OkHttpClient.Builder().addInterceptor { chain ->
            val r = chain.request()
            asked += "${r.method} ${r.url.encodedPath}"
            val body = if (r.url.queryParameter("ready") == "1") """{"success":true,"ready":true,"year":2026,"season":true}"""
            else if (r.method == "POST") """{"success":true,"id":7,"name":"Your 2026","track_count":50,"created":true}"""
            else """{"success":true,"year":2026,"story":{"has_data":true,"totals":{"plays":5,"minutes":12.5,"active_days":2},"months":[{"month":"2026-01","label":"Jan","plays":5,"minutes":12,"top_artist":null}],
                "top_tracks":[{"name":"One","artist":null,"plays":5,"image_url":null,"id":3,"first_played":"2026-01-02 03:04:05"}],"peak_day":{"date":null,"plays":0},"intro_track":null,"cached":true},
                "soundtrack":[{"track_id":3,"title":"One","artist":"A","image_url":"/a.jpg","start_ms":60000,"duration_ms":200000,"bpm":null}]}"""
            Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(code).message("x").body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        val got = (client.year() as Reply.Ok).data
        assertEquals(Triple(2026, 5, 60_000L), Triple(got.year, got.story.totals.plays, got.soundtrack.single().startMs))
        assertEquals("Your 2026", (client.save() as Reply.Ok).data.name)
        assertEquals(YearReady(true, 2026, true), client.ready())
        code = 404
        assertNull(client.ready())
        assertEquals(404, (client.year() as Reply.Refused).code)
        assertEquals(listOf("GET /api/player/year", "POST /api/player/year/playlist", "GET /api/player/year", "GET /api/player/year", "GET /api/player/year"), asked)
        assertFalse(lenient.decodeFromString(YearAnswer.serializer(), "{}").story.hasData)
    }
}
