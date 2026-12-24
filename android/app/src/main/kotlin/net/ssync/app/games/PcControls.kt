package net.ssync.app.games

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

/** Windows key codes and Moonlight's modifier bits, as the web player sends them (pc-mouse-keyboard.ts) */
internal object Vk {
    const val BACKSPACE = 0x08
    const val TAB = 0x09
    const val ENTER = 0x0D
    const val ESC = 0x1B
    const val SPACE = 0x20
    const val END = 0x23
    const val HOME = 0x24
    const val LEFT = 0x25
    const val UP = 0x26
    const val RIGHT = 0x27
    const val DOWN = 0x28
    const val WIN = 0x5B
    const val F1 = 0x70
    const val SHIFT = 0xA0
    const val CTRL = 0xA2
    const val ALT = 0xA4

    const val MOD_SHIFT = 1
    const val MOD_CTRL = 2
    const val MOD_ALT = 4
    const val MOD_WIN = 8
    private const val EXTENDED = 16

    private val extended = setOf(0x21, 0x22, END, HOME, LEFT, UP, RIGHT, DOWN, 0x2C, 0x2D, 0x2E, WIN, 0x5C, 0x5D, 0x6F, 0x90, 0xA1, 0xA3, 0xA5)
    fun mods(vk: Int, mods: Int) = if (vk in extended) mods or EXTENDED else mods

    private val other = mapOf(
        KeyEvent.KEYCODE_DEL to BACKSPACE, KeyEvent.KEYCODE_TAB to TAB, KeyEvent.KEYCODE_ENTER to ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER to ENTER, KeyEvent.KEYCODE_DPAD_CENTER to ENTER,
        KeyEvent.KEYCODE_SHIFT_LEFT to SHIFT, KeyEvent.KEYCODE_SHIFT_RIGHT to 0xA1,
        KeyEvent.KEYCODE_CTRL_LEFT to CTRL, KeyEvent.KEYCODE_CTRL_RIGHT to 0xA3,
        KeyEvent.KEYCODE_ALT_LEFT to ALT, KeyEvent.KEYCODE_ALT_RIGHT to 0xA5,
        KeyEvent.KEYCODE_META_LEFT to WIN, KeyEvent.KEYCODE_META_RIGHT to 0x5C, KeyEvent.KEYCODE_MENU to 0x5D,
        KeyEvent.KEYCODE_BREAK to 0x13, KeyEvent.KEYCODE_CAPS_LOCK to 0x14, KeyEvent.KEYCODE_ESCAPE to ESC,
        KeyEvent.KEYCODE_SPACE to SPACE, KeyEvent.KEYCODE_PAGE_UP to 0x21, KeyEvent.KEYCODE_PAGE_DOWN to 0x22,
        KeyEvent.KEYCODE_MOVE_END to END, KeyEvent.KEYCODE_MOVE_HOME to HOME,
        KeyEvent.KEYCODE_DPAD_LEFT to LEFT, KeyEvent.KEYCODE_DPAD_UP to UP,
        KeyEvent.KEYCODE_DPAD_RIGHT to RIGHT, KeyEvent.KEYCODE_DPAD_DOWN to DOWN,
        KeyEvent.KEYCODE_SYSRQ to 0x2C, KeyEvent.KEYCODE_INSERT to 0x2D, KeyEvent.KEYCODE_FORWARD_DEL to 0x2E,
        KeyEvent.KEYCODE_NUM_LOCK to 0x90, KeyEvent.KEYCODE_SCROLL_LOCK to 0x91,
        KeyEvent.KEYCODE_NUMPAD_MULTIPLY to 0x6A, KeyEvent.KEYCODE_NUMPAD_ADD to 0x6B,
        KeyEvent.KEYCODE_NUMPAD_SUBTRACT to 0x6D, KeyEvent.KEYCODE_NUMPAD_DOT to 0x6E, KeyEvent.KEYCODE_NUMPAD_DIVIDE to 0x6F,
        KeyEvent.KEYCODE_SEMICOLON to 0xBA, KeyEvent.KEYCODE_EQUALS to 0xBB, KeyEvent.KEYCODE_COMMA to 0xBC,
        KeyEvent.KEYCODE_MINUS to 0xBD, KeyEvent.KEYCODE_PERIOD to 0xBE, KeyEvent.KEYCODE_SLASH to 0xBF,
        KeyEvent.KEYCODE_GRAVE to 0xC0, KeyEvent.KEYCODE_LEFT_BRACKET to 0xDB, KeyEvent.KEYCODE_BACKSLASH to 0xDC,
        KeyEvent.KEYCODE_RIGHT_BRACKET to 0xDD, KeyEvent.KEYCODE_APOSTROPHE to 0xDE,
    )

    /** a real keyboard's key as Windows knows it; null: not one a PC takes (volume, media) */
    fun of(keyCode: Int): Int? = when (keyCode) {
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> 0x41 + keyCode - KeyEvent.KEYCODE_A
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> 0x30 + keyCode - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> F1 + keyCode - KeyEvent.KEYCODE_F1
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> 0x60 + keyCode - KeyEvent.KEYCODE_NUMPAD_0
        else -> other[keyCode]
    }
}

/** a stick as a pointer: slow and exact near the middle, quick at the edge. fractions carry over */
internal class StickPointer(private val pxPerSecond: Float) {
    private var x = 0f
    private var y = 0f

    fun move(axisX: Int, axisY: Int, seconds: Float, scale: Float = 1f): Pair<Int, Int> {
        fun speed(a: Int): Float {
            val v = a / 32767f
            return sign(v) * abs(v).pow(2.2f) * pxPerSecond * scale
        }
        x += speed(axisX) * seconds
        y += speed(axisY) * seconds
        val dx = x.toInt()
        val dy = y.toInt()
        x -= dx
        y -= dy
        return dx to dy
    }
}

/** a TV remote's arrows as a pointer: a tap nudges it, holding one carries it across the screen */
internal class RemotePointer {
    private val down = LinkedHashSet<Pair<Int, Int>>()
    private var heldFor = 0f
    private var x = 0f
    private var y = 0f

    @Synchronized fun hold(arrow: Pair<Int, Int>, pressed: Boolean) {
        if (!pressed) down -= arrow
        else if (down.add(arrow)) {
            // moved at once: a quick press can be over before the next step looks
            x += arrow.first * NUDGE
            y += arrow.second * NUDGE
        }
    }

    @Synchronized fun letGo() {
        down.clear()
        x = 0f
        y = 0f
    }

    @Synchronized fun step(seconds: Float): Pair<Int, Int> {
        if (down.isEmpty()) {
            heldFor = 0f
            val left = x.toInt() to y.toInt()
            x = 0f
            y = 0f
            return left
        }
        heldFor += seconds
        val far = (SLOW + GAIN * heldFor).coerceAtMost(FAST) * seconds
        x += down.sumOf { it.first } * far
        y += down.sumOf { it.second } * far
        val dx = x.toInt()
        val dy = y.toInt()
        x -= dx
        y -= dy
        return dx to dy
    }

    companion object {
        const val NUDGE = 8f
        const val SLOW = 150f
        const val GAIN = 1100f
        const val FAST = 1500f
    }
}

/**
 * A streamed PC's mouse and keyboard: a real one over Bluetooth or USB, a
 * controller standing in for a mouse ([mouseMode]), the on-screen keyboard
 * ([keyboard]) and a phone's screen as a trackpad. It sends what the web player
 * sends (mouse_move, mouse_btn, mouse_wheel, key).
 *
 * An emulated game that can be typed in gets the same keys without a [mouse]:
 * its host plugs a keyboard into the console (services/emu_host game_keyboard.hpp).
 */
internal class PcControls(private val input: GameInput, scope: CoroutineScope, val mouse: Boolean = true) {
    /** where messages go; null between streams */
    @Volatile var send: ((String) -> Unit)? = null

    var mouseMode by mutableStateOf(false)
        private set
    var keyboardOpen by mutableStateOf(false)
        private set
    val keyboard = PcKeyboard(this)

    /** a real keyboard's keys are wanted: always on a PC, in an emulated game only when it takes one */
    var listening by mutableStateOf(mouse)

    /** the menu is up: nothing goes to the PC */
    @Volatile var paused = false
        set(value) {
            field = value
            if (value) letGo()
        }

    fun setMouse(on: Boolean) {
        mouseMode = on
        follow()
    }

    fun setKeyboard(open: Boolean) {
        keyboardOpen = open
        if (!open) keyboard.reset()
        follow()
        if (!mouse) "{\"type\":\"keyboard\",\"open\":$open}".let { if (numbered) log.add("keyboard", open, it) else send?.invoke(it) }
    }

    private fun follow() {
        input.clear()
        input.muted = mouseMode || keyboardOpen
        letGo()
    }

    // ── keys and buttons ────────────────────────────────────────────────
    // the channel doesn't resend what's lost, or keep order: a host that takes
    // numbered presses hears each several times and counts it once ([log]). an
    // older one hears a release three times over, so none leaves a key held
    private val log = PressLog(scope) { send?.invoke(it) }
    @Volatile private var numbered = false

    /** a new connection's other end answered, and reads input of [version] */
    fun answered(version: Int) {
        log.clear()
        numbered = version >= 3
    }

    private val held = ConcurrentHashMap<String, Int>()
    private val remote = RemotePointer()
    /** when the remote's OK went down (uptime); 0: it isn't, or it already right-clicked */
    @Volatile private var okSince = 0L
    private val scope = scope
    private var stamp = 0

    private fun press(id: String, msg: (Boolean) -> String, down: Boolean) {
        val mine = synchronized(this) { ++stamp }
        if (down) held[id] = mine else if (held.remove(id) == null) return
        if (numbered) return log.add(id, down, msg(down))
        send?.invoke(msg(down))
        if (down) return
        scope.launch(Dispatchers.Default) {
            for (wait in longArrayOf(25, 60)) {
                delay(wait)
                if (held.containsKey(id)) return@launch // pressed again since
                send?.invoke(msg(false))
            }
        }
    }

    fun key(vk: Int, down: Boolean, mods: Int = 0) =
        press("k$vk", { "{\"type\":\"key\",\"vk\":$vk,\"down\":$it,\"mods\":${Vk.mods(vk, mods)}}" }, down)

    fun button(button: Int, down: Boolean) {
        // a click lands where it was made, even when the move there got lost
        val at = if (numbered) where else ""
        if (mouse) press("b$button", { "{\"type\":\"mouse_btn\",\"button\":$button,\"down\":$it$at}" }, down)
    }

    /** the pointer on the PC's screen, for the next click. a mouse that only says how far has none */
    @Volatile private var where = ""

    fun move(dx: Int, dy: Int) {
        if (!mouse || dx == 0 && dy == 0) return
        where = ""
        send?.invoke("{\"type\":\"mouse_move\",\"dx\":$dx,\"dy\":$dy}")
    }

    /** the pointer at [x], [y] of a picture this big */
    fun point(x: Int, y: Int, w: Int, h: Int) {
        where = ",\"x\":$x,\"y\":$y,\"ref_w\":$w,\"ref_h\":$h"
        send?.invoke("{\"type\":\"mouse_pos\"$where}")
    }

    /** 120 is one notch; up and right are positive */
    fun wheel(dx: Int, dy: Int) {
        if (mouse && (dx != 0 || dy != 0)) send?.invoke("{\"type\":\"mouse_wheel\",\"dx\":$dx,\"dy\":$dy}")
    }

    /** nothing stays held on the PC: the menu, a stream ending, a mode changing */
    fun letGo() {
        remote.letGo()
        okSince = 0L
        for (id in held.keys.toList()) {
            val n = id.drop(1).toInt()
            if (id[0] == 'k') key(n, false) else button(n, false)
        }
    }

    // typed one key at a time, its modifiers really held around it, whatever the pace of the fingers
    private val typing = Channel<Pair<Int, Int>>(Channel.UNLIMITED)
    private val jobs = listOf(
        scope.launch(Dispatchers.Default) {
            for ((vk, mods) in typing) {
                val around = MODS.filter { mods and it.first != 0 }.map { it.second }
                around.forEach { key(it, true, mods) }
                if (around.isNotEmpty()) delay(12)
                key(vk, true, mods)
                delay(18)
                key(vk, false, mods)
                if (around.isNotEmpty()) delay(12)
                around.forEach { key(it, false) }
                delay(6)
            }
        },
        scope.launch(Dispatchers.Default) { controllerLoop() },
    )

    fun type(vk: Int, mods: Int = 0) {
        typing.trySend(vk to mods)
    }

    fun click(button: Int) {
        button(button, true)
        scope.launch(Dispatchers.Default) { delay(40); button(button, false) }
    }

    fun close() {
        letGo()
        jobs.forEach(Job::cancel)
        input.muted = false
        send = null
    }

    // ── a real keyboard ─────────────────────────────────────────────────
    fun onKey(event: KeyEvent): Boolean {
        val full = event.device?.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC && event.device?.isVirtual == false
        // a game without a keyboard of its own: what isn't for the one on screen is the app's
        if (!mouse && !(full && listening) && !keyboardOpen) return false
        if (!full && mouseMode && !keyboardOpen && onRemoteMouse(event)) return true
        val vk = Vk.of(event.keyCode) ?: return false
        if (!full) {
            // a TV remote: its arrows and OK. on the on-screen keyboard, or as the PC's arrows and Enter
            val arrow = ARROWS[event.keyCode]
            if (arrow == null && event.keyCode != KeyEvent.KEYCODE_DPAD_CENTER && event.keyCode != KeyEvent.KEYCODE_ENTER) return false
            if (keyboardOpen) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (arrow != null) keyboard.go(arrow.first, arrow.second) else if (event.repeatCount == 0) keyboard.pressSelected()
                }
                return true
            }
        }
        val meta = event.metaState
        val mods = (if (meta and KeyEvent.META_SHIFT_ON != 0) Vk.MOD_SHIFT else 0) or
            (if (meta and KeyEvent.META_CTRL_ON != 0) Vk.MOD_CTRL else 0) or
            (if (meta and KeyEvent.META_ALT_ON != 0) Vk.MOD_ALT else 0) or
            (if (meta and KeyEvent.META_META_ON != 0) Vk.MOD_WIN else 0)
        when (event.action) {
            KeyEvent.ACTION_DOWN -> key(vk, true, mods)
            KeyEvent.ACTION_UP -> key(vk, false, mods)
        }
        return true
    }

    // ── a TV remote as the mouse ────────────────────────────────────────
    /** the arrows move, OK clicks (held: a right click), rewind and fast forward scroll */
    private fun onRemoteMouse(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val arrow = ARROWS[event.keyCode]
        when {
            arrow != null -> remote.hold(arrow, down)
            event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER -> when {
                down -> if (event.repeatCount == 0) okSince = android.os.SystemClock.uptimeMillis()
                okSince != 0L -> { okSince = 0L; click(LEFT) }
            }
            event.keyCode == KeyEvent.KEYCODE_MEDIA_REWIND -> if (down) wheel(0, 120)
            event.keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (down) wheel(0, -120)
            else -> return false
        }
        return true
    }

    // ── a real mouse ────────────────────────────────────────────────────
    /** the picture in the window (left, top, width, height), for a mouse that isn't captured */
    @Volatile var picture: IntArray? = null
    private var buttons = 0
    private var restX = 0f
    private var restY = 0f

    fun onMouse(event: MotionEvent): Boolean {
        if (!mouse) return false
        val captured = event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)
        if (!captured && !event.isFromSource(InputDevice.SOURCE_MOUSE)) return false
        if (captured) {
            var dx = event.x
            var dy = event.y
            for (i in 0 until event.historySize) {
                dx += event.getHistoricalX(i)
                dy += event.getHistoricalY(i)
            }
            // what's left of a pixel counts with the next move: a slow aim lost it all
            dx += restX
            dy += restY
            val x = dx.roundToInt()
            val y = dy.roundToInt()
            restX = dx - x
            restY = dy - y
            if (x != 0 || y != 0) move(x, y)
        } else picture?.let { (left, top, w, h) ->
            if (w > 0 && h > 0) {
                val x = (event.x - left).roundToInt().coerceIn(0, w)
                val y = (event.y - top).roundToInt().coerceIn(0, h)
                point(x, y, w, h)
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
            wheel(
                (event.getAxisValue(MotionEvent.AXIS_HSCROLL) * 120).roundToInt(),
                (event.getAxisValue(MotionEvent.AXIS_VSCROLL) * 120).roundToInt(),
            )
        }
        // a finger-like press (ACTION_DOWN) without buttonState is the main button
        val now = if (event.actionMasked == MotionEvent.ACTION_CANCEL) 0 else event.buttonState
        for ((bit, button) in BUTTONS) if ((now xor buttons) and bit != 0) button(button, now and bit != 0)
        buttons = now
        return true
    }

    // ── a controller as the mouse, and driving the on-screen keyboard ───
    private suspend fun controllerLoop() {
        val pointer = StickPointer(1900f)
        val scroll = StickPointer(1500f)
        var before = 0
        var on = false
        var repeatAt = 0L
        var last = System.nanoTime()
        while (scope.isActive) {
            delay(8)
            val t = System.nanoTime()
            val seconds = ((t - last) / 1e9f).coerceAtMost(0.05f)
            last = t
            val active = (mouseMode || keyboardOpen) && !paused
            val mask = input.rawMask()
            if (!active || !on) {
                on = active
                before = mask // what was down when the mode began isn't a press
                continue
            }
            val axes = input.rawAxes()
            val slow = !keyboardOpen && mask and bit(GameInput.RETRO_L) != 0
            pointer.move(axes[0], axes[1], seconds, if (slow) 0.35f else 1f).let { (dx, dy) -> move(dx, dy) }
            scroll.move(axes[2], axes[3], seconds).let { (dx, dy) -> wheel(dx, -dy) }
            remote.step(seconds).let { (dx, dy) -> move(dx, dy) }
            val ok = okSince
            if (ok != 0L && android.os.SystemClock.uptimeMillis() - ok >= OK_HOLD_MS) {
                okSince = 0L
                click(RIGHT)
            }
            val changed = mask xor before
            for (b in 0..GameInput.RETRO_R3) if (changed and bit(b) != 0) pressed(b, mask and bit(b) != 0)
            // a held arrow walks the on-screen keyboard; a held backspace keeps deleting
            val holding = mask and REPEATS
            val now = t / 1_000_000
            if (!keyboardOpen || holding == 0) repeatAt = 0
            else if (changed and REPEATS != 0 || repeatAt == 0L) repeatAt = now + 380
            else if (now >= repeatAt) {
                repeatAt = now + 85
                for (b in 0..GameInput.RETRO_R3) if (holding and bit(b) != 0) pressed(b, true)
            }
            before = mask
        }
    }

    private fun pressed(b: Int, down: Boolean) {
        when (b) {
            GameInput.RETRO_R2 -> return button(LEFT, down)
            GameInput.RETRO_L2 -> return button(RIGHT, down)
        }
        if (keyboardOpen) {
            if (!down) return
            when (b) {
                GameInput.RETRO_UP -> keyboard.go(0, -1)
                GameInput.RETRO_DOWN -> keyboard.go(0, 1)
                GameInput.RETRO_LEFT -> keyboard.go(-1, 0)
                GameInput.RETRO_RIGHT -> keyboard.go(1, 0)
                GameInput.RETRO_B -> keyboard.pressSelected()
                GameInput.RETRO_Y -> type(Vk.BACKSPACE)
                GameInput.RETRO_X -> type(Vk.SPACE)
                GameInput.RETRO_START -> type(Vk.ENTER)
                GameInput.RETRO_L -> keyboard.shiftKey()
                GameInput.RETRO_R -> keyboard.flipPage()
                GameInput.RETRO_A -> setKeyboard(false)
            }
            return
        }
        when (b) {
            GameInput.RETRO_B -> button(LEFT, down)
            GameInput.RETRO_Y -> button(RIGHT, down)
            GameInput.RETRO_UP -> key(Vk.UP, down)
            GameInput.RETRO_DOWN -> key(Vk.DOWN, down)
            GameInput.RETRO_LEFT -> key(Vk.LEFT, down)
            GameInput.RETRO_RIGHT -> key(Vk.RIGHT, down)
            GameInput.RETRO_A -> key(Vk.ESC, down)
            GameInput.RETRO_START -> key(Vk.ENTER, down)
            GameInput.RETRO_X -> if (down) setKeyboard(true)
        }
    }

    companion object {
        const val LEFT = 1
        /** OK held this long is a right click */
        private const val OK_HOLD_MS = 500L
        const val MIDDLE = 2
        const val RIGHT = 3
        private fun bit(b: Int) = 1 shl b
        private val REPEATS = bit(GameInput.RETRO_UP) or bit(GameInput.RETRO_DOWN) or bit(GameInput.RETRO_LEFT) or
            bit(GameInput.RETRO_RIGHT) or bit(GameInput.RETRO_Y)
        private val MODS = listOf(Vk.MOD_CTRL to Vk.CTRL, Vk.MOD_ALT to Vk.ALT, Vk.MOD_WIN to Vk.WIN, Vk.MOD_SHIFT to Vk.SHIFT)
        private val BUTTONS = listOf(
            MotionEvent.BUTTON_PRIMARY to LEFT, MotionEvent.BUTTON_SECONDARY to RIGHT, MotionEvent.BUTTON_TERTIARY to MIDDLE,
            MotionEvent.BUTTON_BACK to 4, MotionEvent.BUTTON_FORWARD to 5,
        )
        private val ARROWS = mapOf(
            KeyEvent.KEYCODE_DPAD_UP to (0 to -1), KeyEvent.KEYCODE_DPAD_DOWN to (0 to 1),
            KeyEvent.KEYCODE_DPAD_LEFT to (-1 to 0), KeyEvent.KEYCODE_DPAD_RIGHT to (1 to 0),
        )

        /** a mouse or a trackpad is connected */
        fun mouseConnected(): Boolean = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
            .any { !it.isVirtual && it.supportsSource(InputDevice.SOURCE_MOUSE) && !GameInput.isGameController(it, it.sources) }
    }
}

/** one key on the on-screen keyboard. [up]: what Shift makes of it */
internal data class PcKey(
    val label: String,
    val vk: Int = 0,
    val up: String? = null,
    /** typed with Shift held whatever the Shift key says ("!" is Shift and 1) */
    val shifted: Boolean = false,
    val width: Float = 1f,
    /** Ctrl, Alt, Win and Shift wait for the next key */
    val mod: Int = 0,
    val flips: Boolean = false,
)

/** the on-screen keyboard: its two pages, what's picked, and the modifiers waiting for a key */
internal class PcKeyboard(private val pc: PcControls) {
    var symbols by mutableStateOf(false)
        private set
    var row by mutableIntStateOf(1)
        private set
    var column by mutableIntStateOf(1)
        private set
    /** Ctrl, Alt, Win and Shift, for the next key only */
    var waiting by mutableIntStateOf(0)
        private set
    /** Shift pressed twice: until it's pressed again */
    var locked by mutableStateOf(false)
        private set
    /** the PC's text box can be right behind it: at the top instead */
    var atTop by mutableStateOf(false)

    val rows: List<List<PcKey>> get() = if (symbols) SYMBOLS else LETTERS
    val shift: Boolean get() = locked || waiting and Vk.MOD_SHIFT != 0
    val selected: PcKey get() = rows[row][column]

    fun go(dx: Int, dy: Int) {
        if (dx != 0) column = (column + dx).mod(rows[row].size)
        if (dy != 0) {
            // to the key right above or below, whatever their widths
            val at = middle(rows[row], column)
            row = (row + dy).mod(rows.size)
            val next = rows[row]
            fun off(i: Int) = abs(middle(next, i) - at)
            // the one it's over, a wide Space included; between two, the nearer
            column = next.indices.minWith(compareBy({ (off(it) - next[it].width / 2).coerceAtLeast(0f) }, { off(it) }))
        }
    }

    fun pressSelected() = press(selected)

    /** a finger lands on it */
    fun touch(r: Int, c: Int) {
        row = r
        column = c
        pressSelected()
    }

    fun press(key: PcKey) {
        when {
            key.flips -> flipPage()
            key.vk == CAPS -> { locked = !locked; waiting = waiting and Vk.MOD_SHIFT.inv() }
            key.mod == Vk.MOD_SHIFT -> shiftKey()
            // on its own, pressed twice, it's the key itself (Win opens Start)
            key.mod != 0 && waiting and key.mod != 0 -> { waiting = waiting and key.mod.inv(); pc.type(key.vk) }
            key.mod != 0 -> waiting = waiting or key.mod
            else -> {
                val mods = waiting or (if (key.shifted || shift) Vk.MOD_SHIFT else 0)
                pc.type(key.vk, mods)
                waiting = 0
            }
        }
    }

    fun shiftKey() {
        when {
            locked -> locked = false
            waiting and Vk.MOD_SHIFT != 0 -> { waiting = waiting and Vk.MOD_SHIFT.inv(); locked = true }
            else -> waiting = waiting or Vk.MOD_SHIFT
        }
    }

    fun flipPage() {
        symbols = !symbols
        column = column.coerceAtMost(rows[row].lastIndex)
    }

    fun reset() {
        waiting = 0
        locked = false
        symbols = false
        row = 1
        column = 1
    }

    companion object {
        /** capitals here, not the PC's own Caps Lock: the keys on screen always say what they type */
        const val CAPS = 0x14
        private fun middle(row: List<PcKey>, i: Int): Float = row.take(i).sumOf { it.width.toDouble() }.toFloat() + row[i].width / 2
        private fun letters(s: String) = s.map { PcKey("$it", it.uppercaseChar().code, up = "${it.uppercaseChar()}") }
        private fun marks(vararg k: Pair<String, Int>) = k.map { PcKey(it.first, it.second, shifted = true) }
        private val bottom = listOf(
            PcKey("Ctrl", Vk.CTRL, width = 1.2f, mod = Vk.MOD_CTRL), PcKey("Alt", Vk.ALT, width = 1.1f, mod = Vk.MOD_ALT),
            PcKey("Win", Vk.WIN, width = 1.1f, mod = Vk.MOD_WIN), PcKey("Space", Vk.SPACE, width = 4.6f),
            PcKey("←", Vk.LEFT), PcKey("↓", Vk.DOWN), PcKey("→", Vk.RIGHT),
        )
        private val shiftKey = PcKey("Shift", Vk.SHIFT, width = 1.5f, mod = Vk.MOD_SHIFT)
        private val esc = PcKey("Esc", Vk.ESC)
        private val back = PcKey("⌫", Vk.BACKSPACE, width = 1.5f)
        private val tab = PcKey("Tab", Vk.TAB, width = 1.5f)
        private val enter = PcKey("Enter", Vk.ENTER, width = 1.5f)

        val LETTERS: List<List<PcKey>> = listOf(
            listOf(esc) + "1234567890".zip("!@#$%^&*()").map { (c, up) -> PcKey("$c", c.code, up = "$up") } + back,
            listOf(tab) + letters("qwertyuiop") + PcKey("-", 0xBD, up = "_"),
            listOf(PcKey("Caps", CAPS)) + letters("asdfghjkl") + PcKey("'", 0xDE, up = "\"") + enter,
            listOf(shiftKey) + letters("zxcvbnm") + PcKey(",", 0xBC, up = "<") + PcKey(".", 0xBE, up = ">") +
                PcKey("/", 0xBF, up = "?") + PcKey("↑", Vk.UP),
            listOf(PcKey("#+=", width = 1.5f, flips = true)) + bottom,
        )
        val SYMBOLS: List<List<PcKey>> = listOf(
            listOf(esc) + marks("!" to 0x31, "@" to 0x32, "#" to 0x33, "$" to 0x34, "%" to 0x35, "^" to 0x36, "&" to 0x37, "*" to 0x38, "(" to 0x39, ")" to 0x30) + back,
            listOf(tab, PcKey("-", 0xBD), PcKey("=", 0xBB), PcKey("[", 0xDB), PcKey("]", 0xDD), PcKey("\\", 0xDC), PcKey("`", 0xC0)) +
                marks("_" to 0xBD, "+" to 0xBB, "{" to 0xDB, "}" to 0xDD, "|" to 0xDC),
            (0..8).map { PcKey("F${it + 1}", Vk.F1 + it) } + PcKey("Home", Vk.HOME) + PcKey("End", Vk.END) + enter,
            listOf(shiftKey) + marks("<" to 0xBC, ">" to 0xBE, "?" to 0xBF, "\"" to 0xDE, "~" to 0xC0) + PcKey(";", 0xBA, up = ":") + PcKey("Del", 0x2E) +
                (9..11).map { PcKey("F${it + 1}", Vk.F1 + it) } + PcKey("↑", Vk.UP),
            listOf(PcKey("ABC", width = 1.5f, flips = true)) + bottom,
        )
    }
}
