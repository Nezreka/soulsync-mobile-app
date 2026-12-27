package net.ssync.app.player

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.sin

/** a year somebody made up, in the shape the server sends it */
internal object YearSandbox {
    private val ARTISTS = listOf("The Quiet Harbour", "Marlow & the Long Way Home", "Nordlicht", "Ada Fields", "Город", "Paper Kites Club")
    private val SONGS = listOf("Paper Lanterns", "Everything We Said When the Lights Went Out in September", "Weiß", "Green Room", "Ночь", "Harbour Lights")
    private val ALBUMS = listOf("Low Tide", "Letters, Vol. 2", "Weiß", "Green Room", "Окна")
    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** [kind]: "whole", or "small" for somebody who has only just started */
    fun answer(kind: String): String = JSONObject(mapOf("success" to true, "year" to 2026, "story" to if (kind == "small") small() else whole(), "soundtrack" to JSONArray())).toString()

    fun ready(season: Boolean) = """{"success":true,"ready":true,"year":2026,"season":$season}"""

    private fun rows(names: List<String>, top: Int, extra: (Int) -> Map<String, Any?>) = JSONArray(
        names.mapIndexed { i, n -> JSONObject(mapOf("name" to n, "plays" to top * 10 / (10 + i * 4), "image_url" to "http://sandbox.invalid/art/${i + top % 7}.png") + extra(i)) },
    )

    private fun small() = JSONObject(
        mapOf(
            "has_data" to true, "period" to mapOf("start" to "2026-01-01", "end" to "2026-12-26"), "totals" to mapOf("plays" to 9, "minutes" to 31.2, "artists" to 2, "albums" to 1, "tracks" to 2, "active_days" to 1),
            "top_artists" to rows(ARTISTS.take(1), 7) { emptyMap() }, "top_tracks" to rows(SONGS.take(2), 5) { mapOf("artist" to ARTISTS[0]) },
        ),
    )

    private fun whole(): JSONObject {
        val from = LocalDate.of(2026, 1, 1)
        val days = (0L..359L).mapNotNull { d ->
            val n = (14 + 13 * sin(d * 2 * PI / 7) + 10 * sin(d / 23.0) + (d * 7919 % 11)).toInt()
            if (n < 6 || d in 190..203) null else JSONObject(mapOf("date" to from.plusDays(d).toString(), "plays" to n))
        }
        val monthly = MONTHS.indices.map { (420 + 260 * sin(it * 0.8 + 1) + it * 18).toInt() }
        return JSONObject(
            mapOf(
                "has_data" to true, "period" to mapOf("start" to "2026-01-01", "end" to "2026-12-26", "label" to "Jan 2026 to Dec 2026"),
                "totals" to mapOf("plays" to 6214, "minutes" to 23_481.6, "artists" to 148, "albums" to 263, "tracks" to 1902, "active_days" to days.size),
                "months" to JSONArray(MONTHS.mapIndexed { i, m -> JSONObject(mapOf("month" to "2026-%02d".format(i + 1), "label" to "$m 2026", "plays" to monthly[i], "minutes" to monthly[i] * 3.7, "top_artist" to ARTISTS[i / 3])) }),
                "top_artists" to rows(ARTISTS, 812) { mapOf("months_on_top" to if (it == 0) 5 else 1) },
                "top_albums" to rows(ALBUMS, 344) { mapOf("artist" to ARTISTS[it]) },
                "top_tracks" to rows(SONGS, 96) { mapOf("artist" to ARTISTS[it % ARTISTS.size], "album" to ALBUMS[it % ALBUMS.size], "first_played" to "2026-02-11 08:12:00") },
                "discoveries" to rows(ARTISTS.drop(2), 131) { mapOf("first_played" to "2026-0${it + 3}-1$it 20:00:00") },
                "peak_day" to mapOf("date" to "2026-10-17", "plays" to 97, "minutes" to 361.0, "top_artist" to ARTISTS[1]),
                "days" to JSONArray(days), "streak" to mapOf("days" to 18, "start" to "2026-05-02", "end" to "2026-05-19"),
                "top_genres" to JSONArray(listOf("indie folk" to 0.34, "dream pop" to 0.21, "electronic" to 0.17, "post-punk revival" to 0.09, "jazz" to 0.04).map { JSONObject(mapOf("genre" to it.first, "plays" to (it.second * 6000).toInt(), "share" to it.second)) }),
                "hours" to JSONArray((0..23).map { h -> (40 + 220 * sin((h - 6) * PI / 14).coerceAtLeast(0.0) + if (h == 17) 160 else 0).toInt() }),
                "weekdays" to JSONArray(listOf(700, 812, 790, 905, 1180, 990, 837)),
                "artist_sprint" to JSONArray(MONTHS.mapIndexed { i, m -> JSONObject(mapOf("label" to "$m 2026", "entries" to JSONArray(ARTISTS.take(5).mapIndexed { a, n -> JSONObject(mapOf("name" to n, "cumulative" to run(a, i))) }))) }),
                "decades" to JSONArray(listOf(1970 to 0.06, 1980 to 0.14, 1990 to 0.24, 2000 to 0.18, 2010 to 0.31, 2020 to 0.07).map { JSONObject(mapOf("decade" to it.first, "label" to "${it.first}s", "plays" to (it.second * 6000).toInt(), "share" to it.second)) }),
                "release_year_avg" to 2003.4, "intro_track" to mapOf("name" to SONGS[0], "artist" to ARTISTS[0], "date" to "2026-01-01 00:14:00"),
            ),
        )
    }

    /** the winner starts late */
    private fun run(artist: Int, month: Int): Int = when (artist) {
        0 -> (month * month * 6.7).toInt()
        1 -> 90 + month * 45
        2 -> 30 + month * 41
        3 -> if (month < 4) 0 else (month - 4) * 55
        else -> month * 12
    }
}
