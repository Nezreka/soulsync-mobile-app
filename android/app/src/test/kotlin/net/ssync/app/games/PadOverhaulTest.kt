package net.ssync.app.games

import androidx.compose.ui.geometry.Offset
import net.ssync.app.games.GameInput.Companion.RETRO_A
import net.ssync.app.games.GameInput.Companion.RETRO_B
import net.ssync.app.games.GameInput.Companion.RETRO_L2
import net.ssync.app.games.GameInput.Companion.RETRO_L3
import net.ssync.app.games.GameInput.Companion.RETRO_LEFT
import net.ssync.app.games.GameInput.Companion.RETRO_R2
import net.ssync.app.games.GameInput.Companion.RETRO_R3
import net.ssync.app.games.GameInput.Companion.RETRO_SELECT
import net.ssync.app.games.GameInput.Companion.RETRO_START
import net.ssync.app.games.GameInput.Companion.RETRO_UP
import net.ssync.app.games.GameInput.Companion.RETRO_Y
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** the overhauled pad: each console's whole controller, your own layout, and how it plays */
class PadOverhaulTest {
    private val phoneLandscape = PadSpace(915f, 412f, PadInsets(bottom = 20f), frameAspect = 4f / 3f)
    private val phonePortrait = PadSpace(412f, 892f, PadInsets(bottom = 24f), frameAspect = 4f / 3f)

    private fun labels(system: String, on: Set<String> = emptySet()): Set<String> =
        planPad(phoneLandscape, padLayoutFor(system, on)).regions.map {
            when (it) {
                is Region.Button -> it.label
                is Region.Dpad -> "dpad"
                is Region.Stick -> if (it.right) "rstick" else "lstick"
                is Region.CButton -> it.label
            }
        }.toSet()

    @Test fun `every console's pad has every button the real one has`() {
        assertEquals(setOf("dpad", "Select", "Start", "B", "A"), labels("nes"))
        assertEquals(setOf("dpad", "Select", "Start", "B", "A", "L", "R"), labels("gba"))
        assertEquals(setOf("dpad", "Select", "Start", "A", "B", "X", "Y", "L", "R"), labels("snes"))
        assertEquals(setOf("dpad", "Mode", "Start", "A", "B", "C", "X", "Y", "Z"), labels("genesis"))
        assertEquals(setOf("dpad", "Start", "A", "B", "C", "X", "Y", "Z", "L", "R"), labels("saturn"))
        // the N64: stick, dpad, A, B, four C buttons, L, R, Z and Start
        assertEquals(setOf("lstick", "dpad", "A", "B", "C▲", "C▼", "C◀", "C▶", "L", "R", "Z", "Start"), labels("n64"))
        // the GameCube: stick, C stick, dpad, A B X Y, L R Z, Start
        assertEquals(setOf("lstick", "rstick", "dpad", "A", "B", "X", "Y", "L", "R", "Z", "Start"), labels("gc"))
        // DualShock 2 and 3: both sticks, the dpad, the four shapes, four shoulders, Select and Start
        for (s in listOf("ps2", "ps3")) {
            assertEquals(setOf("lstick", "rstick", "dpad", "△", "○", "✕", "□", "L1", "L2", "R1", "R2", "Select", "Start"), labels(s))
        }
        assertEquals(setOf("lstick", "rstick", "dpad", "A", "B", "X", "Y", "LB", "LT", "RB", "RT", "Back", "Start"), labels("xbox360"))
        assertEquals(setOf("lstick", "dpad", "A", "B", "X", "Y", "L", "R", "Start"), labels("dc"))
        assertEquals(setOf("lstick", "dpad", "△", "○", "✕", "□", "L", "R", "Select", "Start"), labels("psp"))
    }

    @Test fun `a PS1's DualShock sticks are there to turn on, off until you do`() {
        assertFalse("lstick" in labels("psx"))
        assertEquals(setOf(ID_LSTICK, ID_RSTICK), fullPadLayout("psx").optional)
        assertTrue(labels("psx", setOf(ID_LSTICK, ID_RSTICK)).containsAll(setOf("lstick", "rstick")))
    }

    @Test fun `the buttons look and send as the console's own`() {
        val gc = planPad(phoneLandscape, padLayoutFor("gc")).regions
        val x = gc.filterIsInstance<Region.Button>().first { it.label == "X" }
        assertEquals(FaceShape.KidneyRight, x.shape)
        assertTrue(gc.filterIsInstance<Region.Stick>().first { it.right }.yellow)
        assertTrue(gc.filterIsInstance<Region.Stick>().all { it.octagon })
        // triggers are triggers, bumpers bumpers, Select and Start the system pair
        val xb = planPad(phoneLandscape, padLayoutFor("xbox")).regions.filterIsInstance<Region.Button>()
        assertEquals(Region.Kind.Trigger, xb.first { it.label == "LT" }.kind)
        assertEquals(Region.Kind.Bumper, xb.first { it.label == "LB" }.kind)
        assertEquals(Region.Kind.System, xb.first { it.bit == RETRO_START }.kind)
        assertEquals(RETRO_L2, xb.first { it.label == "LT" }.bit)
        assertEquals("Guide", planPad(phoneLandscape, padLayoutFor("xbox")).home)
        assertEquals(PadStyle.PlayStation, planPad(phoneLandscape, padLayoutFor("ps2")).style)
        // sticks that click send L3 and R3
        assertTrue(planPad(phoneLandscape, padLayoutFor("ps2")).regions.filterIsInstance<Region.Stick>().all { it.clicks })
        assertEquals(RETRO_L3, stickClickBit(false))
        assertEquals(RETRO_R3, stickClickBit(true))
    }

    @Test fun `the right stick sits below the face buttons and in, as on the pad`() {
        for (s in listOf("ps2", "xbox", "gc")) {
            val regs = planPad(phonePortrait, padLayoutFor(s)).regions
            val r = regs.filterIsInstance<Region.Stick>().first { it.right }
            val faces = regs.filterIsInstance<Region.Button>().filter { it.kind == Region.Kind.Face }
            assertTrue("$s right stick under its buttons", r.center.y > faces.maxOf { it.center.y })
            assertTrue("$s right stick in from its buttons", r.center.x < faces.maxOf { it.center.x })
        }
    }

    // ── your own layout ──

    @Test fun `a moved, resized, hidden control is where you left it, the rest where the planner put them`() {
        val plan = planPad(phoneLandscape, padLayoutFor("snes"))
        val a = plan.regions.first { it.id == buttonId(RETRO_A) }
        val custom = PadCustom()
            .with(buttonId(RETRO_A)) { it.copy(fx = 0.5f, fy = 0.5f, scale = 1.5f) }
            .with(buttonId(RETRO_SELECT)) { it.copy(hidden = true) }
        val mine = plan.customized(custom)
        val a2 = mine.regions.first { it.id == buttonId(RETRO_A) }
        assertEquals(plan.safe.center.x, a2.center.x, 0.01f)
        assertEquals(plan.safe.center.y, a2.center.y, 0.01f)
        assertEquals(a.radius * 1.5f, a2.radius, 0.01f)
        assertFalse(mine.regions.any { it.id == buttonId(RETRO_SELECT) })
        val b = plan.regions.first { it.id == buttonId(RETRO_B) }
        assertEquals(b, mine.regions.first { it.id == buttonId(RETRO_B) })
    }

    @Test fun `a control pushed past the edge comes back inside the screen`() {
        val plan = planPad(phoneLandscape, padLayoutFor("snes"))
        val mine = plan.customized(PadCustom().with(ID_DPAD) { it.copy(fx = 0f, fy = 1f, scale = 1.8f) })
        val d = mine.regions.first { it.id == ID_DPAD }
        assertTrue(d.bounds.left >= plan.safe.left - 0.01f && d.bounds.bottom <= plan.safe.bottom + 0.01f)
    }

    @Test fun `a layout saves and comes back the same, and a broken save is the default`() {
        val custom = PadCustom(shown = setOf(ID_LSTICK))
            .with(buttonId(RETRO_A)) { it.copy(fx = 0.25f, fy = 0.75f, scale = 1.2f, turbo = true) }
            .with(ID_DPAD) { it.copy(hidden = true) }
        assertEquals(custom, PadCustom.fromJson(custom.toJson()))
        assertEquals(setOf(buttonId(RETRO_A)), custom.turbo)
        assertEquals(PadCustom(), PadCustom.fromJson("{not json"))
        assertEquals(PadCustom(), PadCustom.fromJson(null))
        // a size out of range is pulled back, an untouched control isn't kept
        assertEquals(PadCustom.MAX_SCALE, PadCustom.fromJson("""{"tweaks":{"b8":{"scale":9}}}""").tweak("b8").scale)
        assertTrue(PadCustom().with("b8") { it.copy(scale = 1.3f) }.with("b8") { it.copy(scale = 1f) }.isDefault)
        // one layout sideways, one upright, per console
        assertEquals("pad_custom_snes_land", PadCustom.key("SNES", PadMode.Landscape))
        assertEquals("pad_custom_snes_up", PadCustom.key("snes", PadMode.Tabletop))
    }

    // ── how it plays ──

    @Test fun `a thumb on the gap between two face buttons presses both, in the middle of one just that one`() {
        val regs = planPad(phoneLandscape, padLayoutFor("snes")).regions
        val b = regs.filterIsInstance<Region.Button>().first { it.label == "B" }
        val y = regs.filterIsInstance<Region.Button>().first { it.label == "Y" }
        assertEquals(listOf(b), faceButtonsAt(regs, b.center, b))
        // halfway between B and Y, on the gap
        val gap = (b.center + y.center) / 2f
        val hit = hitRegion(regs, gap) as Region.Button
        assertEquals(setOf(RETRO_B, RETRO_Y), faceButtonsAt(regs, gap, hit).map { it.bit }.toSet())
        // Start is never pressed along with a face button
        val start = regs.filterIsInstance<Region.Button>().first { it.bit == RETRO_START }
        assertEquals(listOf(start), faceButtonsAt(regs, start.center, start))
    }

    @Test fun `with diagonals off the dpad is four ways`() {
        val d = Region.Dpad(Offset(100f, 100f), 60f)
        val diag = Offset(100f - 40f, 100f - 35f)
        assertEquals((1 shl RETRO_LEFT) or (1 shl RETRO_UP), dpadBits(d, diag))
        assertEquals(1 shl RETRO_LEFT, dpadBits(d, diag, diagonals = false))
        assertEquals(0, dpadBits(d, d.center, diagonals = false))
    }

    @Test fun `a quick still touch on a stick is a click, a push or a hold isn't`() {
        assertTrue(isStickTap(120, 3f, 60f))
        assertFalse(isStickTap(400, 3f, 60f))
        assertFalse(isStickTap(120, 30f, 60f))
    }

    @Test fun `turbo beats a held button on and off, a stick click is a short press`() {
        val input = GameInput()
        var sends = 0
        input.onChange = { sends++ }
        val e = PadEngine(input)
        e.set(held = 1 shl RETRO_B, turboHeld = 1 shl RETRO_A, axes = null)
        assertEquals((1 shl RETRO_B) or (1 shl RETRO_A), input.touchMask.get())
        e.tick(1000)
        assertEquals(1 shl RETRO_B, input.touchMask.get())
        e.tick(1033)
        assertEquals((1 shl RETRO_B) or (1 shl RETRO_A), input.touchMask.get())
        e.set(0, 0, null)
        e.click(RETRO_L3, 2000)
        assertEquals(1 shl RETRO_L3, input.touchMask.get())
        assertEquals(setOf(false), e.clickedSticks(2050))
        e.tick(2100)
        assertEquals(0, input.touchMask.get())
        assertTrue(sends > 0)
        // leaving lets go of everything
        e.set(1 shl RETRO_R2, 0, intArrayOf(1, 2, 3, 4))
        e.release()
        assertEquals(0, input.touchMask.get())
        assertEquals(null, input.touchAxes)
    }
}
