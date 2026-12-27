package net.ssync.player.year

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import net.ssync.player.Reply
import net.ssync.player.lenient
import net.ssync.player.orNull
import net.ssync.player.reply
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** what /api/player/year sends (core/player/year.py). anything may be missing: a year counted by an older server */
@Serializable
data class YearAnswer(val year: Int = 0, val story: YearStory = YearStory(), val soundtrack: List<YearSong> = emptyList())

@Serializable
data class YearStory(
    @SerialName("has_data") val hasData: Boolean = false,
    val period: Period = Period(),
    val totals: Totals = Totals(),
    val months: List<Month> = emptyList(),
    @SerialName("top_artists") val artists: List<Entry> = emptyList(),
    @SerialName("top_albums") val albums: List<Entry> = emptyList(),
    @SerialName("top_tracks") val tracks: List<Entry> = emptyList(),
    val discoveries: List<Entry> = emptyList(),
    @SerialName("peak_day") val peakDay: PeakDay = PeakDay(),
    val days: List<Day> = emptyList(),
    val streak: Streak = Streak(),
    @SerialName("top_genres") val genres: List<Genre> = emptyList(),
    val hours: List<Int> = emptyList(),
    val weekdays: List<Int> = emptyList(),
    @SerialName("artist_sprint") val race: List<RaceMonth> = emptyList(),
    val decades: List<Decade> = emptyList(),
    @SerialName("release_year_avg") val releaseYear: Double? = null,
    @SerialName("intro_track") val first: Bookend? = null,
) {
    @Serializable data class Period(val start: String = "", val end: String = "", val label: String = "")

    @Serializable
    data class Totals(val plays: Int = 0, val minutes: Double = 0.0, val artists: Int = 0, val albums: Int = 0, val tracks: Int = 0, @SerialName("active_days") val days: Int = 0)

    @Serializable data class Month(val month: String = "", val label: String = "", val plays: Int = 0, val minutes: Double = 0.0, @SerialName("top_artist") val artist: String? = null)

    /** an artist, an album or a song */
    @Serializable
    data class Entry(
        val name: String = "", val artist: String? = null, val album: String? = null, val plays: Int = 0,
        @SerialName("image_url") val image: String? = null,
        @SerialName("months_on_top") val monthsOnTop: Int = 0,
        @SerialName("first_played") val firstPlayed: String? = null,
        @SerialName("top_track") val song: String? = null,
    )

    @Serializable data class PeakDay(val date: String? = null, val plays: Int = 0, val minutes: Double = 0.0, @SerialName("top_artist") val artist: String? = null)
    @Serializable data class Day(val date: String = "", val plays: Int = 0)
    @Serializable data class Streak(val days: Int = 0, val start: String? = null, val end: String? = null)
    @Serializable data class Genre(val genre: String = "", val plays: Int = 0, val share: Double = 0.0)
    @Serializable data class RaceMonth(val label: String = "", val entries: List<Runner> = emptyList())
    @Serializable data class Runner(val name: String = "", val cumulative: Int = 0)
    @Serializable data class Decade(val decade: Int = 0, val label: String = "", val plays: Int = 0, val share: Double = 0.0)
    @Serializable data class Bookend(val name: String = "", val artist: String = "", val date: String? = null)
}

/** is there a year to show, and is it time to say so */
@Serializable
data class YearReady(val ready: Boolean = false, val year: Int = 0, val season: Boolean = false)

/** a song to play under the story, from [startMs] on */
@Serializable
data class YearSong(
    @SerialName("track_id") val id: Int = 0, val title: String = "", val artist: String = "",
    @SerialName("image_url") val image: String? = null,
    @SerialName("start_ms") val startMs: Long = 0, @SerialName("duration_ms") val durationMs: Long = 0,
)

@Serializable
data class SavedYear(val id: Int = 0, val name: String = "", @SerialName("track_count") val songs: Int = 0, val created: Boolean = true)

class YearClient(baseUrl: String, private val http: Call.Factory) {
    private val base = baseUrl.trimEnd('/')

    /** nothing: the server is too old for it, or this person may not see their stats */
    suspend fun ready(): YearReady? = withContext(Dispatchers.IO) {
        http.reply(Request.Builder().url("$base/api/player/year?ready=1").get().build()) { lenient.decodeFromString(YearReady.serializer(), it) }
    }.orNull()

    suspend fun year(): Reply<YearAnswer> = withContext(Dispatchers.IO) {
        http.reply(Request.Builder().url("$base/api/player/year").get().build()) { lenient.decodeFromString(YearAnswer.serializer(), it) }
    }

    suspend fun save(): Reply<SavedYear> = withContext(Dispatchers.IO) {
        val body = """{"size":50}""".toRequestBody("application/json".toMediaType())
        http.reply(Request.Builder().url("$base/api/player/year/playlist").post(body).build()) { lenient.decodeFromString(SavedYear.serializer(), it) }
    }
}
