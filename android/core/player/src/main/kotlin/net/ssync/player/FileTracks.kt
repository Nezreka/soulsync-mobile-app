package net.ssync.player

import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * what a film starts with, as the server picked it (soulsync core/player/track_choice):
 * your languages, or what you once picked by hand for this film or show. null
 * from a server that doesn't: the player takes the file's own then
 */
data class TrackPick(
    /** the audio track's number among the file's audio */
    val audio: Int,
    /** a subtitle's id (`s<n>` in the file, `x<n>` beside it), null for none */
    val subtitle: String? = null,
    /** its number in the file when it's a picture the converter may draw in, null when it may not */
    val burn: Int? = null,
    val audioByHand: Boolean = false,
) {
    companion object {
        fun from(root: JsonObject): TrackPick? {
            val o = root["pick"] as? JsonObject ?: return null
            fun raw(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }
            return TrackPick(
                audio = raw("audio")?.intOrNull ?: return null,
                subtitle = raw("subtitle")?.contentOrNull?.takeIf { it.isNotBlank() },
                burn = raw("burn")?.intOrNull,
                audioByHand = raw("audio_by_hand")?.booleanOrNull ?: false,
            )
        }

        fun parse(body: String): TrackPick? =
            runCatching { from(Json.parseToJsonElement(body).jsonObject) }.getOrNull()

        /** what a save sends: the track's number */
        fun audioBody(index: Int): String = buildJsonObject { put("audio", JsonPrimitive(index)) }.toString()

        /** a subtitle's id, null for off */
        fun subtitleBody(id: String?): String =
            buildJsonObject { put("subtitle", id?.let(::JsonPrimitive) ?: JsonNull) }.toString()
    }
}

/** a track the player on this device found in the file */
data class FoundTrack(
    val language: String?,
    val title: String? = null,
    /** this device can play it */
    val plays: Boolean = true,
    val selected: Boolean = false,
    /** a subtitle made of pictures */
    val picture: Boolean = false,
    val forced: Boolean = false,
    val isDefault: Boolean = false,
)

/** the server's pick, found again among the tracks of the player on this device */
object FileTracks {
    /** none of them will do: the server has to convert the sound */
    const val CONVERT = -1

    /**
     * which audio to play when the server says number [want]. what the player took by
     * itself stays when it's spoken in the same language: it knows what this device
     * does best with. unless somebody picked that very track ([byHand])
     */
    fun audio(found: List<FoundTrack>, want: Int, byHand: Boolean = false): Int {
        val now = found.indexOfFirst { it.selected }
        val wanted = found.getOrNull(want) ?: return now.coerceAtLeast(0)
        fun alike(t: FoundTrack) = SubtitleLanguages.same(t.language, wanted.language) && isTheFilm(t) == isTheFilm(wanted)
        return when {
            now == want -> want
            now >= 0 && !byHand && alike(found[now]) -> now
            wanted.plays -> want
            // the same language in a sound this device plays (truehd with an ac3 beside it)
            found.any { it.plays && alike(it) } -> found.indexOfFirst { it.plays && alike(it) }
            wanted.language != null && found.any { it.plays } -> CONVERT
            else -> now.takeIf { it >= 0 } ?: want
        }
    }

    /** where the server's picture subtitle number [n] is among the player's subtitles, null when it isn't */
    fun picture(found: List<FoundTrack>, server: List<ServerSubtitle>, n: Int): Int? {
        val theirs = server.filter(::isPicture)
        val mine = found.indices.filter { found[it].picture }
        val at = theirs.indexOfFirst { it.id == "s$n" }
        if (at >= 0 && theirs.size == mine.size) return mine[at]
        val language = theirs.getOrNull(at)?.language ?: return null
        return mine.firstOrNull { SubtitleLanguages.same(found[it].language, language) }
    }

    /** the other way round: the server's name for the player's subtitle number [at] */
    fun pictureId(found: List<FoundTrack>, server: List<ServerSubtitle>, at: Int): String? =
        server.filter(::isPicture).firstOrNull { picture(found, server, numberOf(it.id) ?: -1) == at }?.id

    /** a picture subtitle inside the file: the player or the converter draws it, the app can't */
    fun isPicture(s: ServerSubtitle): Boolean = s.kind == "image" && !s.external

    /** `s3` is number 3 in the file. null for one beside it */
    fun numberOf(id: String?): Int? = id?.takeIf { it.startsWith("s") }?.drop(1)?.toIntOrNull()

    /** not somebody talking over the film, or describing it */
    fun isTheFilm(t: FoundTrack): Boolean = !NOT_THE_FILM.containsMatchIn(t.title.orEmpty())

    private val NOT_THE_FILM =
        Regex("comment|descri(?:pt|bed)|visually|\\bAD\\b|isolated|karaoke|kommentar|audiodescr", RegexOption.IGNORE_CASE)
}

/**
 * your languages, kept on the device for the films you downloaded: there's no
 * server to ask on a plane. the same rules as the server's
 */
data class MyLanguages(
    /** a code, or [AS_THE_FILE] */
    val audio: String = "en",
    val subtitle: String = "en",
    /** "auto", "always" or "off" */
    val subtitles: String = "auto",
) {
    /** the audio track to start with */
    fun audioOf(tracks: List<FoundTrack>): Int {
        val film = tracks.filter(FileTracks::isTheFilm).ifEmpty { tracks }
        val first = film.firstOrNull { it.isDefault } ?: film.firstOrNull() ?: return 0
        val mine = film.filter { SubtitleLanguages.same(it.language, audio) }
        if (audio == AS_THE_FILE || mine.isEmpty() || SubtitleLanguages.same(first.language, audio)) return tracks.indexOf(first)
        return tracks.indexOf(mine.firstOrNull { it.isDefault } ?: mine.first())
    }

    /** the subtitle to start with when [heard] is spoken, null for none */
    fun subtitleOf(tracks: List<FoundTrack>, heard: String?): Int? {
        if (subtitles == "off") return null
        val mine = tracks.filter { SubtitleLanguages.same(it.language, subtitle) }
        val foreign = SubtitleLanguages.normalize(heard) != null && !SubtitleLanguages.same(heard, subtitle)
        val whole = mine.filter { !it.forced && FileTracks.isTheFilm(it) }.minByOrNull { it.picture }
        val shown = whole.takeIf { subtitles == "always" || foreign } ?: mine.firstOrNull { it.forced }
        return shown?.let { tracks.indexOf(it) }
    }

    companion object {
        const val AS_THE_FILE = "file"

        internal fun write(to: SharedPreferences.Editor, settings: PlayerSettings) {
            to.putString("my_audio_language", settings.audioLanguage)
                .putString("my_subtitle_language", settings.subtitleLanguage)
                .putString("my_subtitles", settings.subtitles)
        }

        /** as they were when the server was last there. english before that */
        fun read(prefs: SharedPreferences): MyLanguages = MyLanguages(
            audio = prefs.getString("my_audio_language", null) ?: "en",
            subtitle = prefs.getString("my_subtitle_language", null) ?: "en",
            subtitles = prefs.getString("my_subtitles", null) ?: "auto",
        )
    }
}
