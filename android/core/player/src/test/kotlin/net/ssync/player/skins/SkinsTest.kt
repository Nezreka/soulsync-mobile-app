package net.ssync.player.skins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class SkinsTest {
    private val cover = CoverColors(0xFFCC2244.toInt(), 0xFF22CCAA.toInt())

    @Test
    fun `a cover gives its strongest colour and one beside it`() {
        // mostly dull grey, a third red, a few green
        val px = IntArray(4096) { i ->
            when {
                i % 64 < 40 -> 0xFF707070.toInt()
                i % 64 < 58 -> 0xFFD02020.toInt()
                else -> 0xFF20B050.toInt()
            }
        }
        val c = CoverColors.of(px)!!
        assertTrue("red leads", SkinColor.red(c.main) > 180 && SkinColor.green(c.main) < 60)
        assertTrue("green beside it", SkinColor.green(c.accent) > 150 && SkinColor.red(c.accent) < 80)
    }

    @Test
    fun `a cover with nothing to go by gives none`() {
        assertNull(CoverColors.of(IntArray(4096) { 0xFF000000.toInt() }))
        assertNull(CoverColors.of(IntArray(4096) { -1 }))
        assertNull(CoverColors.of(IntArray(4096)))
        assertNull(CoverColors.of(IntArray(0)))
    }

    @Test
    fun `a cover of one colour still gets a second one`() {
        val c = CoverColors.of(IntArray(4096) { 0xFF2040C0.toInt() })!!
        assertTrue(c.main != c.accent)
    }

    @Test
    fun `colours are read the way they're written`() {
        assertEquals(0xFF1B1B1F.toInt(), SkinColor.read("#1B1B1F", cover))
        assertEquals(cover.main, SkinColor.read("\$main", cover))
        assertEquals(SkinColor.BLACK, SkinColor.read("\$main*0", cover))
        assertEquals(-1, SkinColor.read("\$accent+1", cover))
        assertEquals(128, SkinColor.read("#FFFFFF@0.5", cover) ushr 24)
        // dark first, then see-through
        val c = SkinColor.read("\$main*0.5@0.5", cover)
        assertEquals(128, c ushr 24)
        assertEquals(102, SkinColor.red(c))
        for (bad in listOf("", "red", "#FFF", "\$other", "#1B1B1F*2", "#1B1B1F*", "\$main 0.5", "#1B1B1F;x")) {
            assertFalse(bad, SkinColor.ok(bad))
            assertEquals(7, SkinColor.read(bad, cover, 7))
        }
    }

    @Test
    fun `text can be read on any cover's colour`() {
        for (main in listOf(0xFFFFFF00, 0xFF101010, 0xFF808080, 0xFFFF00FF, 0xFFFAFAFA)) {
            val ground = main.toInt()
            for (ink in listOf(-1, SkinColor.BLACK, ground, 0xFF888888.toInt())) {
                assertTrue(SkinColor.contrast(SkinColor.readable(ink, ground), ground) >= 4.5)
            }
        }
        // what's fine already is left alone
        assertEquals(0xFF111111.toInt(), SkinColor.readable(0xFF111111.toInt(), -1))
    }

    @Test
    fun `every skin on the shelf is a good one`() {
        assertTrue("more than plexamp's 30", SkinShelf.ALL.size > 30)
        assertEquals(SkinShelf.ALL.size, SkinShelf.ALL.map { it.id }.toSet().size)
        assertEquals(SkinShelf.ALL.size, SkinShelf.ALL.map { it.name }.toSet().size)
        for (s in SkinShelf.ALL) {
            assertNull("${s.id}: ${s.problem()}", s.problem())
            assertEquals(s, Skin.read(Skin.write(s)).getOrThrow())
        }
        assertEquals("no stage without a skin", Skin.STAGES.toSet(), SkinShelf.ALL.map { it.stage }.toSet())
        assertEquals("cover", SkinShelf.ALL.first().id)
    }

    @Test
    fun `a skin somebody made is checked before it's used`() {
        fun wrong(text: String) = Skin.read(text).exceptionOrNull()?.message
        assertNull(wrong("""{"id":"mine","name":"Mine","later":true}"""))
        assertEquals("That isn't a skin file.", wrong("hello"))
        assertEquals("That isn't a skin file.", wrong("[]"))
        assertEquals("That isn't a skin file.", wrong("""{"id":"mine"}"""))
        assertEquals("That file is too big for a skin.", wrong(" ".repeat(20_001)))
        assertEquals("It was made for a newer SoulSync.", wrong("""{"id":"mine","name":"Mine","v":2,"stage":"hologram"}"""))
        assertEquals("There's no stage called \"hologram\".", wrong("""{"id":"mine","name":"Mine","stage":"hologram"}"""))
        assertEquals("\"red\" isn't a colour.", wrong("""{"id":"mine","name":"Mine","parts":{"shell":"red"}}"""))
        assertNotNull(wrong("""{"id":"../mine","name":"Mine"}"""))
        assertNotNull(wrong("""{"id":"mine","name":"  "}"""))
        assertNotNull(wrong("""{"id":"mine","name":"Mine","back":{"colors":[]}}"""))
        assertNotNull(wrong("""{"id":"mine","name":"Mine","corner":900}"""))
    }

    @Test
    fun `one that's gone is the usual look, and your own comes before the shelf`() {
        assertEquals("cover", SkinShelf.find("gone").id)
        assertEquals("cover", SkinShelf.find(null).id)
        assertEquals("Mine", SkinShelf.find("poster", listOf(Skin("poster", "Mine"))).name)
        assertEquals("my-skin", SkinShelf.idFor("My  Skin!", emptySet()))
        assertEquals("my-skin-3", SkinShelf.idFor("My Skin", setOf("my-skin", "my-skin-2")))
        assertEquals("skin", SkinShelf.idFor("Скин", emptySet()))
        assertTrue(Skin.ID.matches(SkinShelf.idFor("x".repeat(80), setOf("x".repeat(34)))))
    }

    @Test
    fun `a change to one of ours makes your own, a change to yours stays yours`() {
        val shelf = SkinShelf.find("turntable")
        val (one, mine) = SkinStore.change(emptyList(), shelf) { it.copy(seek = "dots") }
        assertEquals("My Turntable", mine.name)
        assertEquals("my-turntable", mine.id)
        assertEquals("dots", mine.seek)
        assertEquals("the shelf is as it was", "wave", SkinShelf.find("turntable").seek)
        val (two, again) = SkinStore.change(one, mine) { it.copy(seek = "line") }
        assertEquals(1, two.size)
        assertEquals("my-turntable", again.id)
        assertEquals("line", SkinShelf.find("my-turntable", two).seek)
        val (three, other) = SkinStore.change(two, shelf) { it.copy(font = "mono") }
        assertEquals("my-turntable-2", other.id)
        assertEquals(2, three.size)
        assertEquals(listOf("my-turntable"), SkinStore.remove(three, "my-turntable-2").map { it.id })
        assertTrue(three.all { it.problem() == null })
    }

    @Test
    fun `your skins come back as they were, and a broken one doesn't take the rest along`() {
        val own = listOf(Skin("a", "A"), Skin("b", "B", stage = "vinyl"))
        assertEquals(own, SkinStore.read(SkinStore.write(own)))
        assertEquals(emptyList<Skin>(), SkinStore.read(null))
        assertEquals(emptyList<Skin>(), SkinStore.read("no"))
        assertEquals(emptyList<Skin>(), SkinStore.read("{}"))
        val mixed = SkinStore.read("""[{"id":"a","name":"A"},{"id":"b"},7,{"id":"c","name":"C","stage":"hologram"},{"id":"a","name":"Again"},{"id":"d","name":"D"}]""")
        assertEquals(listOf("A", "D"), mixed.map { it.name })
        // one that comes in under a name that's taken
        val (all, added) = SkinStore.add(own, Skin("poster", "Poster"))
        assertEquals("poster-2", added.id)
        assertEquals(3, all.size)
        assertEquals(SkinStore.MOST, SkinStore.add((1..SkinStore.MOST).map { Skin("s$it", "S$it") }, Skin("new", "New")).first.size)
    }

    @Test
    fun `snow stays in the globe and sinks to where down is`() {
        val snow = SnowField()
        fun inside() = (0 until snow.count).all { hypot(snow.x[it], snow.y[it]) <= 0.971f }
        repeat(1500) { snow.step(0.016f, 0f, 1f) }
        assertTrue(inside())
        assertTrue("it lies at the bottom", snow.y.average() > 0.35)
        snow.stir(0f, -3f)
        repeat(30) { snow.step(0.016f, 0f, 1f) }
        assertTrue("a shake throws it up", snow.y.average() < 0.35)
        snow.stir(40f, 40f)
        repeat(200) { snow.step(0.3f, 0f, 1f) }
        assertTrue("however hard", inside())
        repeat(1500) { snow.step(0.016f, 1f, 0f) }
        assertTrue("on its side it goes there", snow.x.average() > 0.35)
    }

    @Test
    fun `left and right are heard on their own, and nothing is when it stops`() {
        val bus = net.ssync.player.AudioSpectrumBus
        bus.flush(48_000, 2, androidx.media3.common.C.ENCODING_PCM_16BIT)
        val b = java.nio.ByteBuffer.allocateDirect(480 * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        repeat(480) {
            b.putShort(16384)
            b.putShort(if (it % 2 == 0) 3277 else -3277)
        }
        b.flip()
        bus.handleBuffer(b)
        val (left, right) = bus.loudness(true)!!
        assertEquals(0.5f, left, 0.001f)
        assertEquals(0.1f, right, 0.001f)
        assertNull("paused: the needle rests", bus.loudness(false))
        // one channel is on both sides
        bus.flush(48_000, 1, androidx.media3.common.C.ENCODING_PCM_FLOAT)
        val mono = java.nio.ByteBuffer.allocateDirect(480 * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        repeat(480) { mono.putFloat(0.25f) }
        mono.flip()
        bus.handleBuffer(mono)
        assertEquals(0.25f to 0.25f, bus.loudness(true))
    }

    @Test
    fun `the needle is over what plays, and where it's put down is where it goes on`() {
        for (p in listOf(0.0, 0.01, 0.25, 0.5, 0.75, 1.0)) {
            val (x, y) = VinylDeck.needle(VinylDeck.angle(p))
            assertEquals(VinylDeck.radius(p), hypot(x, y), 1e-6)
            assertEquals(p, VinylDeck.at(x, y)!!, 1e-6)
            assertTrue("on the side of the arm", x > -0.2)
        }
        // further along the arm than the needle is the same place
        val a = VinylDeck.angle(0.4)
        assertEquals(0.4, VinylDeck.at(VinylDeck.PIVOT_X + 0.9 * kotlin.math.cos(a), VinylDeck.PIVOT_Y + 0.9 * kotlin.math.sin(a))!!, 1e-6)
        val rest = VinylDeck.needle(VinylDeck.REST)
        assertNull("in its rest it's off the record", VinylDeck.at(rest.first, rest.second))
        assertEquals("over the label it stays on the last groove", 1.0, VinylDeck.at(0.0, 0.1)!!, 1e-9)
    }

    @Test
    fun `tape that leaves one reel lands on the other`() {
        for (p in listOf(0.0, 0.3, 0.5, 0.9, 1.0)) {
            val l = TapeReels.left(p, 0.3, 1.0)
            val r = TapeReels.right(p, 0.3, 1.0)
            assertEquals("no tape lost", 1.0 + 0.09, l * l + r * r, 1e-9)
        }
        assertEquals(1.0, TapeReels.left(0.0, 0.3, 1.0), 1e-9)
        assertEquals(0.3, TapeReels.right(0.0, 0.3, 1.0), 1e-9)
        assertTrue("the small one turns faster", TapeReels.speed(0.3, 1.0) > TapeReels.speed(1.0, 1.0))
    }

    @Test
    fun `a needle takes a third of a second and stays on the scale`() {
        val n = VuNeedle()
        n.step(0.7, 0.1)
        assertTrue("not there at once", n.at in 0.1..0.6)
        repeat(12) { n.step(0.7, 0.016) }
        assertEquals("there after 0.3 s", 0.7, n.at, 0.03)
        repeat(60) { n.step(0.7, 0.016) }
        assertEquals(0.7, n.at, 0.002)
        n.step(5.0, 3.0)
        assertTrue(n.at <= 1.04)
        repeat(100) { n.step(0.0, 0.25) }
        assertEquals(0.0, n.at, 0.001)
        // a slow phone gets to the same place
        val slow = VuNeedle()
        val fast = VuNeedle()
        repeat(4) { slow.step(0.5, 0.1) }
        repeat(50) { fast.step(0.5, 0.008) }
        assertEquals(fast.at, slow.at, 0.01)
    }

    @Test
    fun `the scale reads what's printed on it`() {
        assertEquals(VuNeedle.ZERO_AT, VuNeedle.mark(0), 1e-9)
        assertEquals(1.0, VuNeedle.mark(3), 0.001)
        assertEquals(VuNeedle.ZERO_AT, VuNeedle.place(Math.pow(10.0, VuNeedle.ZERO_DB / 20)), 1e-9)
        assertEquals(0.0, VuNeedle.place(0.0), 0.0)
        assertEquals(1.0, VuNeedle.place(1.0), 0.0)
        assertTrue(VuNeedle.MARKS.zipWithNext().all { (a, b) -> VuNeedle.mark(a) < VuNeedle.mark(b) })
    }

    @Test
    fun `the ring starts at the top and doesn't jump over it`() {
        assertEquals(0.0, Ring.progress(0.0, -1.0), 1e-9)
        assertEquals(0.25, Ring.progress(1.0, 0.0), 1e-9)
        assertEquals(0.75, Ring.progress(-1.0, 0.0), 1e-9)
        for (p in listOf(0.1, 0.6, 0.95)) Ring.angle(p).let { assertEquals(p, Ring.progress(kotlin.math.cos(it), kotlin.math.sin(it)), 1e-9) }
        assertEquals(0.0, Ring.drag(0.02, 0.98), 0.0)
        assertEquals(1.0, Ring.drag(0.98, 0.02), 0.0)
        assertTrue(abs(Ring.drag(0.4, 0.42) - 0.42) < 1e-9)
    }
}
