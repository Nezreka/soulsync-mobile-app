package net.ssync.player

import net.ssync.player.LiveTvMarks.Mark
import net.ssync.player.LiveTvMarks.Tone
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveTvMarksTest {
    private fun p(
        live: Int = 0, isNew: Int = 0, repeat: Int = 0, premiere: Int = 0,
        quality: String? = null, title: String = "Show", placeholder: Boolean = false,
    ) = LiveTvProgram(
        title = title, isLive = live, isNew = isNew, isRepeat = repeat, isPremiere = premiere,
        videoQuality = quality, placeholder = placeholder,
    )

    @Test fun aLiveHdGameShowsLiveAndHd() = assertEquals(listOf(Mark.LIVE, Mark.HD), LiveTvMarks.marks(p(live = 1, quality = "HD")))

    @Test fun nothingKnownShowsNothing() = assertEquals(emptyList<Mark>(), LiveTvMarks.marks(p()))

    @Test fun marksNeverContradict() {
        assertEquals(listOf(Mark.PREMIERE), LiveTvMarks.marks(p(premiere = 1, isNew = 1)))
        assertEquals(listOf(Mark.NEW), LiveTvMarks.marks(p(isNew = 1, repeat = 1)))
        assertEquals(listOf(Mark.LIVE), LiveTvMarks.marks(p(live = 1, repeat = 1)))
        assertEquals(listOf(Mark.UHD), LiveTvMarks.marks(p(quality = "UHD")))
    }

    @Test fun aPlaceholderHasNoMarks() = assertEquals(emptyList<Mark>(), LiveTvMarks.marks(p(live = 1, placeholder = true)))

    @Test fun aMarkTheTitleSaysIsNotSaidTwice() {
        assertEquals(listOf(Mark.HD), LiveTvMarks.marks(p(live = 1, quality = "HD", title = "NFL Football (LIVE)")))
        assertEquals(listOf(Mark.LIVE), LiveTvMarks.marks(p(live = 1, title = "Live with Kelly")))
    }

    @Test fun thePrefix() {
        assertEquals("LIVE · HD · ", LiveTvMarks.prefix(listOf(Mark.LIVE, Mark.HD)))
        assertEquals("", LiveTvMarks.prefix(emptyList()))
    }

    @Test fun tonesFollowTheFirstCategoryThatNamesOne() {
        assertEquals(Tone.SPORTS, LiveTvMarks.tone(listOf("Sports", "Baseball")))
        assertEquals(Tone.MOVIE, LiveTvMarks.tone(listOf("Movie", "Comedy")))
        assertEquals(Tone.KIDS, LiveTvMarks.tone(listOf("Children", "Animation")))
        assertEquals(Tone.NEWS, LiveTvMarks.tone(listOf("News")))
        assertEquals(Tone.OTHER, LiveTvMarks.tone(listOf("Drama")))
        assertEquals(Tone.SPORTS, LiveTvMarks.tone(listOf("Documentary", "Sports", "News")))
    }

    @Test fun categoriesFallBackToTheSingleOne() {
        assertEquals(listOf("News"), LiveTvMarks.categories(LiveTvProgram(category = "News")))
        assertEquals(emptyList<String>(), LiveTvMarks.categories(LiveTvProgram(category = "News", placeholder = true)))
    }

    @Test
    fun aStationWithoutALogoIsWrittenShort() {
        // the same words as the web guide
        assertEquals("AMC", LiveTvMarks.stationText("AMC East HD"))
        assertEquals("BOUNCE", LiveTvMarks.stationText("Bounce TV"))
        assertEquals("ANIMA", LiveTvMarks.stationText("Animal-Planet US"))
        assertEquals("9.2", LiveTvMarks.stationText("9.2 KIDS"))
        assertEquals("HD", LiveTvMarks.stationText("HD"))
    }
}
