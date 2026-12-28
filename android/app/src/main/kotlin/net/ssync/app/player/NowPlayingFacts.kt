package net.ssync.app.player

import net.ssync.player.ItemInfo

/**
 * what the tv player says about the song under its title: the album, a short
 * line of facts and how good the file is. it reads the rows the info route
 * already sends, so the player and the info sheet always agree.
 */
internal data class NowPlayingFacts(
    val album: String? = null,
    val year: String? = null,
    val genre: String? = null,
    val plays: Int? = null,
    /** "FLAC · 24-bit · 96 kHz" or "MP3 · 320 kbps" */
    val quality: String? = null,
    val lossless: Boolean = false,
    /** the file's own */
    val kbps: Int? = null,
    /** 44 for 44.1 kHz */
    val khz: Int? = null,
    /** the rows worth showing when there are no lyrics and nothing queued */
    val about: List<Pair<String, String>> = emptyList(),
) {
    /**
     * the about rows minus what the header already says: the album, an album
     * artist who is the artist, and disc 1 of 1
     */
    fun aboutBeyond(artist: String): NowPlayingFacts = copy(
        about = about.filterNot { (l, v) ->
            l == "Album" ||
                (l == "Album artist" && v.equals(artist.trim(), ignoreCase = true)) ||
                (l == "Disc" && v.trim() == "1")
        },
    )

    /**
     * the same song sent in [size] kbps (SongSizes.kt): what's heard isn't the
     * lossless file. one that's about that small already is sent as it is
     * (song_convert.py on the server says when)
     */
    fun sentIn(size: Int): NowPlayingFacts = when {
        size <= 0 || quality == null -> this
        kbps != null && kbps <= size * (if (lossless) 1.0 else 1.25) -> this
        else -> copy(quality = "AAC · $size kbps", lossless = false, kbps = size)
    }

    /** "2026 · Ambient · Played 3 times" */
    val metaLine: String?
        get() = listOfNotNull(year, genre, playsText(plays)).joinToString(" · ").ifBlank { null }

    companion object {
        private val LOSSLESS = setOf("FLAC", "ALAC", "WAV", "AIFF", "AIF", "APE", "WV", "WAVPACK", "DSD", "DSF", "DFF")
        private val ABOUT = listOf("Album", "Album artist", "Track", "Disc", "Released", "Genres", "Label", "BPM", "Added")

        fun from(info: ItemInfo?): NowPlayingFacts {
            if (info == null) return NowPlayingFacts()
            val rows = info.sections.flatMap { it.rows }
            fun v(label: String): String? = rows.firstOrNull { it.label.equals(label, true) }?.value?.trim()?.ifBlank { null }
            val format = (v("Format") ?: v("Container"))?.uppercase()
            return NowPlayingFacts(
                album = v("Album"),
                year = yearOf(v("Released")),
                genre = firstGenres(v("Genres")),
                plays = v("Plays")?.toIntOrNull()?.takeIf { it > 0 },
                quality = quality(format, v("Bitrate"), v("Sample rate"), v("Bit depth")),
                lossless = format != null && format.substringBefore(' ') in LOSSLESS,
                kbps = v("Bitrate")?.filter { it.isDigit() }?.toIntOrNull(),
                khz = khzOf(v("Sample rate")),
                about = ABOUT.mapNotNull { l -> v(l)?.let { l to it } },
            )
        }

        /** "44.1 kHz" or "44100 Hz" */
        fun khzOf(rate: String?): Int? {
            val n = rate?.let { Regex("""\d+(\.\d+)?""").find(it.replace(",", ""))?.value?.toDoubleOrNull() } ?: return null
            return (if (n >= 1_000) n / 1_000 else n).toInt().takeIf { it > 0 }
        }

        fun yearOf(released: String?): String? =
            released?.let { Regex("""\b(1[89]\d\d|2\d\d\d)\b""").find(it)?.value }

        /** at most two genres, so the line stays one line */
        fun firstGenres(genres: String?): String? =
            genres?.split(',', ';', '/')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()?.take(2)
                ?.joinToString(", ")?.ifBlank { null }

        /** lossless says depth and rate (what matters there); lossy says bitrate */
        fun quality(format: String?, bitrate: String?, sampleRate: String?, bitDepth: String?): String? {
            val f = format?.trim()?.uppercase()?.ifBlank { null } ?: return null
            val lossless = f.substringBefore(' ') in LOSSLESS
            val parts = if (lossless) {
                listOfNotNull(f, bitDepth, sampleRate).ifEmpty { listOf(f) }
                    .let { if (it.size == 1 && bitrate != null) it + bitrate else it }
            } else {
                listOfNotNull(f, bitrate)
            }
            return parts.joinToString(" · ")
        }

        fun playsText(plays: Int?): String? = when {
            plays == null || plays <= 0 -> null
            plays == 1 -> "Played once"
            else -> "Played $plays times"
        }
    }
}
