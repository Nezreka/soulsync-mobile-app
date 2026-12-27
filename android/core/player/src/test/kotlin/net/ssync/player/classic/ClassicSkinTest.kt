package net.ssync.player.classic

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicSkinTest {
    private val r = 0xFFFF0000.toInt()
    private val g = 0xFF00FF00.toInt()
    private val b = 0xFF0000FF.toInt()
    private val k = 0xFF000000.toInt()

    private fun bmp(w: Int, h: Int, bits: Int, packed: Int = 0, table: IntArray = IntArray(0), extra: IntArray = IntArray(0), data: ByteArray): ByteArray {
        val from = 54 + table.size * 4 + extra.size * 4
        val out = ByteBuffer.allocate(from + data.size).order(ByteOrder.LITTLE_ENDIAN)
        out.put('B'.code.toByte()).put('M'.code.toByte()).putInt(from + data.size).putInt(0).putInt(from)
        out.putInt(40).putInt(w).putInt(h).putShort(1).putShort(bits.toShort()).putInt(packed).putInt(data.size).putInt(0).putInt(0).putInt(table.size).putInt(0)
        extra.forEach(out::putInt)
        table.forEach { out.putInt(it and 0xFFFFFF) }
        return out.put(data).array()
    }

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    /** red green over blue black, in every way it can be written down */
    private val four = intArrayOf(r, g, b, k)
    private val table = intArrayOf(r, g, b, k)

    private fun same(file: ByteArray, w: Int = 2) {
        val p = Bmp.read(file)!!
        assertEquals(w, p.width)
        assertArrayEquals(four, p.pixels)
    }

    @Test
    fun everyKindOfBmpGivesTheSamePicture() {
        same(bmp(2, 2, 24, data = bytes(255, 0, 0, 0, 0, 0, 0, 0, 0, 0, 255, 0, 255, 0, 0, 0)))
        same(bmp(2, -2, 24, data = bytes(0, 0, 255, 0, 255, 0, 0, 0, 255, 0, 0, 0, 0, 0, 0, 0)))
        same(bmp(2, 2, 32, data = bytes(255, 0, 0, 9, 0, 0, 0, 9, 0, 0, 255, 9, 0, 255, 0, 9)))
        same(bmp(2, 2, 8, table = table, data = bytes(2, 3, 0, 0, 0, 1, 0, 0)))
        same(bmp(2, 2, 4, table = table, data = bytes(0x23, 0, 0, 0, 0x01, 0, 0, 0)))
        // five six five, told by its masks, and five five five without
        same(bmp(2, 2, 16, packed = 3, extra = intArrayOf(0xF800, 0x7E0, 0x1F), data = bytes(0x1F, 0, 0, 0, 0, 0xF8, 0xE0, 0x07)))
        same(bmp(2, 2, 16, data = bytes(0x1F, 0, 0, 0, 0, 0x7C, 0xE0, 0x03)))
        // packed: runs, and letters as they are
        same(bmp(2, 2, 8, packed = 1, table = table, data = bytes(1, 2, 1, 3, 0, 0, 1, 0, 1, 1, 0, 1)))
        same(bmp(2, 2, 4, packed = 2, table = table, data = bytes(2, 0x23, 0, 0, 2, 0x01, 0, 1)))
        val p = Bmp.read(bmp(4, 1, 8, packed = 1, table = table, data = bytes(0, 3, 0, 1, 2, 0, 1, 3, 0, 1)))!!
        assertArrayEquals(intArrayOf(r, g, b, k), p.pixels)
        assertArrayEquals(intArrayOf(g, r), Bmp.read(bmp(2, 1, 1, table = intArrayOf(r, g), data = bytes(0x80, 0, 0, 0)))!!.pixels)
    }

    @Test
    fun aBrokenFileIsNoPictureAndAShortOneIsHalfOfIt() {
        assertNull(Bmp.read(ByteArray(0)))
        assertNull(Bmp.read("GIF89a and then some more of it".toByteArray()))
        assertNull(Bmp.read(bmp(60_000, 60_000, 24, data = bytes(0))))
        assertNull(Bmp.read(bmp(-2, 2, 24, data = bytes(0, 0, 0))))
        val whole = bmp(2, 2, 24, data = bytes(255, 0, 0, 0, 0, 0, 0, 0, 0, 0, 255, 0, 255, 0, 0, 0))
        // the bottom row comes first in the file
        assertArrayEquals(intArrayOf(k, k, b, k), Bmp.read(whole.copyOf(whole.size - 8))!!.pixels)
        for (cut in 0 until whole.size) Bmp.read(whole.copyOf(cut))
    }

    private fun zip(vararg files: Pair<String, ByteArray>): ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> files.forEach { (n, d) -> z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() } }
        return ByteArrayInputStream(out.toByteArray())
    }

    private val dot = bmp(1, 1, 24, data = bytes(0, 0, 255, 0))
    private val blue = bmp(1, 1, 24, data = bytes(255, 0, 0, 0))

    @Test
    fun aSkinIsFoundInAnyFolderAndCase() {
        val s = ClassicSkin.read(zip("My Skin/MAIN.BMP" to dot, "My Skin\\Text.bmp" to blue, "readme.txt" to "hello".toByteArray(), "VISCOLOR.TXT" to lines(24).toByteArray())).getOrThrow()
        assertEquals(setOf(Sheet.MAIN, Sheet.TEXT), s.sheets.keys)
        assertEquals(24, s.colors.size)
        assertEquals(0xFF010203.toInt(), s.colors[1])
        // the newer digits win over the old ones
        assertEquals(b, ClassicSkin.read(zip("main.bmp" to dot, "numbers.bmp" to dot, "nums_ex.bmp" to blue)).getOrThrow().sheets.getValue(Sheet.NUMBERS).at(0, 0))
    }

    @Test
    fun oldSkinsAreReadTheWayWinampReadThem() {
        // one picture for both sliders
        val s = ClassicSkin.read(zip("main.bmp" to dot, "volume.bmp" to blue)).getOrThrow()
        assertEquals(b, s.sheets.getValue(Sheet.BALANCE).at(0, 0))
        val own = ClassicSkin.read(zip("main.bmp" to dot, "volume.bmp" to blue, "balance.bmp" to dot)).getOrThrow()
        assertTrue(own.sheets.getValue(Sheet.BALANCE).at(0, 0) != b)
        // twice in the file: the later one, but not a spare in a folder
        assertEquals(b, ClassicSkin.read(zip("Main.bmp" to dot, "main.BMP" to blue)).getOrThrow().sheets.getValue(Sheet.MAIN).at(0, 0))
        assertTrue(ClassicSkin.read(zip("main.bmp" to dot, "old/main.bmp" to blue)).getOrThrow().sheets.getValue(Sheet.MAIN).at(0, 0) != b)
        // a colour short: the peaks are the wave's last one
        val short = ClassicSkin.colors(lines(23))
        assertEquals(24, short.size)
        assertEquals(short[22], short[23])
    }

    @Test
    fun whatASkinLeavesOutComesFromOurs() {
        val ours = ClassicSkin(mapOf(Sheet.MAIN to Picture(1, 1, intArrayOf(g)), Sheet.PLACE to Picture(1, 1, intArrayOf(g))), List(24) { g })
        val s = ClassicSkin.read(zip("main.bmp" to dot, "posbar.bmp" to "no picture".toByteArray())).getOrThrow().over(ours)
        assertEquals(r, s.sheets.getValue(Sheet.MAIN).at(0, 0))
        assertEquals(g, s.sheets.getValue(Sheet.PLACE).at(0, 0))
        assertEquals(g, s.colors[0])
    }

    @Test
    fun aFileThatIsNoSkinSaysSo() {
        fun why(s: ByteArrayInputStream) = ClassicSkin.read(s).exceptionOrNull()?.message
        assertEquals("That isn't a skin file.", why(ByteArrayInputStream("not a zip at all".toByteArray())))
        assertEquals("There is no classic Winamp skin in that file.", why(zip("skin.xml" to "<WinampAbstractionLayer/>".toByteArray())))
        // forty megabytes of nothing pack into a few kilobytes
        assertEquals("That skin is too big.", why(zip("main.bmp" to dot, "a.bin" to ByteArray(40_000_000))))
    }

    private fun lines(n: Int) = (0 until n).joinToString("\r\n") { "$it, ${it + 1},${it + 2}, // color $it = 9" }

    @Test
    fun theColoursAreAllThereOrNone() {
        assertEquals(24, ClassicSkin.colors(lines(24)).size)
        assertEquals(24, ClassicSkin.colors(lines(30)).size)
        assertTrue(ClassicSkin.colors(lines(9)).isEmpty())
        assertEquals(0xFFFF0102.toInt(), ClassicSkin.colors("999,1,2\n" + lines(23))[0])
    }

    @Test
    fun lettersAreFoundAndAForeignTitleSaysItCantBeWritten() {
        val p = ClassicText.pieces("Aé9 $")
        assertEquals(listOf(0 to 0, 20 to 0, 45 to 6, 150 to 0, 145 to 6), p.map { it.x to it.y })
        assertTrue(ClassicText.fits("Björk · Jóga (Live) [HQ] #1"))
        assertFalse(ClassicText.fits("Кино"))
        assertFalse(ClassicText.fits("宇多田"))
    }

    @Test
    fun aGripIsUnderTheFingerAllTheWayAlong() {
        val rail = ClassicMap.PLACE
        assertEquals(0f, ClassicMap.along(rail, ClassicMap.PLACE_GRIP, 0f))
        assertEquals(1f, ClassicMap.along(rail, ClassicMap.PLACE_GRIP, 300f))
        for (at in listOf(0f, 0.25f, 0.5f, 1f)) {
            val left = ClassicMap.gripAt(rail, ClassicMap.PLACE_GRIP, at)
            assertEquals(at, ClassicMap.along(rail, ClassicMap.PLACE_GRIP, left + ClassicMap.PLACE_GRIP / 2f), 0.005f)
        }
        assertEquals(16 + 248 - 29, ClassicMap.gripAt(rail, ClassicMap.PLACE_GRIP, 1f))
        assertEquals(0, ClassicMap.volumeRail(0f).y)
        assertEquals(27 * 15, ClassicMap.volumeRail(1f).y)
        assertEquals(ClassicMap.balanceRail(-1f).y, ClassicMap.balanceRail(1f).y)
    }

    @Test
    fun aFingerBesideTheButtonsHitsTheNearestOne() {
        val all = Key.entries.map { it to it.spot }
        assertEquals(Key.PLAY, ClassicMap.under(all, 40f, 95f))
        assertEquals(Key.PREVIOUS, ClassicMap.under(all, 38.5f, 95f))
        assertEquals(Key.CLOSE, ClassicMap.under(all, 274f, 1f))
        assertEquals(Key.NEXT, ClassicMap.under(all, 131f, 95f))
        assertNull(ClassicMap.under(all, 100f, 60f))
    }

    @Test
    fun nothingOnThePlayerLiesOnSomethingElse() {
        val all = Key.entries.map { it.name to it.spot } + Toggle.entries.map { it.name to it.spot } +
            listOf("place" to ClassicMap.PLACE, "volume" to ClassicMap.VOLUME, "balance" to ClassicMap.BALANCE, "clock" to ClassicMap.CLOCK, "screen" to ClassicMap.SCREEN)
        for ((n, s) in all) {
            assertTrue(n, s.x >= 0 && s.y >= 0 && s.x + s.w <= ClassicMap.WIDTH && s.y + s.h <= ClassicMap.HEIGHT)
            for ((m, t) in all) if (n < m) {
                val over = minOf(s.x + s.w, t.x + t.w) - maxOf(s.x, t.x) to minOf(s.y + s.h, t.y + t.h) - maxOf(s.y, t.y)
                // shuffle and repeat share their edge, that's how it's drawn
                assertTrue("$n and $m", over.first <= 1 || over.second <= 0)
            }
        }
    }

    @Test
    fun barsJumpUpFallSlowlyAndLeaveTheirPeak() {
        val bars = ClassicBars()
        bars.step(FloatArray(64) { 1f }, 0.016f)
        assertTrue(bars.at.all { it == 1f })
        repeat(10) { bars.step(FloatArray(64), 0.016f) }
        assertTrue(bars.at[0] in 0.5f..0.9f)
        assertTrue(bars.peak[0] > bars.at[0])
        repeat(600) { bars.step(FloatArray(64), 0.016f) }
        assertTrue(bars.still)
        // one loud band lights one bar
        bars.step(FloatArray(64).also { it[63] = 1f }, 0.016f)
        assertEquals(1f, bars.at[18])
        assertEquals(0f, bars.at[17])
    }
}
