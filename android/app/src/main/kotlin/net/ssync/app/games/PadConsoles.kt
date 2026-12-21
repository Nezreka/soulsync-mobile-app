package net.ssync.app.games

import net.ssync.app.games.GameInput.Companion.RETRO_A
import net.ssync.app.games.GameInput.Companion.RETRO_B
import net.ssync.app.games.GameInput.Companion.RETRO_L
import net.ssync.app.games.GameInput.Companion.RETRO_L2
import net.ssync.app.games.GameInput.Companion.RETRO_L3
import net.ssync.app.games.GameInput.Companion.RETRO_R
import net.ssync.app.games.GameInput.Companion.RETRO_R2
import net.ssync.app.games.GameInput.Companion.RETRO_R3
import net.ssync.app.games.GameInput.Companion.RETRO_X
import net.ssync.app.games.GameInput.Companion.RETRO_Y

/**
 * Each console's whole pad, as the touch pad draws it: every button it has,
 * where it sits on the real thing, named, shaped and coloured as on it.
 * Each control sends the RetroPad bit that console's core reads for it
 * (fceumm, snes9x, mupen64plus-next, genesis plus gx, swanstation, pcsx2,
 * rpcs3, dolphin, flycast, beetle saturn, xemu, xenia...), so a touch press
 * is the console's own button. A control the pad has but most games never
 * use (a PS1 DualShock's sticks) is in [PadLayout.optional]: off until you
 * turn it on in Customize controls.
 */

/** how a console's buttons look: its own colours, shapes and lettering */
enum class PadStyle { Generic, Famicom, GameBoy, Snes, N64, GameCube, Sega, Saturn, Dreamcast, PlayStation, Xbox, PcEngine, Atari }

/** a face button's outline: round, or GameCube's X and Y, curled round A */
enum class FaceShape { Round, KidneyRight, KidneyTop }

/** one face button: its label, its RetroPad bit, where it sits in the right cluster */
data class PadButton(
    val label: String,
    val bit: Int,
    val dx: Float,
    val dy: Float,
    val color: Long = 0xFFE8E8EE,
    val big: Boolean = false,
    val shape: FaceShape = FaceShape.Round,
    /** the colour of the letter or symbol, when it's not the button's own (PlayStation, Xbox, Dreamcast) */
    val ink: Long? = null,
)

/** a shoulder: a bumper you press, or a trigger you pull */
data class PadShoulder(val label: String, val bit: Int, val trigger: Boolean = false)

data class PadLayout(
    val dpad: Boolean = true,
    val leftStick: Boolean = false,
    /** the right stick: PS2 / PS3 / Xbox, GameCube's yellow C stick */
    val rightStick: Boolean = false,
    /** small buttons that move the right stick fully (N64's C buttons) */
    val cButtons: Boolean = false,
    val faces: List<PadButton>,
    val shoulderLeft: List<PadShoulder> = emptyList(),
    val shoulderRight: List<PadShoulder> = emptyList(),
    val select: String? = "Select",
    val start: String? = "Start",
    /** the stick above the dpad (xbox, dreamcast, gamecube); a playstation pad has the dpad above */
    val stickAbove: Boolean = false,
    /** a dpad that's the second way to move, smaller than the stick (N64, GameCube) */
    val smallDpad: Boolean = false,
    /** pressing a stick down: L3 and R3 (a tap on the stick) */
    val stickClick: Boolean = false,
    /** an eight sided gate round the stick (N64, GameCube) */
    val octagonGate: Boolean = false,
    /** the console's own home button (PS, Guide, Home): it opens the menu */
    val home: String? = null,
    val style: PadStyle = PadStyle.Generic,
    /** controls this pad has that start hidden: their ids (see [Region.id]) */
    val optional: Set<String> = emptySet(),
) {
    /** the layout with the optional controls in [on] turned on and the rest off */
    fun withOptional(on: Set<String>): PadLayout {
        val off = optional - on
        return copy(
            leftStick = leftStick && ID_LSTICK !in off,
            rightStick = rightStick && ID_RSTICK !in off,
        )
    }
}

const val ID_DPAD = "dpad"
const val ID_LSTICK = "lstick"
const val ID_RSTICK = "rstick"
fun buttonId(bit: Int) = "b$bit"
fun cButtonId(axis: Int, value: Int) = "c$axis${if (value < 0) "-" else "+"}"

private const val RED = 0xFFE5484D
internal const val YELLOW = 0xFFF5C451
private const val BLUE = 0xFF4C8DF6
private const val GREEN = 0xFF3FB27F
private const val PURPLE = 0xFF6B5FB5
private const val LAVENDER = 0xFFB8B4D6
private const val MAROON = 0xFFB0305A
private const val CHARCOAL = 0xFF2A2C33
private const val SLATE = 0xFF4A4D57
private const val PS_GREEN = 0xFF4FD1A5
private const val PS_RED = 0xFFF26B78
private const val PS_PINK = 0xFFE58FD0
private const val PS_BLUE = 0xFF7BA7F7
private const val GC_GREEN = 0xFF2FB36A
private const val GC_RED = 0xFFD8433E
private const val GC_GREY = 0xFFD9D9E0
private const val N64_BLUE = 0xFF3B6FD8
private const val N64_GREEN = 0xFF2E9E5B

/** playstation: dark buttons, each shape in its colour, by position (cross bottom, circle right) */
private val PS_FACES = listOf(
    PadButton("△", RETRO_X, 0f, -0.75f, CHARCOAL, ink = PS_GREEN),
    PadButton("○", RETRO_A, 0.75f, 0f, CHARCOAL, ink = PS_RED),
    PadButton("✕", RETRO_B, 0f, 0.75f, CHARCOAL, ink = PS_BLUE),
    PadButton("□", RETRO_Y, -0.75f, 0f, CHARCOAL, ink = PS_PINK),
)
private val PS_SHOULDERS_L = listOf(PadShoulder("L1", RETRO_L), PadShoulder("L2", RETRO_L2, trigger = true))
private val PS_SHOULDERS_R = listOf(PadShoulder("R1", RETRO_R), PadShoulder("R2", RETRO_R2, trigger = true))

/** the console's pad with the optional controls in [on] turned on (none by default) */
fun padLayoutFor(system: String, on: Set<String> = emptySet()): PadLayout = fullPadLayout(system).withOptional(on)

/** everything the console's pad has, the optional controls included */
fun fullPadLayout(system: String): PadLayout = when (system.lowercase()) {
    // the famicom / nes pad: dpad, Select and Start in the middle, B and A
    "nes", "fds" -> PadLayout(
        faces = listOf(PadButton("B", RETRO_B, -0.6f, 0f, RED), PadButton("A", RETRO_A, 0.6f, 0f, RED)),
        style = PadStyle.Famicom,
    )
    // game boy: B low left of A, Select and Start slanted under the screen
    "gb", "gbc" -> PadLayout(
        faces = listOf(PadButton("B", RETRO_B, -0.6f, 0.2f, MAROON), PadButton("A", RETRO_A, 0.6f, -0.2f, MAROON)),
        style = PadStyle.GameBoy,
    )
    "gba" -> PadLayout(
        faces = listOf(PadButton("B", RETRO_B, -0.6f, 0.2f, LAVENDER), PadButton("A", RETRO_A, 0.6f, -0.2f, LAVENDER)),
        shoulderLeft = listOf(PadShoulder("L", RETRO_L)), shoulderRight = listOf(PadShoulder("R", RETRO_R)),
        style = PadStyle.GameBoy,
    )
    // super famicom colours (the pal / japanese pad): A red right, B yellow bottom, X blue top, Y green left
    "snes", "sfc" -> PadLayout(
        faces = listOf(
            PadButton("X", RETRO_X, 0f, -0.75f, BLUE), PadButton("A", RETRO_A, 0.75f, 0f, RED),
            PadButton("B", RETRO_B, 0f, 0.75f, YELLOW), PadButton("Y", RETRO_Y, -0.75f, 0f, GREEN),
        ),
        shoulderLeft = listOf(PadShoulder("L", RETRO_L)), shoulderRight = listOf(PadShoulder("R", RETRO_R)),
        style = PadStyle.Snes,
    )
    "nds" -> PadLayout(
        faces = listOf(
            PadButton("X", RETRO_X, 0f, -0.75f, GC_GREY), PadButton("A", RETRO_A, 0.75f, 0f, GC_GREY),
            PadButton("B", RETRO_B, 0f, 0.75f, GC_GREY), PadButton("Y", RETRO_Y, -0.75f, 0f, GC_GREY),
        ),
        shoulderLeft = listOf(PadShoulder("L", RETRO_L)), shoulderRight = listOf(PadShoulder("R", RETRO_R)),
        style = PadStyle.Generic,
    )
    // master system: 1 and 2, the pause button is on the console
    "sms" -> PadLayout(
        faces = listOf(PadButton("1", RETRO_B, -0.6f, 0f, CHARCOAL), PadButton("2", RETRO_A, 0.6f, 0f, CHARCOAL)),
        select = null, start = "Pause", style = PadStyle.Sega,
    )
    "gg" -> PadLayout(
        faces = listOf(PadButton("1", RETRO_B, -0.6f, 0.15f, CHARCOAL), PadButton("2", RETRO_A, 0.6f, -0.15f, CHARCOAL)),
        select = null, style = PadStyle.Sega,
    )
    // genesis six button pad, plus gx: RetroPad Y = A, B = B, A = C, L = X, X = Y, R = Z, Select = Mode.
    // the rows rise to the right, as on the pad
    "genesis", "megadrive", "segacd", "32x" -> PadLayout(
        faces = listOf(
            PadButton("A", RETRO_Y, -0.9f, 0.5f, CHARCOAL), PadButton("B", RETRO_B, 0f, 0.3f, CHARCOAL), PadButton("C", RETRO_A, 0.9f, 0.1f, CHARCOAL),
            PadButton("X", RETRO_L, -0.9f, -0.45f, SLATE), PadButton("Y", RETRO_X, 0f, -0.65f, SLATE), PadButton("Z", RETRO_R, 0.9f, -0.85f, SLATE),
        ),
        select = "Mode", style = PadStyle.Sega,
    )
    // beetle saturn: B = A, A = B, R2 = C, Y = X, X = Y, L2 = Z
    "saturn" -> PadLayout(
        faces = listOf(
            PadButton("A", RETRO_B, -0.9f, 0.5f, SLATE), PadButton("B", RETRO_A, 0f, 0.3f, SLATE), PadButton("C", RETRO_R2, 0.9f, 0.1f, SLATE),
            PadButton("X", RETRO_Y, -0.9f, -0.45f, CHARCOAL), PadButton("Y", RETRO_X, 0f, -0.65f, CHARCOAL), PadButton("Z", RETRO_L2, 0.9f, -0.85f, CHARCOAL),
        ),
        shoulderLeft = listOf(PadShoulder("L", RETRO_L)), shoulderRight = listOf(PadShoulder("R", RETRO_R)),
        select = null, style = PadStyle.Saturn,
    )
    // beetle pce fast: A = I, B = II, Start = Run
    "pce", "tg16", "pcfx" -> PadLayout(
        faces = listOf(PadButton("II", RETRO_B, -0.6f, 0f, CHARCOAL), PadButton("I", RETRO_A, 0.6f, 0f, CHARCOAL)),
        start = "Run", style = PadStyle.PcEngine,
    )
    // the joystick and its fire button; Select and Reset are switches on the console
    "atari2600" -> PadLayout(
        faces = listOf(PadButton("Fire", RETRO_B, 0f, 0f, RED, big = true)),
        select = "Select", start = "Reset", style = PadStyle.Atari,
    )
    // mupen64plus-next: B = A, Y = B, L2 = Z, the right stick = C buttons. the stick in the middle
    // prong, the dpad on the left one above it, Z the trigger under the stick
    "n64" -> PadLayout(
        dpad = true, smallDpad = true, leftStick = true, cButtons = true, octagonGate = true,
        faces = listOf(PadButton("A", RETRO_B, -0.35f, 0.55f, N64_BLUE, big = true), PadButton("B", RETRO_Y, -0.95f, 0.05f, N64_GREEN)),
        shoulderLeft = listOf(PadShoulder("L", RETRO_L), PadShoulder("Z", RETRO_L2, trigger = true)),
        shoulderRight = listOf(PadShoulder("R", RETRO_R)),
        select = null, style = PadStyle.N64,
    )
    // the playstation pad; its DualShock sticks (L3 / R3 a tap) are there to turn on for analog games
    "psx", "ps1" -> PadLayout(
        leftStick = true, rightStick = true, stickClick = true,
        faces = PS_FACES, shoulderLeft = PS_SHOULDERS_L, shoulderRight = PS_SHOULDERS_R,
        style = PadStyle.PlayStation, optional = setOf(ID_LSTICK, ID_RSTICK),
    )
    "ps2", "ps3" -> PadLayout(
        leftStick = true, rightStick = true, stickClick = true,
        faces = PS_FACES, shoulderLeft = PS_SHOULDERS_L, shoulderRight = PS_SHOULDERS_R,
        home = "PS", style = PadStyle.PlayStation,
    )
    // remote play: the console's own pad (its touchpad is Select's other job, see GameInput.selectSends)
    "ps4", "ps5" -> PadLayout(
        leftStick = true, rightStick = true, stickClick = true,
        faces = PS_FACES, shoulderLeft = PS_SHOULDERS_L, shoulderRight = PS_SHOULDERS_R,
        select = "Touchpad", start = "Options", home = "PS", style = PadStyle.PlayStation,
    )
    "psp" -> PadLayout(
        leftStick = true,
        faces = PS_FACES,
        shoulderLeft = listOf(PadShoulder("L", RETRO_L)), shoulderRight = listOf(PadShoulder("R", RETRO_R)),
        home = "Home", style = PadStyle.PlayStation,
    )
    // dolphin: B = A, Y = B, A = X, X = Y, R = Z, L2 / R2 = the triggers. big green A, red B low left,
    // X right and Y on top curled round it, the yellow C stick below; the stick above a small dpad
    "gc", "gamecube" -> PadLayout(
        dpad = true, smallDpad = true, leftStick = true, rightStick = true, stickAbove = true, octagonGate = true,
        faces = listOf(
            PadButton("A", RETRO_B, 0f, 0.1f, GC_GREEN, big = true), PadButton("B", RETRO_Y, -0.85f, 0.6f, GC_RED),
            PadButton("X", RETRO_A, 0.85f, -0.2f, GC_GREY, shape = FaceShape.KidneyRight),
            PadButton("Y", RETRO_X, -0.15f, -0.85f, GC_GREY, shape = FaceShape.KidneyTop),
        ),
        shoulderLeft = listOf(PadShoulder("L", RETRO_L2, trigger = true)),
        shoulderRight = listOf(PadShoulder("Z", RETRO_R), PadShoulder("R", RETRO_R2, trigger = true)),
        select = null, style = PadStyle.GameCube,
    )
    // rpcs3 / xemu / xenia take the RetroPad by position: A bottom, B right, X left, Y top
    "xbox", "xbox360", "pc" -> PadLayout(
        leftStick = true, rightStick = true, stickClick = true,
        faces = listOf(
            PadButton("Y", RETRO_X, 0f, -0.75f, CHARCOAL, ink = YELLOW), PadButton("B", RETRO_A, 0.75f, 0f, CHARCOAL, ink = RED),
            PadButton("A", RETRO_B, 0f, 0.75f, CHARCOAL, ink = GREEN), PadButton("X", RETRO_Y, -0.75f, 0f, CHARCOAL, ink = BLUE),
        ),
        shoulderLeft = listOf(PadShoulder("LB", RETRO_L), PadShoulder("LT", RETRO_L2, trigger = true)),
        shoulderRight = listOf(PadShoulder("RB", RETRO_R), PadShoulder("RT", RETRO_R2, trigger = true)),
        select = "Back", stickAbove = true, home = "Guide", style = PadStyle.Xbox,
    )
    // flycast: B = A, A = B, Y = X, X = Y, L2 / R2 = the triggers
    "dc", "dreamcast" -> PadLayout(
        leftStick = true, stickAbove = true,
        faces = listOf(
            PadButton("Y", RETRO_X, 0f, -0.75f, GC_GREY, ink = YELLOW), PadButton("B", RETRO_A, 0.75f, 0f, GC_GREY, ink = BLUE),
            PadButton("A", RETRO_B, 0f, 0.75f, GC_GREY, ink = RED), PadButton("X", RETRO_Y, -0.75f, 0f, GC_GREY, ink = GREEN),
        ),
        shoulderLeft = listOf(PadShoulder("L", RETRO_L2, trigger = true)),
        shoulderRight = listOf(PadShoulder("R", RETRO_R2, trigger = true)),
        select = null, style = PadStyle.Dreamcast,
    )
    else -> PadLayout(
        faces = listOf(
            PadButton("X", RETRO_X, 0f, -0.75f), PadButton("A", RETRO_A, 0.75f, 0f),
            PadButton("B", RETRO_B, 0f, 0.75f), PadButton("Y", RETRO_Y, -0.75f, 0f),
        ),
        shoulderLeft = listOf(PadShoulder("L", RETRO_L)), shoulderRight = listOf(PadShoulder("R", RETRO_R)),
    )
}

/** the stick click a stick sends: L3 for the left, R3 for the right */
internal fun stickClickBit(right: Boolean) = if (right) RETRO_R3 else RETRO_L3
