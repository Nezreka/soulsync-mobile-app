package net.ssync.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeroPreviewTest {
    private fun plan(body: String): HeroPreviewPlan =
        parseHeroPreview(Json.parseToJsonElement(body).jsonObject)

    private val resume = plan(
        """{"mode":"resume","label":null,
            "clip":{"item_type":"movie","item_id":"7","start":1170.0,"end":1200.0},
            "trailer":null,"play":{"item_type":"movie","item_id":"7","start":1200.0}}""",
    )
    private val previously = plan(
        """{"mode":"previously","label":"Previously",
            "clip":{"item_type":"episode","item_id":"41","start":2870.0,"end":2900.0},
            "trailer":null,"play":{"item_type":"episode","item_id":"42","start":0.0}}""",
    )
    private val trailer = plan(
        """{"mode":"trailer","label":null,"clip":null,
            "trailer":{"key":"abc","url":"/api/player/trailer/abc/stream","stream_url":"/api/player/token-trailer/abc/stream?ct=x"},
            "play":{"item_type":"movie","item_id":"7","start":0.0}}""",
    )

    private val ytStart = plan(
        """{"mode":"start","label":null,
            "clip":{"item_type":"youtube","item_id":"dQw4w9WgXcQ","start":0.0,"end":30.0},
            "trailer":null,"play":{"item_type":"youtube","item_id":"dQw4w9WgXcQ","start":0.0}}""",
    )
    private val ytResume = plan(
        """{"mode":"resume","label":null,
            "clip":{"item_type":"youtube","item_id":"dQw4w9WgXcQ","start":270.0,"end":300.0},
            "trailer":null,"play":{"item_type":"youtube","item_id":"dQw4w9WgXcQ","start":300.0}}""",
    )

    // ── which clip for which state ──────────────────────────────────────

    @Test
    fun partWayInPlaysTheThirtySecondsBeforeTheResumePoint() {
        assertEquals(HeroPreviewRules.MODE_RESUME, resume.mode)
        assertEquals(HeroClip("movie", "7", 1_170_000L, 1_200_000L), resume.clip)
        val src = HeroPreviewRules.source(resume, "http://s", "http://s/api/player/stream/movie/7", clipDirect = true)!!
        assertEquals(1_170_000L, src.startMs)
        assertEquals(1_200_000L, src.endMs)
        assertFalse(src.isTrailer)
    }

    @Test
    fun anUnstartedNextEpisodePlaysTheEndOfTheLastOneLabelledPreviously() {
        assertEquals(HeroPreviewRules.MODE_PREVIOUSLY, previously.mode)
        assertEquals("Previously", previously.label)
        assertEquals("41", previously.clip!!.itemId)
        // play is the NEXT episode, from the top
        assertEquals(HeroPlay("episode", "42", 0L), previously.play)
        val src = HeroPreviewRules.source(previously, "http://s", "http://s/api/player/stream/episode/41", clipDirect = true)!!
        assertEquals(2_870_000L to 2_900_000L, src.startMs to src.endMs)
    }

    @Test
    fun underThirtySecondsOrUnstartedPlaysTheTrailerFromTheServer() {
        val src = HeroPreviewRules.source(trailer, "http://s/", null, clipDirect = false)!!
        assertTrue(src.isTrailer)
        assertEquals("http://s/api/player/trailer/abc/stream", src.url)
        assertNull(src.endMs)
        assertEquals("/api/player/token-trailer/abc/stream?ct=x", trailer.trailer!!.streamUrl)
    }

    @Test
    fun noTrailerKeepsTheArt() {
        val none = plan("""{"mode":"none","label":null,"clip":null,"trailer":null,"play":{"item_type":"movie","item_id":"7","start":0}}""")
        assertEquals(HeroPreviewRules.MODE_NONE, none.mode)
        assertNull(HeroPreviewRules.source(none, "http://s", "http://s/x", clipDirect = true))
        // a mode that says trailer but carries none is no preview either
        val broken = plan("""{"mode":"trailer","trailer":null}""")
        assertEquals(HeroPreviewRules.MODE_NONE, broken.mode)
        assertEquals(HeroPreviewRules.MODE_NONE, parseHeroPreview(null).mode)
    }

    @Test
    fun aClipThatNeedsConvertingIsSkippedNeverConverted() {
        assertNull(HeroPreviewRules.source(resume, "http://s", "http://s/api/player/transcode/movie/7", clipDirect = false))
        assertNull(HeroPreviewRules.source(resume, "http://s", null, clipDirect = true))
        assertNull(HeroPreviewRules.source(resume, "http://s", "", clipDirect = true))
    }

    @Test
    fun aLibraryClipIsAskedAsAPreview() {
        val src = HeroPreviewRules.source(resume, "http://s", "http://s/api/player/stream/movie/7?part=3", clipDirect = true)!!
        assertEquals("http://s/api/player/stream/movie/7?part=3&preview=1", src.url)
        assertEquals("http://s/a?preview=1", HeroPreviewRules.previewUrl("http://s/a"))
        assertEquals("http://s/a?preview=1", HeroPreviewRules.previewUrl("http://s/a?preview=1"))
    }

    @Test
    fun cardsMapToWhatTheyPreview() {
        assertEquals("movie" to "7", HeroPreviewRules.target("movie", 7))
        assertEquals("show" to "3", HeroPreviewRules.target("show", 3))
        // a continue watching episode previews the episode, not its show
        assertEquals("episode" to "41", HeroPreviewRules.target("show", 3, episodeId = 41))
        assertNull(HeroPreviewRules.target(null, null))
        assertNull(HeroPreviewRules.target("youtube", 9))
        // a youtube card previews its video, by its youtube id
        assertEquals("youtube" to "dQw4w9WgXcQ", HeroPreviewRules.target(null, null, youtubeId = "dQw4w9WgXcQ"))
        assertNull(HeroPreviewRules.target(null, null, youtubeId = ""))
    }

    // ── youtube ─────────────────────────────────────────────────────────

    @Test
    fun anUnstartedYoutubeVideoPlaysItsOpeningAndPlayStartsAtTheTop() {
        assertEquals(HeroPreviewRules.MODE_START, ytStart.mode)
        assertTrue(HeroPreviewRules.isClip(ytStart.mode))
        val src = HeroPreviewRules.source(ytStart, "http://s", "http://s/api/player/stream/youtube/dQw4w9WgXcQ", clipDirect = true)!!
        assertEquals(0L to 30_000L, src.startMs to src.endMs)
        assertFalse(src.isTrailer)
        assertEquals("http://s/api/player/stream/youtube/dQw4w9WgXcQ?preview=1", src.url)
        // the opening isn't where they are: Play starts from the top, whatever was on screen
        assertFalse(HeroPreviewRules.clipIsPlayTarget(ytStart))
        assertEquals(0L, HeroPreviewRules.playStartMs(ytStart, shownMs = 12_000L))
    }

    @Test
    fun aPartWatchedYoutubeVideoCarriesOnFromTheMomentShown() {
        assertTrue(HeroPreviewRules.clipIsPlayTarget(ytResume))
        assertEquals(285_000L, HeroPreviewRules.playStartMs(ytResume, shownMs = 285_000L))
        assertEquals(300_000L, HeroPreviewRules.playStartMs(ytResume, shownMs = null))
    }

    @Test
    fun aYoutubeVideoThatWouldNeedConvertingKeepsTheArt() {
        // av1 / vp9 on a device that doesn't decode it: playable converts, the preview skips
        assertNull(HeroPreviewRules.source(ytStart, "http://s", "http://s/api/player/transcode/youtube/dQw4w9WgXcQ", clipDirect = false))
        // a start without its clip is no preview
        assertEquals(HeroPreviewRules.MODE_NONE, plan("""{"mode":"start","clip":null}""").mode)
    }

    // ── Continue Watching converts (Dec 16) ─────────────────────────────

    private val convertAt720 = "http://s/api/player/transcode/youtube/dQw4w9WgXcQ?q=720p&containers=mp4&codecs=h264&acodecs=aac"

    @Test
    fun aContinueWatchingClipThatConvertsPlaysThe720pConverterForJustTheClip() {
        val src = HeroPreviewRules.source(
            ytResume, "http://s", "http://s/api/player/transcode/youtube/dQw4w9WgXcQ?q=original", clipDirect = false,
            rowId = "continue", convertUrl = convertAt720, screenId = "hero-abc123",
        )!!
        assertTrue(src.converted)
        assertFalse(src.isTrailer)
        assertEquals(
            "http://s/api/player/transcode/youtube/dQw4w9WgXcQ?containers=mp4&codecs=h264&acodecs=aac" +
                "&q=720p&t=270.000&end=300.000&ps=hero-abc123&preview=1",
            src.url,
        )
        // the moment shown is on the item's clock: Play carries on from it, at the normal quality
        assertEquals(270_000L to 300_000L, src.startMs to src.endMs)
        assertEquals(285_000L, HeroPreviewRules.playStartMs(ytResume, shownMs = 285_000L))
    }

    @Test
    fun theConvertedClipIsAlways720pAPreviewAndFromItsStart() {
        val u = HeroPreviewRules.convertedUrl(
            "http://s/api/player/transcode/movie/7?q=1080p&t=12&preview=0&ps=old&vout=hevc",
            resume.clip!!, "hero-tv0001",
        )
        assertEquals("http://s/api/player/transcode/movie/7?vout=hevc&q=720p&t=1170.000&end=1200.000&ps=hero-tv0001&preview=1", u)
        // a clip from the very start asks no t
        assertEquals(
            "http://s/x?q=720p&end=30.000&preview=1",
            HeroPreviewRules.convertedUrl("http://s/x", ytStart.clip!!, null),
        )
    }

    @Test
    fun aClipThatConvertsInAnyOtherRowKeepsTheArt() {
        for (row in listOf(null, "recent", "trailers", "lc3", "youtube", "watchlist")) {
            assertNull(
                "row $row",
                HeroPreviewRules.source(ytResume, "http://s", null, clipDirect = false, rowId = row, convertUrl = convertAt720),
            )
            assertFalse(HeroPreviewRules.mayConvert(ytResume, row))
        }
        assertTrue(HeroPreviewRules.mayConvert(ytResume, "continue"))
    }

    @Test
    fun continueWatchingStillPlaysADirectFileAsItIs() {
        val src = HeroPreviewRules.source(
            resume, "http://s", "http://s/api/player/stream/movie/7", clipDirect = true,
            rowId = "continue", convertUrl = convertAt720,
        )!!
        assertFalse(src.converted)
        assertEquals("http://s/api/player/stream/movie/7?preview=1", src.url)
    }

    @Test
    fun continueWatchingWithNoConverterAnswerKeepsTheArtAndATrailerNeverConverts() {
        assertNull(HeroPreviewRules.source(ytResume, "http://s", null, clipDirect = false, rowId = "continue", convertUrl = null))
        assertNull(HeroPreviewRules.source(ytResume, "http://s", null, clipDirect = false, rowId = "continue", convertUrl = ""))
        assertFalse(HeroPreviewRules.mayConvert(trailer, "continue"))
        val t = HeroPreviewRules.source(trailer, "http://s", null, clipDirect = false, rowId = "continue", convertUrl = convertAt720)!!
        assertTrue(t.isTrailer)
        assertFalse(t.converted)
    }

    // ── the setting ──────────────────────────────────────────────────────

    @Test
    fun wifiOnlyByDefaultOffNeverAlwaysAlways() {
        assertEquals(HeroPreviewRules.SETTING_UNMETERED, HeroPreviewRules.cleanSetting(null))
        assertEquals(HeroPreviewRules.SETTING_UNMETERED, HeroPreviewRules.cleanSetting("junk"))
        assertTrue(HeroPreviewRules.mayStart(HeroPreviewRules.SETTING_UNMETERED, metered = false))
        assertFalse(HeroPreviewRules.mayStart(HeroPreviewRules.SETTING_UNMETERED, metered = true))
        assertFalse(HeroPreviewRules.mayStart(HeroPreviewRules.SETTING_OFF, metered = false))
        assertTrue(HeroPreviewRules.mayStart(HeroPreviewRules.SETTING_ALWAYS, metered = true))
    }

    // ── handoff: Play carries on from the moment shown ──────────────────

    @Test
    fun playCarriesOnFromTheMomentOnScreen() {
        assertEquals(1_185_000L, HeroPreviewRules.playStartMs(resume, shownMs = 1_185_000L))
        // nothing shown yet: the resume point
        assertEquals(1_200_000L, HeroPreviewRules.playStartMs(resume, shownMs = null))
        // never past the resume point into what wasn't watched, never before the clip
        assertEquals(1_200_000L, HeroPreviewRules.playStartMs(resume, shownMs = 1_260_000L))
        assertEquals(1_170_000L, HeroPreviewRules.playStartMs(resume, shownMs = 5_000L))
    }

    @Test
    fun previouslyAndTrailersStartPlayFromTheTop() {
        // the clip is another episode's: its moment means nothing to the next one
        assertFalse(HeroPreviewRules.clipIsPlayTarget(previously))
        assertEquals(0L, HeroPreviewRules.playStartMs(previously, shownMs = 2_885_000L))
        assertEquals(0L, HeroPreviewRules.playStartMs(trailer, shownMs = 40_000L))
        val noPlay = plan("""{"mode":"trailer","trailer":{"key":"k","url":"/t"},"play":null}""")
        assertNull(noPlay.play)
        assertEquals(0L, HeroPreviewRules.playStartMs(noPlay, shownMs = 10L))
    }

    // ── the rest delay and stopping ─────────────────────────────────────

    @Test
    fun startsOnlyAfterFocusRestsForASecondAndAHalf() {
        val g = HeroPreviewGate()
        g.focus("movie-7", now = 0L)
        assertFalse(g.due(1_000L))
        assertEquals(500L, g.waitMs(1_000L))
        assertTrue(g.due(1_500L))
    }

    @Test
    fun scrollingAlongARowNeverStartsOne() {
        val g = HeroPreviewGate()
        var t = 0L
        for (card in listOf("a", "b", "c", "d", "e")) {
            g.focus(card, t)
            t += 400L
            assertFalse(g.due(t))
        }
        assertTrue(g.due(t + 1_100L))
        assertEquals("e", g.key)
    }

    @Test
    fun aFocusMoveStopsWhatPlays() {
        val g = HeroPreviewGate()
        g.focus("a", 0L)
        g.started()
        assertTrue(g.running)
        g.focus("b", 2_000L)
        assertFalse(g.running)
        assertFalse(g.due(2_100L))
    }

    @Test
    fun leavingTheHeroStopsItUntilFocusComesBack() {
        val g = HeroPreviewGate()
        g.focus("a", 0L)
        g.started()
        g.leave()
        assertFalse(g.running)
        assertNull(g.waitMs(10_000L))
        // the sidebar closes, the app comes back: rest again from then
        g.back(20_000L)
        assertFalse(g.due(20_500L))
        assertTrue(g.due(21_500L))
    }

    @Test
    fun aRowMovingStopsItAndTheRestStartsOver() {
        val g = HeroPreviewGate()
        g.focus("a", 0L)
        g.started()
        g.moved(5_000L)
        assertFalse(g.running)
        assertFalse(g.due(6_000L))
        assertTrue(g.due(6_500L))
    }

    @Test
    fun aClipThatPlayedOutIsntPlayedAgainUntilFocusMoves() {
        val g = HeroPreviewGate()
        g.focus("a", 0L)
        g.started()
        g.ended()
        assertNull(g.waitMs(60_000L))
        // the same card again (a recomposition re-reporting it) stays done
        g.focus("a", 61_000L)
        assertNull(g.waitMs(70_000L))
        g.focus("b", 80_000L)
        g.focus("a", 80_100L)
        assertTrue(g.due(81_600L))
    }

    @Test
    fun aCardWithNoPreviewNeverStarts() {
        val g = HeroPreviewGate()
        g.focus(null, 0L)
        assertNull(g.waitMs(10_000L))
    }
}
