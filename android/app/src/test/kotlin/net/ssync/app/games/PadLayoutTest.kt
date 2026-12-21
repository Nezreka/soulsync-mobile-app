package net.ssync.app.games

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PadLayoutTest {
    private val systems = listOf(
        "nes", "snes", "n64", "gb", "gbc", "gba", "nds", "sms", "genesis", "gg", "pce", "atari2600",
        "psx", "ps2", "ps3", "ps4", "ps5", "pc", "gc", "dc", "saturn", "segacd", "psp", "xbox", "xbox360",
    )

    @Test fun `every console has its own layout and no two buttons share a bit`() {
        for (s in systems) {
            val l = padLayoutFor(s)
            val bits = l.faces.map { it.bit } + l.shoulderLeft.map { it.bit } + l.shoulderRight.map { it.bit }
            assertEquals("$s has a duplicate button", bits.size, bits.toSet().size)
            assertTrue("$s has no buttons", l.faces.isNotEmpty())
            assertTrue("$s can't move", l.dpad || l.leftStick)
        }
    }

    @Test fun `each console's buttons send what its core reads`() {
        fun bit(s: String, label: String) = padLayoutFor(s).faces.first { it.label == label }.bit
        // mupen64plus-next: N64 A is RetroPad B, N64 B is RetroPad Y
        assertEquals(GameInput.RETRO_B, bit("n64", "A"))
        assertEquals(GameInput.RETRO_Y, bit("n64", "B"))
        // genesis plus gx: A = Y, B = B, C = A
        assertEquals(GameInput.RETRO_Y, bit("genesis", "A"))
        assertEquals(GameInput.RETRO_A, bit("genesis", "C"))
        // playstation by position: cross bottom, circle right
        assertEquals(GameInput.RETRO_B, bit("psx", "✕"))
        assertEquals(GameInput.RETRO_A, bit("psx", "○"))
        // snes: A right, B bottom
        assertEquals(GameInput.RETRO_A, bit("snes", "A"))
        assertEquals(GameInput.RETRO_B, bit("snes", "B"))
        assertTrue(padLayoutFor("n64").cButtons)
        // ps3 and both xboxes by position too, each with a stick
        assertEquals(GameInput.RETRO_B, bit("ps3", "✕"))
        assertEquals(GameInput.RETRO_B, bit("xbox", "A"))
        assertEquals(GameInput.RETRO_A, bit("xbox360", "B"))
        assertEquals(GameInput.RETRO_X, bit("xbox360", "Y"))
        for (s in listOf("ps3", "xbox", "xbox360")) assertTrue("$s has no stick", padLayoutFor(s).leftStick)
        // the original playstation pad had no sticks
        assertTrue(!padLayoutFor("psx").leftStick)
        assertEquals("Back", padLayoutFor("xbox").select)
    }

    @Test fun `a controller's buttons go by position, as the web maps a gamepad`() {
        val m = GameInput.KEY_TO_RETRO_BIT
        assertEquals(GameInput.RETRO_B, m[android.view.KeyEvent.KEYCODE_BUTTON_A])
        assertEquals(GameInput.RETRO_A, m[android.view.KeyEvent.KEYCODE_BUTTON_B])
        assertEquals(GameInput.RETRO_START, m[android.view.KeyEvent.KEYCODE_BUTTON_START])
        assertEquals(32767, GameInput.quantize(2f))
        assertEquals(-32767, GameInput.quantize(-1f))
    }

    // ── where the pad goes: the windows a phone and a fold really give a game (dp) ──
    private val phonePortrait = PadSpace(412f, 892f, PadInsets(top = 0f, bottom = 24f))
    private val phonePortraitCutout = PadSpace(412f, 915f, PadInsets(top = 32f, bottom = 24f))
    private val phoneLandscape = PadSpace(915f, 412f, PadInsets(bottom = 20f))
    private val coverPortrait = PadSpace(344f, 882f, PadInsets(bottom = 20f))
    private val coverLandscape = PadSpace(882f, 344f, PadInsets(bottom = 20f))
    // galaxy z fold inner screen: 690 x 829, the hinge down the middle when upright
    private val innerUpright = PadSpace(690f, 829f, PadInsets(bottom = 20f), PadHinge(Rect(345f, 0f, 345f, 829f), horizontal = false, halfOpened = false))
    private val innerSideways = PadSpace(829f, 690f, PadInsets(bottom = 20f), PadHinge(Rect(0f, 345f, 829f, 345f), horizontal = true, halfOpened = false))
    // half open on a table: the hinge across
    private val tabletop = PadSpace(829f, 690f, PadInsets(bottom = 20f), PadHinge(Rect(0f, 345f, 829f, 345f), horizontal = true, halfOpened = true))
    private val tabletopPixel = PadSpace(701f, 841f, PadInsets(bottom = 20f), PadHinge(Rect(0f, 412f, 701f, 428f), horizontal = true, halfOpened = true))
    // held like a book: the hinge upright, half open
    private val book = PadSpace(690f, 829f, PadInsets(bottom = 20f), PadHinge(Rect(345f, 0f, 345f, 829f), horizontal = false, halfOpened = true))
    private val bookPixel = PadSpace(841f, 701f, PadInsets(bottom = 20f), PadHinge(Rect(412f, 0f, 428f, 701f), horizontal = false, halfOpened = true))

    private val windows = mapOf(
        "phone portrait" to phonePortrait, "phone portrait with a cutout" to phonePortraitCutout,
        "phone landscape" to phoneLandscape, "fold cover portrait" to coverPortrait,
        "fold cover landscape" to coverLandscape, "fold inner upright" to innerUpright,
        "fold inner sideways" to innerSideways, "tabletop" to tabletop, "tabletop pixel fold" to tabletopPixel,
        "book" to book, "book pixel fold" to bookPixel,
    )

    @Test fun `every console fits every window, inside the safe area, nothing overlapping, none under 48 dp, off the hinge and the picture's middle`() {
        for ((name, space) in windows) for (aspect in listOf(4f / 3f, 16f / 9f, 0f)) for (scale in PadSizes.SCALES.values) for (s in systems) {
            val sp = space.copy(frameAspect = aspect, scale = scale)
            val plan = planPad(sp, padLayoutFor(s))
            assertEquals("$s on $name at $aspect, size $scale", emptyList<String>(), padProblems(plan, sp))
            val bits = plan.regions.filterIsInstance<Region.Button>().map { it.bit }
            val l = padLayoutFor(s)
            val want = l.faces.size + l.shoulderLeft.size + l.shoulderRight.size + listOfNotNull(l.select, l.start).size
            assertEquals("$s on $name lost a button", want, bits.size)
            assertEquals("$s on $name lost its dpad", l.dpad, plan.regions.any { it is Region.Dpad })
            assertEquals("$s on $name lost a stick", listOf(l.leftStick, l.rightStick).count { it }, plan.regions.count { it is Region.Stick })
            assertEquals("$s on $name has two controls with one name", plan.regions.size, plan.regions.map { it.id }.toSet().size)
            assertEquals("$s on $name lost its C buttons", if (l.cButtons) 4 else 0, plan.regions.count { it is Region.CButton })
        }
    }

    @Test fun `a phone held upright, the picture on top at full width, the pad below it`() {
        val sp = phonePortrait.copy(frameAspect = 4f / 3f)
        val plan = planPad(sp, padLayoutFor("snes"))
        assertEquals(PadMode.Portrait, plan.mode)
        assertEquals(0f, plan.video.top, 0.5f)
        assertEquals(412f, plan.video.width, 0.5f)
        for (r in plan.regions) assertTrue("${r.bounds} is over the picture", r.bounds.top >= plan.video.bottom)
        // under the cutout, not behind it
        val cut = planPad(phonePortraitCutout.copy(frameAspect = 4f / 3f), padLayoutFor("snes"))
        assertEquals(32f, cut.video.top, 0.5f)
        assertTrue(cut.menu.top >= 32f)
    }

    @Test fun `a phone sideways, the picture centred and whole, the thumbs in the bars beside a 4 by 3 game`() {
        val sp = phoneLandscape.copy(frameAspect = 4f / 3f)
        val plan = planPad(sp, padLayoutFor("psx"))
        assertEquals(PadMode.Landscape, plan.mode)
        assertEquals(412f, plan.video.height, 0.5f)
        assertEquals(915f / 2f, plan.video.center.x, 0.5f)
        val dpad = plan.regions.first { it is Region.Dpad }
        val faces = plan.regions.filterIsInstance<Region.Button>().filter { !it.pill }
        assertTrue("the dpad is over the picture", dpad.bounds.right <= plan.video.left)
        for (f in faces) assertTrue("${f.label} is over the picture", f.bounds.left >= plan.video.right)
    }

    @Test fun `the fold's cover screen gets small controls, the inner screen thumb-sized ones, never blown up`() {
        val cover = planPad(coverLandscape.copy(frameAspect = 4f / 3f), padLayoutFor("snes"))
        val inner = planPad(innerSideways.copy(frameAspect = 4f / 3f), padLayoutFor("snes"))
        val big = planPad(PadSpace(1600f, 1000f, frameAspect = 4f / 3f, scale = PadSizes.SCALES.getValue("l")), padLayoutFor("snes"))
        fun face(p: PadPlan) = p.regions.filterIsInstance<Region.Button>().first { it.label == "A" }.radius
        assertTrue(face(cover) >= 24f)
        assertTrue("a tablet-sized window blew the buttons up", face(big) <= 0.56f * 72f + 0.1f)
        // the inner screen's picture is the biggest it can be with the pad off its middle
        assertTrue(inner.video.width >= 0.95f * 829f)
        // upright, the picture keeps the full width and the pad takes the rest
        assertEquals(690f, planPad(innerUpright.copy(frameAspect = 4f / 3f), padLayoutFor("dc")).video.width, 0.5f)
        // a DualShock 2 has both sticks: the picture keeps at least 90% of its width for them
        assertTrue(planPad(innerUpright.copy(frameAspect = 4f / 3f), padLayoutFor("ps2")).video.width >= 690f * 0.9f - 0.5f)
    }

    @Test fun `half open on a table, the picture above the hinge, the whole pad below it`() {
        for (space in listOf(tabletop, tabletopPixel)) for (s in systems) {
            val sp = space.copy(frameAspect = 4f / 3f)
            val plan = planPad(sp, padLayoutFor(s))
            val hinge = sp.hinge!!.bounds
            assertEquals(PadMode.Tabletop, plan.mode)
            assertTrue("$s: the picture crosses the hinge", plan.video.bottom <= hinge.top)
            for (r in plan.regions) assertTrue("$s: ${r.bounds} is above the hinge", r.bounds.top >= hinge.bottom + PadSizes.HINGE_GAP / 2f)
            // a controller in hand: the picture still keeps to the top half
            val bare = planPad(sp, null)
            assertTrue(bare.video.bottom <= hinge.top)
            assertTrue(bare.regions.isEmpty())
        }
    }

    @Test fun `held like a book, nothing on the hinge, Select and Start either side of it`() {
        for (space in listOf(book, bookPixel, innerUpright)) {
            val sp = space.copy(frameAspect = 4f / 3f)
            val plan = planPad(sp, padLayoutFor("ps2"))
            val band = plan.hingeBand
            assertNotNull(band)
            val hinge = sp.hinge!!.bounds
            for (r in plan.regions + Region.Button(-1, "menu", plan.menu.center, PadSizes.MENU / 2f, 0)) {
                assertTrue("${r.bounds} is on the hinge", r.bounds.right <= hinge.left || r.bounds.left >= hinge.right)
            }
            val sel = plan.regions.filterIsInstance<Region.Button>().first { it.label == "Select" }
            val st = plan.regions.filterIsInstance<Region.Button>().first { it.label == "Start" }
            assertTrue(sel.bounds.right <= hinge.left && st.bounds.left >= hinge.right)
        }
    }

    @Test fun `a flat fold with the hinge across keeps the pad off it`() {
        val pixelUpright = PadSpace(701f, 841f, PadInsets(bottom = 20f), PadHinge(Rect(0f, 412f, 701f, 428f), horizontal = true, halfOpened = false))
        for (s in systems) {
            val sp = pixelUpright.copy(frameAspect = 4f / 3f)
            val plan = planPad(sp, padLayoutFor(s))
            assertEquals("$s", emptyList<String>(), padProblems(plan, sp))
        }
    }

    @Test fun `no pad (a controller), the picture fills the window, as before`() {
        val plan = planPad(phoneLandscape.copy(frameAspect = 4f / 3f), null)
        assertTrue(plan.regions.isEmpty())
        assertEquals(Rect(0f, 0f, 915f, 412f), plan.videoArea)
        assertNull(plan.hingeBand)
    }

    @Test fun `the dpad and the stick sit as on the console's own pad`() {
        fun above(s: String): String {
            val plan = planPad(phonePortrait.copy(frameAspect = 4f / 3f), padLayoutFor(s))
            val d = plan.regions.first { it is Region.Dpad }
            val st = plan.regions.first { it is Region.Stick }
            return if (st.center.y < d.center.y) "stick" else "dpad"
        }
        assertEquals("dpad", above("ps2"))
        assertEquals("dpad", above("ps3"))
        assertEquals("stick", above("xbox"))
        assertEquals("stick", above("xbox360"))
        assertEquals("stick", above("dc"))
    }

    @Test fun `a touch finds the control under it, and a little past its edge`() {
        val plan = planPad(phoneLandscape.copy(frameAspect = 4f / 3f), padLayoutFor("snes"))
        for (r in plan.regions) assertEquals(r, hitRegion(plan.regions, r.center))
        val a = plan.regions.filterIsInstance<Region.Button>().first { it.label == "A" }
        assertEquals(a, hitRegion(plan.regions, a.center + Offset(a.radius * 1.2f, 0f)))
        assertNull(hitRegion(plan.regions, plan.video.center))
        // the dpad: right is right, the middle is nothing
        val d = plan.regions.first { it is Region.Dpad } as Region.Dpad
        assertEquals(1 shl GameInput.RETRO_RIGHT, dpadBits(d, d.center + Offset(d.radius * 0.7f, 0f)))
        assertEquals(0, dpadBits(d, d.center))
        // a plan scaled to pixels finds the same control
        val px = plan.regions.map { it.scaled(2.625f) }
        assertEquals(a.label, (hitRegion(px, a.center * 2.625f) as Region.Button).label)
    }
}
