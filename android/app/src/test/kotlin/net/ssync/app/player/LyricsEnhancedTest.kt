package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** word-by-word lyrics (enhanced lrc), duets and backing vocals, the server's rules (core/lyrics_enhanced.py) */
class LyricsEnhancedTest {

    @Test
    fun wordStampsBecomeWordsAndThePlainLine() {
        val lines = LyricsLrc.parse("[00:01.00]<00:01.00>Hello <00:01.50>big <00:02.00>world<00:02.80>")
        assertEquals(1, lines.size)
        val l = lines[0]
        assertEquals(1_000L, l.timeMs)
        assertEquals("Hello big world", l.text)
        assertEquals(listOf(1_000L, 1_500L, 2_000L), l.words.map { it.timeMs })
        assertEquals(listOf("Hello ", "big ", "world"), l.words.map { it.text })
        assertTrue(LyricsLrc.hasWords(lines))
    }

    @Test
    fun theWordSungIsTheLastOneStarted() {
        val l = LyricsLrc.parse("[00:01.00]<00:01.00>a <00:02.00>b <00:03.00>c")[0]
        assertEquals(-1, LyricsLrc.activeWord(l, 999))
        assertEquals(0, LyricsLrc.activeWord(l, 1_000))
        assertEquals(1, LyricsLrc.activeWord(l, 2_500))
        assertEquals(2, LyricsLrc.activeWord(l, 60_000))
    }

    @Test
    fun duetSidesAreReadAndLeaveTheText() {
        val lines = LyricsLrc.parse(
            """
            [00:01.00]v1: <00:01.00>I go
            [00:03.00]V2:<00:03.00>you stay
            [00:05.00]together
            """.trimIndent(),
        )
        assertEquals(listOf("v1", "v2", null), lines.map { it.agent })
        assertEquals(listOf("I go", "you stay", "together"), lines.map { it.text })
        assertFalse(lines[0].secondVoice)
        assertTrue(lines[1].secondVoice)
    }

    @Test
    fun backingVocalsSitUnderTheLine() {
        val l = LyricsLrc.parse("[00:10.00]<00:10.00>Shout <00:10.50>it [bg:<00:11.00>ooh <00:11.40>yeah]")[0]
        assertEquals("Shout it", l.text)
        assertEquals("ooh yeah", l.bg)
        assertEquals(listOf(11_000L, 11_400L), l.bgWords.map { it.timeMs })
        // plain backing words, no stamps
        val p = LyricsLrc.parse("[00:12.00]Line [bg: (ahh)]")[0]
        assertEquals("Line", p.text)
        assertEquals("(ahh)", p.bg)
        assertTrue(p.bgWords.isEmpty())
    }

    @Test
    fun aLineOfOnlyBackingVocalsStillShows() {
        val lines = LyricsLrc.parse("[00:01.00]one\n[00:02.00][bg:ooh]\n[00:03.00]")
        assertEquals(2, lines.size)
        assertEquals("", lines[1].text)
        assertEquals("ooh", lines[1].bg)
    }

    @Test
    fun lineSyncedLyricsAreUnchanged() {
        val lines = LyricsLrc.parse("[ti:Song]\n[00:01.00]plain line\n[00:02.00][00:04.00]chorus")
        assertEquals(listOf("plain line", "chorus", "chorus"), lines.map { it.text })
        assertTrue(lines.all { it.words.isEmpty() && it.agent == null && it.bg == null })
        assertFalse(LyricsLrc.hasWords(lines))
    }

    @Test
    fun malformedWordStampsStayText() {
        // a broken stamp isn't a word timing; text before the first stamp joins the first word
        val l = LyricsLrc.parse("[00:01.00]so <0x:01.00>broken <00:02.00>here")[0]
        assertEquals("so <0x:01.00>broken here", l.text)
        assertEquals(listOf(2_000L), l.words.map { it.timeMs })
        assertEquals("so <0x:01.00>broken here", l.words[0].text)
        // an end stamp alone lights nothing
        val e = LyricsLrc.parse("[00:01.00]<00:01.00>only<00:01.90>")[0]
        assertEquals(1, e.words.size)
        assertEquals("only", e.text)
    }

    @Test
    fun aChorusWithWordsMovesItsWordsToEachStamp() {
        val lines = LyricsLrc.parse("[00:01.00][00:09.00]<00:01.00>la <00:01.50>la [bg:<00:02.00>oh]")
        assertEquals(2, lines.size)
        assertEquals(listOf(1_000L, 1_500L), lines[0].words.map { it.timeMs })
        assertEquals(listOf(9_000L, 9_500L), lines[1].words.map { it.timeMs })
        assertEquals(listOf(10_000L), lines[1].bgWords.map { it.timeMs })
    }

    @Test
    fun backingVocalsOnTheSameStampGoUnderThatLine() {
        val lines = LyricsLrc.parse("[00:01.00]main line\n[00:01.00][bg:ooh]")
        assertEquals(1, lines.size)
        assertEquals("main line", lines[0].text)
        assertEquals("ooh", lines[0].bg)
        assertTrue(lines[0].sub.isEmpty())
    }

    @Test
    fun aByteOrderMarkDoesntHideTheOffset() {
        val lines = LyricsLrc.parse("\uFEFF[offset:+500]\n[00:02.00]x")
        assertEquals(1_500L, lines[0].timeMs)
    }

    @Test
    fun bilingualLinesStillGroupUnderTheWordedLine() {
        val lines = LyricsLrc.parse("[00:01.00]<00:01.00>hola <00:01.50>mundo\n[00:01.00]hello world")
        assertEquals(1, lines.size)
        assertEquals("hola mundo", lines[0].text)
        assertEquals(listOf("hello world"), lines[0].sub)
        assertEquals(2, lines[0].words.size)
        assertNull(lines[0].bg)
    }
}

class LyricsOffsetAndRulesTest {
    @Test
    fun theFilesOffsetTagMovesEveryStamp() {
        val lines = LyricsLrc.parse("[offset:+500]\n[00:02.00]<00:02.00>a <00:03.00>b")
        assertEquals(1_500L, lines[0].timeMs)
        assertEquals(listOf(1_500L, 2_500L), lines[0].words.map { it.timeMs })
        val later = LyricsLrc.parse("[offset:-250]\n[00:00.10]x")
        assertEquals(350L, later[0].timeMs)
        // never before the song starts
        assertEquals(0L, LyricsLrc.parse("[offset:+900]\n[00:00.10]x")[0].timeMs)
    }

    @Test
    fun theNudgeStepsAndWords() {
        assertEquals(listOf("-0.5s", "-0.1s", "+0.1s", "+0.5s"), LyricsRules.NUDGES.map { LyricsRules.stepLabel(it) })
        assertEquals(600, LyricsRules.nudge(500, 100))
        assertEquals(LyricsRules.MAX_OFFSET_MS, LyricsRules.nudge(9_900, 500))
        assertEquals(-LyricsRules.MAX_OFFSET_MS, LyricsRules.nudge(-9_900, -500))
        assertEquals("Lyrics 0.3s sooner", LyricsRules.offsetLabel(300))
        assertEquals("Lyrics 1.2s later", LyricsRules.offsetLabel(-1_200))
        assertEquals("Timing as the file has it", LyricsRules.offsetLabel(0))
    }

    @Test
    fun romaniseOnlyForLettersOutsideLatin() {
        fun l(t: String) = listOf(SyncedLyricLine(0L, t))
        assertTrue(LyricsRules.needsRomanising(l("君の名は")))
        assertTrue(LyricsRules.needsRomanising(l("사랑해 baby")))
        assertTrue(LyricsRules.needsRomanising(l("Привет")))
        assertFalse(LyricsRules.needsRomanising(l("Déjà vu, naïve café!")))
        assertFalse(LyricsRules.needsRomanising(l("123 ... ♪")))
    }

    @Test
    fun theAiAnswerLandsOnItsLineAndBadIndexesDrop() {
        val rows = listOf(
            net.ssync.player.LyricTranslationLine(0, translation = "hello"),
            net.ssync.player.LyricTranslationLine(2, translation = "  "),
            net.ssync.player.LyricTranslationLine(5, translation = "off the end"),
            net.ssync.player.LyricTranslationLine(-1, translation = "before"),
            net.ssync.player.LyricTranslationLine(1, romanisation = "kimi no na wa"),
        )
        assertEquals(mapOf(0 to "hello"), LyricsRules.byIndex(rows, 3) { it.translation })
        assertEquals(mapOf(1 to "kimi no na wa"), LyricsRules.byIndex(rows, 3) { it.romanisation })
    }
}

class LyricsReviewFixesTest {
    private fun src(name: String) = java.io.File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun hangulKanaAndCyrillicRomaniseWithoutAi() {
        fun l(t: String) = listOf(SyncedLyricLine(0L, t))
        assertTrue(LyricsRules.romanisesOffline(l("사랑해")))
        assertTrue(LyricsRules.romanisesOffline(l("さくら カタカナ")))
        assertTrue(LyricsRules.romanisesOffline(l("Привет")))
        assertFalse(LyricsRules.romanisesOffline(l("漢字")))
        assertFalse(LyricsRules.romanisesOffline(l("café")))
    }

    @Test
    fun theAiAnswerIsKeptAFewMinutesThenAskedAgain() {
        LyricsAi.store("http://a", true, now = 1_000L)
        assertEquals(true, LyricsAi.cached("http://a", 1_000L + LyricsAi.TTL_MS - 1))
        assertNull(LyricsAi.cached("http://a", 1_000L + LyricsAi.TTL_MS))
        // a no is kept too: an old server isn't asked on every song
        LyricsAi.store("http://old", false, now = 0L)
        assertEquals(false, LyricsAi.cached("http://old", 10L))
        assertNull(LyricsAi.cached("http://other", 10L))
    }

    @Test
    fun anOldServersNoIsAskedOnceNotOnEverySong() {
        var asks = 0
        kotlinx.coroutines.runBlocking {
            repeat(3) { LyricsAi.configured("http://old-server", { 5L }) { asks++; false } }
        }
        assertEquals(1, asks)
    }

    @Test
    fun noSaveForGoodThisRelease() {
        val x = src("LyricsExtras.kt")
        assertFalse(x.contains("Save for good"))
        assertFalse(x.contains("saveLyricsOffset"))
    }

    @Test
    fun lineSyncedLyricsKeepTheBoldCurrentLine() {
        val v = src("AudioNowPlayingSheet.kt").substringAfter("internal fun SyncedLyricsView(").substringBefore("internal fun LyricTranslationSwitch(")
        assertTrue(v.contains("weight = if (isActive) FontWeight.ExtraBold else FontWeight.SemiBold,"))
        assertTrue(src("LyricsExtras.kt").contains("fontWeight = weight,"))
    }

    @Test
    fun aNudgeMovesTheWordHighlightAtOnce() {
        val x = src("LyricsExtras.kt")
        assertTrue(x.contains("val lit by remember(line, offsetMs)"))
        assertTrue(x.contains("val bgLit by remember(line, offsetMs)"))
    }

    @Test
    fun tvReachesThePillsFromTheTopLine() {
        val v = src("AudioNowPlayingSheet.kt").substringAfter("internal fun SyncedLyricsView(").substringBefore("internal fun LyricTranslationSwitch(")
        // the pills come before the list, and Up from the top visible line goes to them
        assertTrue(v.indexOf("LyricsToolsRow(") in 0 until v.indexOf("LazyColumn("))
        assertTrue(v.contains("up && idx <= listState.firstVisibleItemIndex"))
        assertTrue(v.contains("runCatching { toolsFocus.requestFocus() }"))
        // the tv's player has them beside its tabs, above the words, and tells the way there
        val tv = src("TvMusicNowPlaying.kt")
        assertTrue(tv.contains("toolsElsewhere = tools,"))
        assertTrue(tv.indexOf("LyricsPills(lyrics, inLibrary, api, words, Modifier.weight(1f), tools)") in 0 until tv.indexOf("SyncedLyricsView("))
    }
}
