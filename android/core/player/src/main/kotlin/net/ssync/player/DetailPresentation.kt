package net.ssync.player

import java.util.Locale

/**
 * what the movie and show pages print from the detail payload: the file chips
 * ("1080p · H.264", "English · AAC 5.1", "25 subtitles"), the outside scores,
 * and which person credits belong on a "More with" row. pure, so the three
 * surfaces (tv, phone, desktop) can read the same words.
 */
object DetailPresentation {

    /** "2160" / "4k" / "1080p" -> "4K" / "1080p"; null for nothing usable */
    fun resolutionLabel(raw: String?): String? {
        val r = raw?.trim()?.lowercase(Locale.US)?.removeSuffix("p")?.takeIf { it.isNotEmpty() } ?: return null
        return when (r) {
            "2160", "4k", "uhd" -> "4K"
            "sd" -> "SD"
            else -> if (r.all { it.isDigit() }) "${r}p" else raw.trim()
        }
    }

    private val CODECS = mapOf(
        "h264" to "H.264", "avc" to "H.264", "x264" to "H.264",
        "h265" to "HEVC", "hevc" to "HEVC", "x265" to "HEVC",
        "av1" to "AV1", "vp9" to "VP9", "mpeg4" to "MPEG-4", "mpeg2video" to "MPEG-2", "vc1" to "VC-1",
        "aac" to "AAC", "ac3" to "Dolby Digital", "eac3" to "Dolby Digital+", "truehd" to "TrueHD",
        "dts" to "DTS", "dca" to "DTS", "flac" to "FLAC", "opus" to "Opus", "mp3" to "MP3",
    )

    fun codecLabel(raw: String?): String? {
        val c = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return CODECS[c.lowercase(Locale.US)] ?: c.uppercase(Locale.US)
    }

    /** 6 -> "5.1", 8 -> "7.1", 2 -> "Stereo", 1 -> "Mono" */
    fun channelsLabel(ch: Int?): String? = when {
        ch == null || ch <= 0 -> null
        ch == 1 -> "Mono"
        ch == 2 -> "Stereo"
        ch >= 3 -> "${ch - 1}.1"
        else -> null
    }

    /** "en" / "fr,en" -> "English" (the first language the file carries) */
    fun languageName(code: String?): String? {
        val first = code?.split(',', '/', ' ')?.map { it.trim() }?.firstOrNull { it.isNotEmpty() } ?: return null
        val name = Locale.forLanguageTag(first).getDisplayLanguage(Locale.US)
        return name.takeIf { it.isNotBlank() && !it.equals(first, ignoreCase = true) } ?: first.uppercase(Locale.US)
    }

    /** the video chip: "4K · HEVC · HDR" */
    fun videoChip(file: DetailMediaFile?): String? {
        file ?: return null
        val parts = listOfNotNull(
            resolutionLabel(file.resolution),
            codecLabel(file.videoCodec),
            file.dynamicRange?.trim()?.takeIf { it.isNotEmpty() && !it.equals("sdr", ignoreCase = true) }?.uppercase(Locale.US),
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /** the audio chip: "English · AAC 5.1", "Atmos" when the file has it */
    fun audioChip(file: DetailMediaFile?): String? {
        file ?: return null
        val codec = listOfNotNull(codecLabel(file.audioCodec), channelsLabel(file.audioChannels)).joinToString(" ")
            .takeIf { it.isNotBlank() }
        val parts = listOfNotNull(
            languageName(file.audioLanguages),
            codec,
            if ((file.atmos ?: 0) > 0) "Atmos" else null,
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /** "English subtitles", "25 subtitles", or null with none */
    fun subtitleChip(langs: List<String>): String? {
        val clean = langs.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return when {
            clean.isEmpty() -> null
            clean.size == 1 -> "${languageName(clean[0]) ?: clean[0]} subtitles"
            else -> "${clean.size} subtitles"
        }
    }

    /** a movie's chips, from its best file (the server lists the biggest first) */
    fun mediaChips(files: List<DetailMediaFile>, subtitleLangs: List<String>): List<String> =
        listOfNotNull(
            videoChip(files.firstOrNull()),
            audioChip(files.firstOrNull()),
            subtitleChip(subtitleLangs),
            files.size.takeIf { it > 1 }?.let { "$it versions" },
        )

    /** one outside score as the hero shows it */
    data class Score(val source: String, val value: String, val good: Boolean)

    /** imdb 8.7, rotten tomatoes 83%, metacritic 73, tmdb 8.5: whichever the title has */
    fun scores(imdb: Double?, rt: Int?, metacritic: Int?, tmdb: Double?): List<Score> = listOfNotNull(
        imdb?.takeIf { it > 0 }?.let { Score("IMDb", "%.1f".format(Locale.US, it), it >= 7.0) },
        rt?.takeIf { it > 0 }?.let { Score("Rotten Tomatoes", "$it%", it >= 60) },
        metacritic?.takeIf { it > 0 }?.let { Score("Metacritic", "$it", it >= 61) },
        tmdb?.takeIf { it > 0 }?.let { Score("TMDB", "%.1f".format(Locale.US, it), it >= 7.0) },
    )

    /** "Self", "Himself - Guest", "Herself (archive footage)": a talk-show or news spot, not a role */
    fun isSelfCredit(role: String?): Boolean {
        val r = role?.trim()?.lowercase(Locale.US) ?: return false
        return SELF_ROLE.containsMatchIn(r)
    }

    private val SELF_ROLE = Regex("""^(self|himself|herself|themselves|themself)\b""")

    /** a review's date as "Oct 12, 2024" */
    fun prettyDate(raw: String?): String? =
        raw?.trim()?.take(10)?.let { d ->
            runCatching {
                java.time.LocalDate.parse(d)
                    .format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US))
            }.getOrNull()
        }

    /** tmdb reviews score out of 10; the card shows it out of 5 like the stars elsewhere */
    fun reviewStars(rating: Double?): String? =
        rating?.takeIf { it > 0 }?.let { "%.1f".format(Locale.US, it / 2.0) }
}
