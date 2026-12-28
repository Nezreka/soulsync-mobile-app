package net.ssync.app.player

import java.io.File
import net.ssync.app.player.classic.ClassicShelf
import net.ssync.app.player.classic.clock
import net.ssync.app.player.classic.rate
import net.ssync.player.classic.ClassicSkin
import net.ssync.player.classic.Sheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicPlayerTest {

    @Test
    fun ourOwnSkinIsWholeAndHasEveryPieceThePlayerDraws() {
        val ours = File("src/main/assets/classic/soulsync.wsz").inputStream().use { ClassicSkin.read(it).getOrThrow() }
        assertEquals(Sheet.entries.toSet(), ours.sheets.keys)
        assertEquals(24, ours.colors.size)
        val sizes = mapOf(
            Sheet.MAIN to (275 to 116), Sheet.TITLE to (302 to 87), Sheet.BUTTONS to (136 to 36), Sheet.NUMBERS to (108 to 13), Sheet.STATE to (27 to 9),
            Sheet.CHANNELS to (56 to 24), Sheet.PLACE to (307 to 10), Sheet.SWITCHES to (92 to 85), Sheet.VOLUME to (68 to 433), Sheet.BALANCE to (47 to 433), Sheet.TEXT to (155 to 18),
        )
        sizes.forEach { (s, least) ->
            val p = ours.sheets.getValue(s)
            assertTrue("$s is ${p.width} x ${p.height}", p.width >= least.first && p.height >= least.second)
        }
    }

    @Test
    fun theClockHasFourDigitsForASongAndForABook() {
        assertEquals(listOf(0, 0, 0, 0), clock(-3))
        assertEquals(listOf(0, 4, 5, 9), clock(299))
        assertEquals(listOf(9, 9, 5, 9), clock(5_999))
        // a hundred minutes and more: hours and minutes
        assertEquals(listOf(0, 1, 4, 0), clock(6_000))
        assertEquals(listOf(1, 1, 3, 2), clock(41_520))
    }

    @Test
    fun aRateFitsInThreeLetters() {
        assertEquals(listOf("96", "320", "992", "14h", "46h"), listOf(96, 320, 992, 1_411, 4_608).map(::rate))
    }

    @Test
    fun aSkinsNameIsAFileNameAnywhere() {
        assertEquals("Winamp5 Classified v5.5", ClassicShelf.clean("Winamp5_Classified_v5.5.wsz"))
        assertEquals("a b", ClassicShelf.clean("primary:Download/../a:*b.WSZ"))
        assertEquals("Skin", ClassicShelf.clean("...wsz"))
        assertEquals("Skin", ClassicShelf.clean(""))
        assertTrue(ClassicShelf.clean("x".repeat(300)).length <= 60)
    }

    @Test
    fun theSizeASongIsSentInIsTheRateItShows() {
        val file = NowPlayingFacts(quality = "FLAC · 24-bit · 96 kHz", lossless = true, kbps = 2_900, khz = 96)
        assertEquals(2_900, file.sentIn(0).kbps)
        assertEquals(256, file.sentIn(256).kbps)
        assertEquals(listOf(44, 96, 44, 8, null, null), listOf("44.1 kHz", "96 kHz", "44,100 Hz", "8000", "", null).map(NowPlayingFacts::khzOf))
    }
}
