package net.ssync.app.games

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What the player is pressing, as the game host reads it: a libretro
 * RetroPad button mask and four stick axes (left x/y, right x/y, ±32767).
 * The same bits the web player sends (use-games-webrtc.ts GAMEPAD_TO_RETRO_BIT):
 * a controller's buttons by POSITION (bottom = B, right = A, left = Y,
 * top = X), so every core maps them as it would a RetroPad.
 *
 * A Bluetooth or wired controller comes in through [onKey] / [onMotion];
 * the touch pad writes [touchMask] and [touchAxes]. Both are merged into
 * what's sent, so a phone can use either, or both.
 */
class GameInput {
    private val padMask = AtomicInteger(0)
    /** dpad from a hat axis (most controllers send the dpad that way) */
    private val hatMask = AtomicInteger(0)
    /** analog triggers pressed past half (L2 / R2) */
    private val triggerMask = AtomicInteger(0)
    val touchMask = AtomicInteger(0)

    @Volatile private var padAxes = intArrayOf(0, 0, 0, 0)
    /** the touch sticks; a stick being held wins over the controller's */
    @Volatile var touchAxes: IntArray? = null

    @Volatile var deadzone = 0.12f

    /**
     * called the moment what's pressed changes (a key, a stick, the hat, a
     * touch): the stream sends it then, not on its next tick
     */
    @Volatile var onChange: (() -> Unit)? = null

    /** the touch pad changed what it holds */
    fun touched() {
        onChange?.invoke()
    }

    /** a controller is connected and has sent something */
    @Volatile var padSeen = false
        private set
    /** when the controller last sent anything (uptime ms) */
    @Volatile var padAt = 0L
        private set

    /** a button the pad on hand doesn't have (PS, the touchpad's click), pressed from the menu */
    private val pulseMask = AtomicInteger(0)

    /** how far the controller's own triggers are pulled, 0-255 (a PS5 or PC game reads every step) */
    @Volatile private var pull = intArrayOf(0, 0)

    /** what Select sends: itself, or a PlayStation's touchpad click, which most pads have no button for */
    @Volatile var selectSends = RETRO_SELECT

    /** the controller is standing in for a PC's mouse, or typing: the game sees nothing of it (PcControls) */
    @Volatile var muted = false

    fun rawMask(): Int = padMask.get() or hatMask.get() or triggerMask.get()
    fun rawAxes(): IntArray = padAxes

    fun mask(): Int {
        if (muted) return pulseMask.get()
        val m = padMask.get() or hatMask.get() or triggerMask.get() or touchMask.get()
        val sel = 1 shl RETRO_SELECT
        return (if (selectSends != RETRO_SELECT && m and sel != 0) (m and sel.inv()) or (1 shl selectSends) else m) or pulseMask.get()
    }

    /** L2 and R2, 0-255: the pull when the controller has one, else all or nothing */
    fun triggers(): IntArray {
        val m = mask()
        val p = if (muted) STILL else pull
        return intArrayOf(
            if (p[0] > 0) p[0] else if (m and (1 shl RETRO_L2) != 0) 255 else 0,
            if (p[1] > 0) p[1] else if (m and (1 shl RETRO_R2) != 0) 255 else 0,
        )
    }

    fun hold(bit: Int, down: Boolean) {
        pulseMask.updateAndGet { if (down) it or (1 shl bit) else it and (1 shl bit).inv() }
        onChange?.invoke()
    }

    fun axes(): IntArray = if (muted) STILL else touchAxes ?: padAxes

    /**
     * the controller went away: forget it was seen (so a phone's touch pad
     * comes back) and let go of whatever it was holding (a button down at
     * the moment it disconnected would otherwise stay held in the game)
     */
    fun padGone() {
        padSeen = false
        padMask.set(0); hatMask.set(0); triggerMask.set(0)
        pull = intArrayOf(0, 0)
        padAxes = intArrayOf(0, 0, 0, 0)
    }

    fun clear() {
        padMask.set(0); hatMask.set(0); triggerMask.set(0); touchMask.set(0); pulseMask.set(0)
        pull = intArrayOf(0, 0)
        padAxes = intArrayOf(0, 0, 0, 0)
        touchAxes = null
    }

    /** a controller button. true when it's the game's (the app doesn't see it) */
    fun onKey(event: KeyEvent): Boolean {
        if (!isGameController(event.device, event.source)) return false
        val bit = KEY_TO_RETRO_BIT[event.keyCode] ?: return false
        padSeen = true
        padAt = android.os.SystemClock.uptimeMillis()
        val before = padMask.get()
        when (event.action) {
            KeyEvent.ACTION_DOWN -> padMask.updateAndGet { it or (1 shl bit) }
            KeyEvent.ACTION_UP -> padMask.updateAndGet { it and (1 shl bit).inv() }
        }
        if (padMask.get() != before) onChange?.invoke()
        return true
    }

    /** sticks, the hat dpad and analog triggers */
    fun onMotion(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK) return false
        if (event.action != MotionEvent.ACTION_MOVE) return false
        padSeen = true
        padAt = android.os.SystemClock.uptimeMillis()
        val dev = event.device
        val before = mask()
        val axesBefore = padAxes
        val pullBefore = pull
        fun axis(a: Int): Float {
            val range = dev?.getMotionRange(a, event.source)
            val v = event.getAxisValue(a)
            val flat = range?.flat ?: 0f
            return if (abs(v) <= maxOf(flat, deadzone)) 0f else v
        }
        padAxes = intArrayOf(
            quantize(axis(MotionEvent.AXIS_X)),
            quantize(axis(MotionEvent.AXIS_Y)),
            quantize(axis(MotionEvent.AXIS_Z)),
            quantize(axis(MotionEvent.AXIS_RZ)),
        )
        val hx = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hy = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        var hat = 0
        if (hy < -0.5f) hat = hat or (1 shl RETRO_UP)
        if (hy > 0.5f) hat = hat or (1 shl RETRO_DOWN)
        if (hx < -0.5f) hat = hat or (1 shl RETRO_LEFT)
        if (hx > 0.5f) hat = hat or (1 shl RETRO_RIGHT)
        hatMask.set(hat)
        val lt = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
        val rt = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
        var trig = 0
        if (lt > 0.5f) trig = trig or (1 shl RETRO_L2)
        if (rt > 0.5f) trig = trig or (1 shl RETRO_R2)
        triggerMask.set(trig)
        pull = intArrayOf(pullOf(lt), pullOf(rt))
        if (mask() != before || !padAxes.contentEquals(axesBefore) || !pull.contentEquals(pullBefore)) onChange?.invoke()
        return true
    }

    companion object {
        private val STILL = intArrayOf(0, 0, 0, 0)
        const val RETRO_B = 0
        const val RETRO_Y = 1
        const val RETRO_SELECT = 2
        const val RETRO_START = 3
        const val RETRO_UP = 4
        const val RETRO_DOWN = 5
        const val RETRO_LEFT = 6
        const val RETRO_RIGHT = 7
        const val RETRO_A = 8
        const val RETRO_X = 9
        const val RETRO_L = 10
        const val RETRO_R = 11
        const val RETRO_L2 = 12
        const val RETRO_R2 = 13
        const val RETRO_L3 = 14
        const val RETRO_R3 = 15
        /** remote play only: a PlayStation's PS button (a PC's Guide) and its touchpad's click */
        const val PAD_HOME = 16
        const val PAD_TOUCHPAD = 17

        /** a trigger's 0..1 as 0-255; a resting trigger's noise is nothing */
        fun pullOf(v: Float): Int = if (v < 0.03f) 0 else (v.coerceIn(0f, 1f) * 255f).roundToInt()

        /** android's gamepad keys -> RetroPad bits, by position as the web maps a gamepad */
        val KEY_TO_RETRO_BIT: Map<Int, Int> = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to RETRO_B, // bottom
            KeyEvent.KEYCODE_BUTTON_B to RETRO_A, // right
            KeyEvent.KEYCODE_BUTTON_X to RETRO_Y, // left
            KeyEvent.KEYCODE_BUTTON_Y to RETRO_X, // top
            KeyEvent.KEYCODE_BUTTON_L1 to RETRO_L,
            KeyEvent.KEYCODE_BUTTON_R1 to RETRO_R,
            KeyEvent.KEYCODE_BUTTON_L2 to RETRO_L2,
            KeyEvent.KEYCODE_BUTTON_R2 to RETRO_R2,
            KeyEvent.KEYCODE_BUTTON_THUMBL to RETRO_L3,
            KeyEvent.KEYCODE_BUTTON_THUMBR to RETRO_R3,
            KeyEvent.KEYCODE_BUTTON_SELECT to RETRO_SELECT,
            KeyEvent.KEYCODE_BUTTON_START to RETRO_START,
            KeyEvent.KEYCODE_DPAD_UP to RETRO_UP,
            KeyEvent.KEYCODE_DPAD_DOWN to RETRO_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT to RETRO_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT to RETRO_RIGHT,
        )

        fun quantize(v: Float): Int = (v.coerceIn(-1f, 1f) * 32767f).roundToInt()

        /** a gamepad or joystick, not the TV remote's dpad (that drives the menu) */
        fun isGameController(device: InputDevice?, source: Int): Boolean {
            val s = device?.sources ?: source
            return s and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
                s and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
        }

        /** the controllers plugged in or paired right now */
        fun connectedControllers(): List<InputDevice> = InputDevice.getDeviceIds().toList()
            .mapNotNull { InputDevice.getDevice(it) }
            .filter { !it.isVirtual && isGameController(it, it.sources) && !builtIn(it) }

        /**
         * the Shield lists a "virtual-search" gamepad of its own, always there:
         * the app took it for a controller, and never said to pair one. a real
         * one has sticks (or a d-pad that reads as one), or is plugged in or paired
         */
        private fun builtIn(it: InputDevice): Boolean =
            it.sources and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK &&
                android.os.Build.VERSION.SDK_INT >= 29 && !it.isExternal
    }
}

/**
 * MainActivity hands key and motion events here first while a game is being
 * played: the controller is the game's, never the app's focus system.
 */
object GameInputHook {
    @Volatile var active: GameInput? = null
    /** the in-game menu: Back on a remote, or the controller's Home / Mode */
    @Volatile var onMenu: (() -> Unit)? = null
    /** the menu is open: the controller drives it (dpad moves, A picks, B closes), not the game */
    @Volatile var menuOpen = false

    /** a PC's keyboard and mouse, or an emulated game's keyboard (PcControls) */
    @Volatile internal var pc: PcControls? = null

    /** [forward] hands an event on to the app's own handling */
    fun dispatchKey(event: KeyEvent, forward: (KeyEvent) -> Boolean): Boolean {
        val input = active ?: return false
        // a mouse's back button comes as Back too: it's the PC's
        if (pc?.mouse == true && event.isFromSource(InputDevice.SOURCE_MOUSE)) return true
        val menuKey = event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE || event.keyCode == KeyEvent.KEYCODE_BACK ||
            (menuOpen && event.keyCode == KeyEvent.KEYCODE_BUTTON_B)
        if (menuKey) {
            if (event.action == KeyEvent.ACTION_UP) onMenu?.invoke()
            return true
        }
        if (menuOpen) {
            // A picks what's focused: the app's own confirm key
            if (event.keyCode == KeyEvent.KEYCODE_BUTTON_A) {
                return forward(KeyEvent(event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_DPAD_CENTER, event.repeatCount))
            }
            return false
        }
        return input.onKey(event) || pc?.onKey(event) == true
    }

    fun dispatchMotion(event: MotionEvent): Boolean =
        if (menuOpen) false else active?.onMotion(event) == true || pc?.onMouse(event) == true

    /** a mouse's presses come as touches when it isn't captured. a finger's are the app's */
    fun dispatchTouch(event: MotionEvent): Boolean =
        !menuOpen && active != null && event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE && pc?.onMouse(event) == true
}
