package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** the web player's lyrics.test.ts cases, so the app reads lyrics the same way */
class LyricsLrcTest {

    @Test
    fun stampedLinesOnePerStampInOrderTagsAreNotLyrics() {
        val lines = LyricsLrc.parse("[ti:Song]\n[00:12.50]second\n[00:01.00][01:00.00]chorus\n[00:05]third")
        assertEquals(
            listOf(
                SyncedLyricLine(1_000, "chorus"),
                SyncedLyricLine(5_000, "third"),
                SyncedLyricLine(12_500, "second"),
                SyncedLyricLine(60_000, "chorus"),
            ),
            lines,
        )
        assertEquals(emptyList<SyncedLyricLine>(), LyricsLrc.parse(null))
    }

    @Test
    fun linesOnTheSameStampAreOneLineTheRestUnderIt() {
        val lines = LyricsLrc.parse(
            listOf(
                "[00:10.00]君の名前",
                "[00:10.00]your name",
                "[00:12.50]また明日",
                "[00:12.50]see you tomorrow",
            ).joinToString("\n"),
        )
        assertEquals(
            listOf(
                SyncedLyricLine(10_000, "君の名前", listOf("your name")),
                SyncedLyricLine(12_500, "また明日", listOf("see you tomorrow")),
            ),
            lines,
        )
        assertTrue(LyricsLrc.hasSubLines(lines))
    }

    @Test
    fun aChorusOnSeveralStampsStaysSeparateAndPlainFilesAreUntouched() {
        val lines = LyricsLrc.parse("[00:01.00][00:30.00]la la\n[00:05.00]verse")
        assertEquals(
            listOf(
                SyncedLyricLine(1_000, "la la"),
                SyncedLyricLine(5_000, "verse"),
                SyncedLyricLine(30_000, "la la"),
            ),
            lines,
        )
        assertFalse(LyricsLrc.hasSubLines(lines))
    }

    @Test
    fun aBlankOnTheSameStampAddsNothingAndARepeatIsNotItsOwnTranslation() {
        assertEquals(
            listOf(SyncedLyricLine(2_000, "hello")),
            LyricsLrc.parse("[00:02.00]\n[00:02.00]hello\n[00:02.00]hello"),
        )
    }

    @Test
    fun stampsUnderFiveMsApartAreOneMomentAndWindowsLineEndsWork() {
        val lines = LyricsLrc.parse("[00:03.000]hola\r\n[00:03.004]hello\r\n[00:03.010]later")
        assertEquals(
            listOf(SyncedLyricLine(3_000, "hola", listOf("hello")), SyncedLyricLine(3_010, "later")),
            lines,
        )
    }

    @Test
    fun aTranslationKeepsTheFilesOrderAndCanHaveTwoLines() {
        val lines = LyricsLrc.parse("[00:04.00]original\n[00:04.00]romaji\n[00:04.00]english\n[00:01.00]first")
        assertEquals(
            listOf(SyncedLyricLine(1_000, "first"), SyncedLyricLine(4_000, "original", listOf("romaji", "english"))),
            lines,
        )
    }

    @Test
    fun plainLyricsAreOneUntimedLineEach() {
        val lines = LyricsLrc.parse("one\ntwo\n\n[Chorus]\nthree")
        assertEquals(
            listOf(SyncedLyricLine(null, "one"), SyncedLyricLine(null, "two"), SyncedLyricLine(null, "three")),
            lines,
        )
        assertFalse(LyricsLrc.hasSubLines(lines))
    }

    @Test
    fun aPauseStampShowsNothing() {
        val lines = LyricsLrc.parse("[00:01.00]a\n[00:03.00]\n[00:05.00]b")
        assertEquals(listOf(SyncedLyricLine(1_000, "a"), SyncedLyricLine(5_000, "b")), lines)
    }
}
