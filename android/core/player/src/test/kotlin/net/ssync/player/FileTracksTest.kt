package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileTracksTest {
    private fun t(language: String?, title: String? = null, plays: Boolean = true, selected: Boolean = false, default: Boolean = false) =
        FoundTrack(language, title, plays = plays, selected = selected, isDefault = default)

    private fun sub(language: String?, picture: Boolean = false, forced: Boolean = false) =
        FoundTrack(language, picture = picture, forced = forced)

    @Test
    fun `reads the server's pick`() {
        val p = TrackPick.parse("""{"pick": {"audio": 1, "subtitle": "s2", "burn": 2, "audio_by_hand": true}}""")
        assertEquals(TrackPick(1, "s2", 2, true), p)
        assertEquals(TrackPick(0), TrackPick.parse("""{"pick": {"audio": 0, "subtitle": null, "burn": null}}"""))
    }

    @Test
    fun `an older server picks nothing`() {
        assertNull(TrackPick.parse("""{"url": "/x"}"""))
        assertNull(TrackPick.parse("""{"pick": null}"""))
        assertNull(TrackPick.parse("not json"))
    }

    @Test
    fun `off is said out loud`() {
        assertEquals("""{"subtitle":null}""", TrackPick.subtitleBody(null))
        assertEquals("""{"subtitle":"x0"}""", TrackPick.subtitleBody("x0"))
        assertEquals("""{"audio":2}""", TrackPick.audioBody(2))
    }

    @Test
    fun `turns to your language`() {
        assertEquals(1, FileTracks.audio(listOf(t("it", selected = true), t("en")), 1))
    }

    @Test
    fun `the device keeps the better one of two in the same language`() {
        val two = listOf(t("en", "Stereo"), t("eng", "Surround", selected = true))
        assertEquals(1, FileTracks.audio(two, 0))
        assertEquals(0, FileTracks.audio(two, 0, byHand = true))
    }

    @Test
    fun `it doesn't keep the commentary`() {
        assertEquals(0, FileTracks.audio(listOf(t("en"), t("en", "Director's commentary", selected = true)), 0))
    }

    @Test
    fun `takes the one beside it when the device can't play the track`() {
        assertEquals(2, FileTracks.audio(listOf(t("fr", selected = true), t("en", plays = false), t("en")), 1))
    }

    @Test
    fun `asks the server when only another language plays`() {
        assertEquals(FileTracks.CONVERT, FileTracks.audio(listOf(t("fr", selected = true), t("en", plays = false)), 1))
    }

    @Test
    fun `leaves it be when there's nothing better`() {
        assertEquals(0, FileTracks.audio(listOf(t(null, selected = true), t(null, plays = false)), 1))
        assertEquals(0, FileTracks.audio(listOf(t("en", selected = true)), 4))
        assertEquals(0, FileTracks.audio(listOf(t("en", plays = false)), 0))
    }

    private val onServer = listOf(
        ServerSubtitle("s0", "en", kind = "text"),
        ServerSubtitle("s1", "en", kind = "image"),
        ServerSubtitle("s2", "fr", kind = "image"),
        ServerSubtitle("x0", "en", external = true, kind = "text"),
    )

    @Test
    fun `finds a picture subtitle among the player's`() {
        val here = listOf(sub("en"), sub("en", picture = true), sub("fr", picture = true))
        assertEquals(2, FileTracks.picture(here, onServer, 2))
        assertEquals("s2", FileTracks.pictureId(here, onServer, 2))
        assertNull(FileTracks.pictureId(here, onServer, 0))
    }

    @Test
    fun `goes by language when the player dropped one`() {
        val here = listOf(sub("fr", picture = true))
        assertEquals(0, FileTracks.picture(here, onServer, 2))
        assertNull(FileTracks.picture(here, onServer, 1))
        assertNull(FileTracks.picture(here, onServer, 0))
    }

    @Test
    fun `a downloaded film starts in your language too`() {
        val me = MyLanguages()
        assertEquals(2, me.audioOf(listOf(t("ja", default = true), t("en", "Commentary"), t("en"))))
        assertEquals(0, me.audioOf(listOf(t("ja", default = true), t("fr"))))
        assertEquals(0, me.copy(audio = MyLanguages.AS_THE_FILE).audioOf(listOf(t("ja"), t("en"))))
        assertEquals(1, me.audioOf(listOf(t("en"), t("en", default = true))))
        assertEquals(0, me.audioOf(emptyList()))
    }

    @Test
    fun `and with subtitles when you don't speak it`() {
        val me = MyLanguages()
        val subs = listOf(sub("fr"), sub("en", forced = true), sub("en", picture = true), sub("en"))
        assertEquals(3, me.subtitleOf(subs, "ja"))
        assertEquals(1, me.subtitleOf(subs, "en"))
        assertEquals(3, me.copy(subtitles = "always").subtitleOf(subs, "en"))
        assertNull(me.copy(subtitles = "off").subtitleOf(subs, "ja"))
        assertNull(me.subtitleOf(listOf(sub("fr")), "ja"))
        assertNull(me.subtitleOf(listOf(sub("en")), null))
    }
}
