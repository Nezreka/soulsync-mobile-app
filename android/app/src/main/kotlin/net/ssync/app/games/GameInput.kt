package net.ssync.app.games

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import java.util.concurrent.ConcurrentHashMap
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
 *
 * [firstPad] plays as the player of this screen, and so does the touch pad.
 * Another controller asks for a player of its own ([onAnother]) the first
 * time a button on it is pressed, and [seat] says which one it got.
 */
class GameInput(
    /** the controller the game was picked with, when it was one */
    firstPad: Int? = null,
    /** is this controller still connected? */
    private val here: (Int) -> Boolean = { it < 0 || InputDevice.getDevice(it) != null },
    private val playStation: (Int) -> Boolean = { isPlayStation(InputDevice.getDevice(it)) },
    /** does this screen's player hold one that says how it's turned? */
    private val motion: () -> Boolean = { DualSenseUsb.ready },
) {
    /** what one controller holds down right now */
    private class PadHold {
        val keys = AtomicInteger(0)
        /** dpad from a hat axis (most controllers send the dpad that way) */
        @Volatile var hat = 0
        /** analog triggers pressed past half (L2 / R2) */
        @Volatile var trigger = 0
        /** how far each trigger is pulled, 0-255 (a PS5 or PC game reads every step) */
        @Volatile var pull = STILL_PULL
        @Volatile var axes = STILL
        /** its touchpad's press is heard here, so its Create needn't stand in for it */
        @Volatile var touchpad = false

        fun mask() = keys.get() or hat or trigger
        fun letGo() {
            keys.set(0)
            hat = 0
            trigger = 0
            pull = STILL_PULL
            axes = STILL
        }
    }

    /** by the controller's device id */
    private val holds = ConcurrentHashMap<Int, PadHold>()
    /** the controllers with a player of their own: its slot, or [ASKED] until that's known */
    private val seats = ConcurrentHashMap<Int, Int>()
    /** the ones that play along as this screen's player: the game has no more */
    private val sharing: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    @Volatile private var first: Int? = firstPad

    /** a second controller was picked up (its device id); null: they all play as this screen's player */
    @Volatile var onAnother: ((Int) -> Unit)? = null

    val touchMask = AtomicInteger(0)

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

    /** what Select sends: itself, or a PlayStation's touchpad click, which most pads have no button for */
    @Volatile var selectSends = RETRO_SELECT

    /** a DualSense on a cable says itself that its touchpad is pressed ([DualSenseUsb.Now]) */
    @Volatile var touchpadPressed = false
        set(v) {
            if (field == v) return
            field = v
            onChange?.invoke()
        }

    /** the controller is standing in for a PC's mouse, or typing: the game sees nothing of it (PcControls) */
    @Volatile var muted = false

    /** this game has a Select, and is on: a controller's Back is that one ([SelectKey]) */
    @Volatile var hasSelect = false
    /** a controller's Back was the game's Select just now */
    var onSelect: ((device: Int) -> Unit)? = null
    /** somebody here knows how it opens the menu */
    var heldForMenu = false
        private set
    /** its keys and what comes of them later are the main thread's */
    internal var later: (Long, () -> Unit) -> Unit = { ms, act -> main.postDelayed(act, ms) }
    internal var clock: () -> Long = android.os.SystemClock::uptimeMillis
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val selectKey = SelectKey(::select, { (holds[it]?.mask() ?: 0) and SELECT.inv() != 0 }, { clock() }, { ms, act -> later(ms, act) })

    /** what every controller without a player of its own holds */
    fun rawMask(): Int {
        var m = if (touchpadPressed) told(TOUCHPAD, true) else 0
        for ((id, h) in holds) if (!seats.containsKey(id)) m = m or told(h.mask(), h.touchpad || (id == first && motion()))
        return m
    }

    /** the buttons in [m] as the other end knows them. [touchpad]: that controller's own can be pressed */
    private fun told(m: Int, touchpad: Boolean): Int {
        if (m and (SELECT or TOUCHPAD) == 0) return m
        val console = selectSends == PAD_TOUCHPAD
        var out = m and (SELECT or TOUCHPAD).inv()
        if (m and SELECT != 0) out = out or (if (console && !touchpad) TOUCHPAD else SELECT)
        if (m and TOUCHPAD != 0) out = out or (if (console || asPlayStation) TOUCHPAD else SELECT)
        return out
    }

    fun rawAxes(): IntArray {
        var out = STILL
        for ((id, h) in holds) if (!seats.containsKey(id)) {
            val a = h.axes
            out = if (out === STILL) a else IntArray(4) { if (abs(a[it]) > abs(out[it])) a[it] else out[it] }
        }
        return out
    }

    private fun rawPull(): IntArray {
        var out = STILL_PULL
        for ((id, h) in holds) if (!seats.containsKey(id)) {
            val p = h.pull
            out = if (out === STILL_PULL) p else intArrayOf(maxOf(p[0], out[0]), maxOf(p[1], out[1]))
        }
        return out
    }

    fun mask(): Int {
        if (muted) return pulseMask.get()
        return rawMask() or told(touchMask.get(), false) or pulseMask.get()
    }

    /** L2 and R2, 0-255: the pull when the controller has one, else all or nothing */
    fun triggers(): IntArray = pulls(mask(), if (muted) STILL_PULL else rawPull())

    private fun pulls(m: Int, p: IntArray) = intArrayOf(
        if (p[0] > 0) p[0] else if (m and (1 shl RETRO_L2) != 0) 255 else 0,
        if (p[1] > 0) p[1] else if (m and (1 shl RETRO_R2) != 0) 255 else 0,
    )

    fun hold(bit: Int, down: Boolean) {
        pulseMask.updateAndGet { if (down) it or (1 shl bit) else it and (1 shl bit).inv() }
        onChange?.invoke()
    }

    fun axes(): IntArray = if (muted) STILL else touchAxes ?: rawAxes()

    // ── more players on this screen ─────────────────────────────────────
    /** the players other controllers here have, by slot: what each holds */
    fun others(): List<Player> = seats.entries.mapNotNull { (id, slot) ->
        val h = holds[id] ?: return@mapNotNull null
        if (slot == ASKED) null else told(h.mask(), h.touchpad).let { Player(slot, it, h.axes, pulls(it, h.pull)) }
    }

    /** the answer to [onAnother]: the player [device] got, or null: it plays along as this screen's */
    fun seat(device: Int, slot: Int?) {
        if (seats[device] != ASKED) return // it left before the answer came
        if (slot == null) {
            sharing += device
            seats.remove(device)
        } else {
            seats[device] = slot
        }
        onChange?.invoke()
    }

    /** the controller playing as [slot] (null: this screen's own player's) */
    fun padOf(slot: Int?): Int? =
        if (slot == null) first?.takeIf(here) else seats.entries.firstOrNull { it.value == slot }?.key

    /** a PC should take the PlayStation controllers here for what they are, not for Xbox ones */
    @Volatile var asPlayStation = false
        set(v) {
            field = v
            onChange?.invoke() // the PC hears it now, not with the next press
        }
    /** the controller there is, for as long as nobody pressed one */
    @Volatile var likely: Int? = null

    /** asked with every packet. a controller that connects again is a new device, so what's known stays true */
    private val sony = ConcurrentHashMap<Int, Boolean>()

    /** the [PadKind] of the controller playing as [slot] (null: this screen's own player's); null: there is none */
    fun kind(slot: Int? = null): Int? {
        if (!asPlayStation) return PadKind.XBOX
        val id = (if (slot == null) first ?: likely else padOf(slot)) ?: return null
        if (!sony.getOrPut(id) { playStation(id) }) return PadKind.XBOX
        return if (slot == null && motion()) PadKind.PLAYSTATION or PadKind.MOTION else PadKind.PLAYSTATION
    }

    /** the players whose controllers went away: their seats are free again */
    fun dropGone(): List<Int> {
        val freed = mutableListOf<Int>()
        for (id in holds.keys + seats.keys) {
            if (here(id)) continue
            holds.remove(id)
            sharing -= id
            seats.remove(id)?.takeIf { it != ASKED }?.let { freed += it }
            if (first == id) first = null
        }
        if (freed.isNotEmpty()) onChange?.invoke()
        return freed
    }

    /** another game, or this one started anew: only the seats in [kept] are still there, the others ask again */
    fun reseat(kept: Set<Int>) {
        seats.entries.removeAll { it.value != ASKED && it.value !in kept }
        sharing.clear()
        onChange?.invoke()
    }

    /** every controller plays as this screen's player again; the slots they had */
    fun shareAll(): List<Int> {
        val had = seats.values.filter { it != ASKED }
        seats.clear()
        sharing.clear()
        onChange?.invoke()
        return had
    }

    /** a button on it went down: whose is it? */
    private fun claim(id: Int) {
        val p1 = first
        if (p1 == id || seats.containsKey(id) || id in sharing) return
        if (p1 == null || !here(p1)) {
            // nobody's yet, or it went to sleep and came back as a new device
            first = id
            return
        }
        val ask = onAnother ?: return
        seats[id] = ASKED
        ask(id)
    }

    /**
     * the controller went away: forget it was seen (so a phone's touch pad
     * comes back) and let go of whatever it was holding (a button down at
     * the moment it disconnected would otherwise stay held in the game)
     */
    fun padGone() {
        padSeen = false
        first = null
        holds.clear()
    }

    fun clear() {
        holds.values.forEach { it.letGo() }
        touchMask.set(0); pulseMask.set(0)
        touchAxes = null
    }

    /** a controller button. true when it's the game's (the app doesn't see it) */
    fun onKey(event: KeyEvent): Boolean {
        if (!isGameController(event.device, event.source)) return false
        val bit = KEY_TO_RETRO_BIT[event.keyCode] ?: return false
        padSeen = true
        padAt = android.os.SystemClock.uptimeMillis()
        val down = event.action != KeyEvent.ACTION_UP
        if (bit == RETRO_SELECT) select(event.deviceId, event.scanCode, down) else press(event.deviceId, bit, down)
        return true
    }

    /**
     * a Select went down or up. a Shield calls a Sony controller's touchpad
     * press one too: [number], the button's own, tells it from Create
     */
    internal fun select(device: Int, number: Int, down: Boolean) {
        val both = (number == SONY_CREATE || number == SONY_TOUCHPAD) && sony.getOrPut(device) { playStation(device) }
        if (both) holds.getOrPut(device) { PadHold() }.touchpad = true
        press(device, if (both && number == SONY_TOUCHPAD) PAD_TOUCHPAD else RETRO_SELECT, down)
    }

    /** a Back. true: a controller's, and the game's Select or held for the [menu]. false: it's the menu's, like a remote's */
    fun onBack(event: KeyEvent, menu: () -> Unit): Boolean {
        val down = event.action != KeyEvent.ACTION_UP
        if (down && event.repeatCount > 0) return false
        return back(event.deviceId, event.scanCode, down, down && backIsSelect(event.device), menu)
    }

    internal fun back(device: Int, number: Int, down: Boolean, isSelect: Boolean, menu: () -> Unit): Boolean {
        if (!down) {
            if (selectKey.up(device) ?: return false) onSelect?.invoke(device)
            return true
        }
        if (!hasSelect || muted || !isSelect) return false
        padSeen = true
        padAt = clock()
        selectKey.down(device, number) {
            heldForMenu = true
            menu()
        }
        return true
    }

    /** a button on the controller [device] went down or up */
    internal fun press(device: Int, bit: Int, down: Boolean) {
        if (down && bit != RETRO_SELECT) selectKey.with(device)
        val keys = holds.getOrPut(device) { PadHold() }.keys
        val before = keys.get()
        val now = if (down) before or (1 shl bit) else before and (1 shl bit).inv()
        if (now == before) return
        if (down) claim(device)
        keys.set(now)
        onChange?.invoke()
    }

    /** sticks, the hat dpad and analog triggers */
    fun onMotion(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK) return false
        if (event.action != MotionEvent.ACTION_MOVE) return false
        padSeen = true
        padAt = android.os.SystemClock.uptimeMillis()
        val dev = event.device
        val hold = holds.getOrPut(event.deviceId) { PadHold() }
        fun axis(a: Int): Float {
            val range = dev?.getMotionRange(a, event.source)
            val v = event.getAxisValue(a)
            val flat = range?.flat ?: 0f
            return if (abs(v) <= maxOf(flat, deadzone)) 0f else v
        }
        val axes = intArrayOf(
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
        val lt = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
        val rt = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
        var trig = 0
        if (lt > 0.5f) trig = trig or (1 shl RETRO_L2)
        if (rt > 0.5f) trig = trig or (1 shl RETRO_R2)
        val pull = intArrayOf(pullOf(lt), pullOf(rt))
        if (hat == hold.hat && trig == hold.trigger && axes.contentEquals(hold.axes) && pull.contentEquals(hold.pull)) return true
        // its d-pad is a press as much as a button is; a stick that drifts isn't
        if (hat and hold.hat.inv() != 0 || trig and hold.trigger.inv() != 0) {
            selectKey.with(event.deviceId)
            claim(event.deviceId)
        }
        hold.hat = hat
        hold.trigger = trig
        hold.axes = axes
        hold.pull = pull
        onChange?.invoke()
        return true
    }

    /** what another controller on this screen holds, and the player it is */
    class Player(val slot: Int, val mask: Int, val axes: IntArray, val triggers: IntArray)

    companion object {
        private val STILL = intArrayOf(0, 0, 0, 0)
        private val STILL_PULL = intArrayOf(0, 0)
        /** a controller that asked for a player and has no answer yet: nothing it does goes anywhere */
        private const val ASKED = 0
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
        private const val SELECT = 1 shl RETRO_SELECT
        private const val TOUCHPAD = 1 shl PAD_TOUCHPAD
        /** the numbers of a Sony controller's buttons where the system only counts them (a Shield does) */
        internal const val SONY_CREATE = 312
        internal const val SONY_TOUCHPAD = 317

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

        /** is this controller's Back its Select? the system made it one, or it has no other */
        fun backIsSelect(device: InputDevice?): Boolean {
            if (device == null || device.sources and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK) return false
            val (back, select) = device.hasKeys(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_SELECT).toList()
            return !back || !select
        }

        /** its Select, by the name its maker gave it */
        fun selectName(device: InputDevice?): String = when (device?.vendorId) {
            0x054c -> if (device.productId in DualSenseUsb.PADS) "Create" else "Share"
            0x045e -> "View"
            0x0955 -> "Back"
            else -> "Select"
        }

        /** Sony's own, or another maker's that says it's for a PlayStation */
        fun isPlayStation(device: InputDevice?): Boolean =
            device != null && (device.vendorId == 0x054c || FOR_PLAYSTATION.containsMatchIn(device.name))
        private val FOR_PLAYSTATION = Regex("dualsense|dualshock|playstation|\\bps[45]\\b", RegexOption.IGNORE_CASE)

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
    /** the in-game menu: Back on a remote, the controller's Home / Mode, or its Back held ([SelectKey]) */
    @Volatile var onMenu: (() -> Unit)? = null
    /** Start on a controller, in the menu: back to the game */
    @Volatile var onStart: (() -> Unit)? = null
    /** it went down while the menu was open */
    private var startHere = false
    /** the menu is open: the controller drives it (dpad moves, A picks, B closes), not the game */
    @Volatile var menuOpen = false

    /** a PC's keyboard and mouse, or an emulated game's keyboard (PcControls) */
    @Volatile internal var pc: PcControls? = null

    /** the last controller used in the app: whoever picks the game with it is player 1 */
    @Volatile var lastPad: Int? = null
        private set

    /** a TV remote's keys that move the highlight and press what's under it */
    private val REMOTE_KEYS = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
    )

    /** [forward] hands an event on to the app's own handling */
    fun dispatchKey(event: KeyEvent, forward: (KeyEvent) -> Boolean): Boolean {
        val input = active
        if (input == null) {
            if (GameInput.isGameController(event.device, event.source)) lastPad = event.deviceId
            return false
        }
        // a mouse's back button comes as Back too: it's the PC's
        if (pc?.mouse == true && event.isFromSource(InputDevice.SOURCE_MOUSE)) return true
        val menuKey = event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE || event.keyCode == KeyEvent.KEYCODE_BACK ||
            (menuOpen && event.keyCode == KeyEvent.KEYCODE_BUTTON_B)
        if (menuKey) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && (!menuOpen || event.action == KeyEvent.ACTION_UP) && input.onBack(event) { onMenu?.invoke() }) return true
            if (event.action == KeyEvent.ACTION_UP) onMenu?.invoke()
            return true
        }
        if (menuOpen) {
            // A picks what's focused: the app's own confirm key
            if (event.keyCode == KeyEvent.KEYCODE_BUTTON_A) {
                return forward(KeyEvent(event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_DPAD_CENTER, event.repeatCount))
            }
            // left to the system it's Play/Pause: whatever played last on the TV started up behind the game
            if (event.keyCode == KeyEvent.KEYCODE_BUTTON_START) {
                if (event.action == KeyEvent.ACTION_UP && startHere) onStart?.invoke()
                startHere = event.action != KeyEvent.ACTION_UP
                return true
            }
            return false
        }
        // what the game has no use for doesn't reach the page hidden under it:
        // the remote's arrows and OK pressed Favorite and Start fresh there
        return input.onKey(event) || pc?.onKey(event) == true || event.keyCode in REMOTE_KEYS
    }

    fun dispatchMotion(event: MotionEvent): Boolean =
        if (menuOpen) false else active?.onMotion(event) == true || pc?.onMouse(event) == true

    /** a mouse's presses come as touches when it isn't captured. a finger's are the app's */
    fun dispatchTouch(event: MotionEvent): Boolean =
        !menuOpen && active != null && event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE && pc?.onMouse(event) == true
}
