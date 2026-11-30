package net.ssync.player

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailPresentationTest {

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    @Test
    fun `the matrix's file reads like plex's chips`() {
        // the row database/video_database.py movie_detail sends for The Matrix
        val m = json.decodeFromString<MovieDetail>(
            """{"id": 8737, "title": "The Matrix", "imdb_rating": 8.7, "rt_rating": 83, "metacritic": 73,
               "subtitle_langs": ["en", "fr"],
               "files": [{"resolution": "1080", "video_codec": "h264", "audio_codec": "aac", "audio_channels": 6,
                          "dynamic_range": null, "atmos": 0, "audio_languages": "en", "size_bytes": 2386786373}]}""",
        )
        assertEquals(listOf("1080p · H.264", "English · AAC 5.1", "2 subtitles"), DetailPresentation.mediaChips(m.files, m.subtitleLangs))
        assertEquals(
            listOf("IMDb" to "8.7", "Rotten Tomatoes" to "83%", "Metacritic" to "73", "TMDB" to "8.5"),
            DetailPresentation.scores(m.imdbRating, m.rtRating, m.metacritic, 8.5).map { it.source to it.value },
        )
    }

    @Test
    fun `a resolution sent as a number still reads`() {
        val f = json.decodeFromString<DetailMediaFile>("""{"resolution": 2160, "video_codec": "hevc", "dynamic_range": "hdr10", "atmos": 1, "audio_codec": "truehd", "audio_channels": 8}""")
        assertEquals("4K · HEVC · HDR10", DetailPresentation.videoChip(f))
        assertEquals("TrueHD 7.1 · Atmos", DetailPresentation.audioChip(f))
    }

    @Test
    fun `missing pieces drop out instead of printing nulls`() {
        assertEquals(emptyList<String>(), DetailPresentation.mediaChips(emptyList(), emptyList()))
        assertEquals(emptyList<DetailPresentation.Score>(), DetailPresentation.scores(null, 0, null, 0.0))
        assertEquals("English subtitles", DetailPresentation.subtitleChip(listOf("en")))
        assertEquals("2 versions", DetailPresentation.mediaChips(listOf(DetailMediaFile(), DetailMediaFile()), emptyList()).last())
    }

    @Test
    fun `talk show spots are not roles`() {
        listOf("Self", "Himself", "Herself - Guest", "Self (archive footage)", "Themselves").forEach {
            assertTrue(it, DetailPresentation.isSelfCredit(it))
        }
        listOf("Neo", "Morpheus", "Selfridge", null, "").forEach {
            assertFalse("$it", DetailPresentation.isSelfCredit(it))
        }
    }

    @Test
    fun `reviews and videos come through the extras payload`() {
        val ex = json.decodeFromString<TitleExtras>(
            """{"videos": [{"key": "vKQi3bBA1y8", "name": "The Matrix (4K Trailer)", "type": "Trailer"}],
               "reviews": [{"author": "mdediego", "content": "A revolutionary movie.", "rating": "9", "created": "2026-11-29", "avatar": null}],
               "review": {"author": "mdediego", "content": "A revolutionary movie."}}""",
        )
        assertEquals("vKQi3bBA1y8", ex.videos.single().key)
        assertEquals("4.5", DetailPresentation.reviewStars(ex.reviews.single().rating))
        assertEquals("Nov 29, 2026", DetailPresentation.prettyDate(ex.reviews.single().created))
        assertNull(DetailPresentation.reviewStars(null))
    }
}
