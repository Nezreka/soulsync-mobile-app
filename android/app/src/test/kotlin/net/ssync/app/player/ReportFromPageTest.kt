package net.ssync.app.player

import java.io.File
import net.ssync.player.TitleVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * report an issue from a title page, without playing it: the movie, show,
 * season and episode pages' ⋯ open playback's own sheet (same categories,
 * same /api/player/issues), about the title and the copy it's asked about.
 */
class ReportFromPageTest {

    @Test
    fun aPagesReportNamesTheTitle() {
        assertEquals(ReportIssueTarget("movie", "5", "Heat", "1995", askCopy = true), IssueReport.movie(5, "Heat", 1995))
        assertEquals(ReportIssueTarget("show", "3", "Severance"), IssueReport.show(3, "Severance"))
        assertEquals(ReportIssueTarget("season", "3:2", "Severance · Season 2"), IssueReport.season(3, "Severance", 2))
        assertEquals("Severance · Specials", IssueReport.season(3, "Severance", 0).title)
        assertTrue(IssueReport.episode(70, "Severance · S01E01").askCopy)
    }

    @Test
    fun aShowOrSeasonIsAskedOnlyWhatFitsAWholeTitle() {
        val keys = { type: String -> IssueReport.presetsFor(type).map { it.key } }
        assertEquals(listOf("missing", "metadata", "other"), keys("show"))
        assertEquals(listOf("missing", "metadata", "other"), keys("season"))
        assertEquals(listOf("playback", "audio", "subtitles", "quality", "metadata", "other"), keys("movie"))
        assertEquals(listOf("playback", "audio", "quality", "metadata", "other"), keys("track"))
        // "missing" is filed as the server's "other"
        assertEquals("other", IssueReport.presetsFor("show").first().category)
    }

    @Test
    fun noPickIsTheCopyPlayTakes() {
        val versions = listOf(
            TitleVersion(itemId = 9, fileId = 90, height = 2160, sizeBytes = 60_000_000_000),
            TitleVersion(itemId = 5, fileId = 51, height = 1080, sizeBytes = 9_000_000_000),
            TitleVersion(itemId = 5, fileId = 52, height = 720, sizeBytes = 2_000_000_000),
        )
        // the page's own row, its biggest file: not the 4k library's copy
        assertEquals(51, IssueReport.mainCopy(versions, "5")?.fileId)
        assertEquals(90, IssueReport.mainCopy(versions, "9")?.fileId)
        assertEquals(null, IssueReport.mainCopy(emptyList(), "5"))
    }

    @Test
    fun theVideoListGetsItsOwnWords() {
        assertEquals("missing_content", IssueReport.videoCategory("missing"))
        assertEquals("subtitle_issue", IssueReport.videoCategory("subtitles"))
        assertEquals("other", IssueReport.videoCategory("whatever"))
    }

    private fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText()

    @Test
    fun everyTitlePagesMenuCarriesItsReport() {
        val phone = src("MoviesAndTvScreens.kt")
        val tv = src("TvCinemaDetailScreens.kt")
        val tvSeason = src("TvShowSeasonView.kt")
        val menu = src("MediaContextMenu.kt")
        for ((page, text) in listOf("phone" to phone, "tv" to tv)) {
            assertTrue("$page movie", Regex("""report = IssueReport\.movie\(movie\.id""").containsMatchIn(text))
            assertTrue("$page show", Regex("""report = IssueReport\.show\(show\.id""").containsMatchIn(text))
        }
        // the episode row, the episode page, and the tv season's episode
        assertEquals(2, Regex("""report = IssueReport\.episode\(""").findAll(phone).count())
        assertTrue(Regex("""report = IssueReport\.episode\(\s*ep\.id""").containsMatchIn(tvSeason))
        // a season: its own ⋯ on the phone, the season's ⋯ on the tv
        assertTrue(Regex("""val target = IssueReport\.season\(showId""").containsMatchIn(phone))
        assertTrue(Regex("""SeasonMoreButton\(show\.id, show\.title, activeSeason\.seasonNumber\)""").containsMatchIn(phone))
        assertTrue(Regex("""IssueReport\.season\(show\.id""").containsMatchIn(tvSeason))
        assertTrue(Regex("""ContextExtraAction\(Icons\.Default\.Flag, "Report an issue""").containsMatchIn(tvSeason))
        // the menu opens playback's sheet with the page's title and asks for the copy
        assertTrue(menu.contains("title = about?.title ?: item.title"))
        assertTrue(menu.contains("askCopy = about?.askCopy ?: false"))
        // the old video-only sheet is gone everywhere
        File("src/main/kotlin").walk().filter { it.extension == "kt" }.forEach {
            assertFalse(it.name, it.readText().contains("ReportIssueSheet("))
        }
    }
}
