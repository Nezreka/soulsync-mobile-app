package net.ssync.app.games

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import android.view.InputDevice
import kotlin.math.hypot

/**
 * A DualSense plugged in with a cable: rumble, adaptive triggers, motion, the
 * fingers on its touchpad and the color of its light, as the desktop player
 * gets them through WebHID (dualsense-webhid.ts). Over
 * Bluetooth Android gives an app none of it; over USB it does, through its
 * own USB host support.
 *
 * Nothing is claimed: Android keeps reading the buttons and sticks as it does
 * for any controller. Reports go through the control endpoint (HID SET_REPORT
 * and GET_REPORT), which an app may use beside the system's own driver.
 */
object DualSenseUsb {
    private const val TAG = "DualSenseUsb"
    private const val SONY = 0x054c
    internal val PADS = setOf(0x0ce6, 0x0df2) // DualSense, DualSense Edge
    private const val ASK = "net.ssync.app.DUALSENSE_USB"
    /** a PlayStation's own blue, what the light goes back to */
    private const val OWN_LIGHT = 0x000040

    @Volatile private var conn: UsbDeviceConnection? = null
    @Volatile private var intf: UsbInterface? = null
    @Volatile private var asked = false
    /** the one somebody said no for: not asked again until it's plugged in anew */
    @Volatile private var refused: String? = null

    /** what was last sent, so a rumble keeps the triggers and the other way round */
    private val triggers = IntArray(22).also { it[0] = 0x05; it[11] = 0x05 }
    @Volatile private var rumble = intArrayOf(0, 0)
    @Volatile private var rumbleUntil = 0L
    /** the color a game gave its light; -1: none did */
    @Volatile private var light = -1

    val ready: Boolean get() = conn != null

    fun isOne(vendor: Int, product: Int) = vendor == SONY && product in PADS
    fun isOne(pad: InputDevice) = isOne(pad.vendorId, pad.productId)

    /**
     * does a player's rumble belong to the one on the cable? it may only be charging there while
     * somebody plays with another. [theirs], [mine]: that player, and this screen's own, hold a
     * DualSense (null: nobody knows). of two, the cable's is taken for this screen's own player's
     */
    fun shakesFor(own: Boolean, theirs: Boolean?, mine: Boolean?): Boolean =
        if (own) theirs != false else theirs == true && mine != true

    fun plugged(context: Context): UsbDevice? {
        val usb = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return null
        return usb.deviceList.values.firstOrNull { isOne(it.vendorId, it.productId) }
    }

    /** the emulated consoles whose games rumble: worth the system's question. a PC and a PS5 always are */
    internal val RUMBLES = setOf("n64", "psx", "ps1", "ps2", "ps3", "gc", "gamecube", "dc", "dreamcast", "xbox", "xbox360", "gba", "gbc")

    /** open it when it's plugged in, asking once for the system's permission ([ask]). true: open now */
    fun attach(context: Context, ask: Boolean = true): Boolean {
        if (conn != null) return true
        val dev = plugged(context) ?: return false
        val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager
        if (usb.hasPermission(dev)) return open(usb, dev)
        if (!ask || asked || dev.deviceName == refused) return false
        asked = true
        val app = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                runCatching { app.unregisterReceiver(this) }
                asked = false
                if (i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) open(usb, dev) else refused = dev.deviceName
            }
        }
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, IntentFilter(ASK), Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(receiver, IntentFilter(ASK))
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        usb.requestPermission(dev, PendingIntent.getBroadcast(app, 0, Intent(ASK).setPackage(app.packageName), flags))
        return false
    }

    private fun open(usb: UsbManager, dev: UsbDevice): Boolean {
        val hid = (0 until dev.interfaceCount).map { dev.getInterface(it) }
            .firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_HID } ?: return false
        val c = runCatching { usb.openDevice(dev) }.getOrNull() ?: return false
        conn = c
        intf = hid
        Log.i(TAG, "open, interface ${hid.id}")
        return true
    }

    fun close() {
        val c = conn ?: return
        reset()
        if (light >= 0) write(lightReport(OWN_LIGHT))
        light = -1
        conn = null
        intf = null
        runCatching { c.close() }
    }

    /** CHIAKI_EVENT_TRIGGER_EFFECTS: each trigger's mode and its ten values */
    fun setTriggers(typeLeft: Int, left: IntArray, typeRight: Int, right: IntArray) {
        triggers[0] = typeRight
        for (i in 0 until 10) triggers[1 + i] = right.getOrElse(i) { 0 }
        triggers[11] = typeLeft
        for (i in 0 until 10) triggers[12 + i] = left.getOrElse(i) { 0 }
        send(withTriggers = true)
    }

    /** 0..255 each; it stops by itself after [holdMs] unless asked again (a lost stop never buzzes on) */
    fun setRumble(strong: Int, weak: Int, holdMs: Long = 220L) {
        rumbleUntil = if (strong > 0 || weak > 0) System.nanoTime() + holdMs * 1_000_000 else 0L
        if (strong == rumble[0] && weak == rumble[1]) return
        rumble = intArrayOf(strong.coerceIn(0, 255), weak.coerceIn(0, 255))
        send(withTriggers = false)
    }

    /** the color a game gives its light, 0xRRGGBB. the stream says it over and over, the controller hears it once */
    fun setLight(rgb: Int) {
        if (conn == null || rgb == light) return
        val first = light < 0
        light = rgb
        if (first) write(lightReport(null))
        write(lightReport(rgb))
    }

    /** called often: a rumble nobody renewed stops */
    fun tick() {
        val until = rumbleUntil
        if (until != 0L && System.nanoTime() > until) setRumble(0, 0)
    }

    /** triggers back to off and the motors still, before letting go */
    fun reset() {
        triggers.fill(0); triggers[0] = 0x05; triggers[11] = 0x05
        rumble = intArrayOf(0, 0)
        rumbleUntil = 0L
        send(withTriggers = true)
    }

    private fun send(withTriggers: Boolean) = write(report(rumble[0], rumble[1], if (withTriggers) triggers else null))

    private fun write(r: ByteArray) {
        val c = conn ?: return
        val i = intf ?: return
        // HID SET_REPORT, output report 2
        val n = c.controlTransfer(0x21, 0x09, (2 shl 8) or 0x02, i.id, r, r.size, 100)
        if (n < 0) Log.w(TAG, "a report wasn't taken ($n)")
    }

    /**
     * the USB output report 0x02: the desktop player's buildDualSenseOutputReport,
     * with the report id in front. [trig]: right mode + 10, left mode + 10
     */
    fun report(strong: Int, weak: Int, trig: IntArray?): ByteArray {
        val b = ByteArray(48)
        b[0] = 0x02
        val p = 1
        b[p + 0] = 0x02
        b[p + 1] = 0x40
        b[p + 2] = weak.toByte()
        b[p + 3] = strong.toByte()
        b[p + 38] = 0x04
        if (trig != null) {
            b[p + 0] = (b[p + 0].toInt() or 0x04 or 0x08).toByte()
            for (k in 0 until 11) b[p + 10 + k] = trig[k].toByte()
            for (k in 0 until 11) b[p + 21 + k] = trig[11 + k].toByte()
        }
        return b
    }

    /** its light alone, so a rumble going on stays as it is. null: it shows what it's told from now on, not its own start-up show */
    fun lightReport(rgb: Int?): ByteArray {
        val b = ByteArray(48)
        b[0] = 0x02
        val p = 1
        if (rgb == null) {
            b[p + 38] = 0x02
            b[p + 41] = 0x02
        } else {
            b[p + 1] = 0x04
            for (k in 0..2) b[p + 44 + k] = (rgb shr (16 - 8 * k)).toByte()
        }
        return b
    }

    /** what it says of itself: gyro (rad/s), accelerometer (g), orientation, the fingers on its touchpad, and whether that's pressed */
    class Now(val gyro: FloatArray, val accel: FloatArray, val orient: FloatArray, val fingers: List<Finger>, val pressed: Boolean)

    /** [id] counts up with every touch; 0..1919 and 0..1079 */
    data class Finger(val id: Int, val x: Int, val y: Int)

    private val orient = Orientation()
    private var lastAt = 0L

    /** null when it doesn't answer */
    fun read(): Now? {
        val c = conn ?: return null
        val i = intf ?: return null
        val buf = ByteArray(64)
        // HID GET_REPORT, input report 1
        val n = c.controlTransfer(0xA1, 0x01, (1 shl 8) or 0x01, i.id, buf, buf.size, 20)
        if (n < 28) return null
        val off = if (buf[0].toInt() == 0x01) 1 else 0
        val m = parseMotion(buf, off) ?: return null
        val now = System.nanoTime()
        val q = orient.update(m.first, m.second, if (lastAt == 0L) 0f else ((now - lastAt) / 1e9f))
        lastAt = now
        return Now(m.first, m.second, q, parseFingers(buf, off, n), touchpadPressed(buf, off))
    }

    fun resetOrientation() {
        orient.reset()
        lastAt = 0L
    }

    /** two at most, at 32 after the report id: its number (the top bit: nobody's on it), then x and y in 12 bits each */
    fun parseFingers(b: ByteArray, off: Int, size: Int = b.size): List<Finger> {
        if (size < off + 40) return emptyList()
        return listOf(off + 32, off + 36).mapNotNull { at ->
            fun u(i: Int) = b[at + i].toInt() and 0xFF
            if (u(0) and 0x80 != 0) null else Finger(u(0), u(1) or ((u(2) and 0x0F) shl 8), (u(2) shr 4) or (u(3) shl 4))
        }
    }

    /** the third of the buttons' bytes, beside the PS button and the mute button */
    fun touchpadPressed(b: ByteArray, off: Int): Boolean = b[off + 9].toInt() and 0x02 != 0

    /** gyro at 15 and accelerometer at 21 after the report id (hid-playstation.c), little-endian */
    fun parseMotion(b: ByteArray, off: Int): Pair<FloatArray, FloatArray>? {
        if (b.size < off + 27) return null
        fun s16(at: Int) = ((b[at].toInt() and 0xFF) or (b[at + 1].toInt() shl 8)).toShort().toInt()
        val g = (2000.0 / 32768.0 * Math.PI / 180.0).toFloat()
        val a = 1f / 8192f
        return floatArrayOf(s16(off + 15) * g, s16(off + 17) * g, s16(off + 19) * g) to
            floatArrayOf(s16(off + 21) * a, s16(off + 23) * a, s16(off + 25) * a)
    }

    /** the desktop player's DualSenseOrientationFilter: the gyro integrated, nudged toward gravity */
    class Orientation {
        private var x = 0f; private var y = 0f; private var z = 0f; private var w = 1f

        fun reset() { x = 0f; y = 0f; z = 0f; w = 1f }

        fun update(gyro: FloatArray, accel: FloatArray, dtIn: Float): FloatArray {
            val dt = dtIn.coerceIn(0f, 0.1f)
            if (dt > 0f) {
                val (gx, gy, gz) = gyro
                val h = 0.5f * dt
                val dx = (w * gx + y * gz - z * gy) * h
                val dy = (w * gy - x * gz + z * gx) * h
                val dz = (w * gz + x * gy - y * gx) * h
                val dw = (-x * gx - y * gy - z * gz) * h
                x += dx; y += dy; z += dz; w += dw
                val an = hypot(hypot(accel[0], accel[1]), accel[2])
                if (an > 0.7f && an < 1.3f) {
                    val ax = accel[0] / an; val ay = accel[1] / an; val az = accel[2] / an
                    val vx = 2 * (x * y - w * z); val vy = 1 - 2 * (x * x + z * z); val vz = 2 * (y * z + w * x)
                    val ex = ay * vz - az * vy; val ey = az * vx - ax * vz; val ez = ax * vy - ay * vx
                    val k = 0.02f
                    x += (w * ex + y * ez - z * ey) * k
                    y += (w * ey - x * ez + z * ex) * k
                    z += (w * ez + x * ey - y * ex) * k
                    w += (-x * ex - y * ey - z * ez) * k
                }
                val n = hypot(hypot(x, y), hypot(z, w))
                if (n > 1e-6f) { x /= n; y /= n; z /= n; w /= n } else reset()
            }
            return floatArrayOf(x, y, z, w)
        }
    }
}

/** what the fingers on a touchpad did since the last look, in the 1920 by 942 a stream takes them in */
internal class TouchpadFingers(private val say: (action: String, id: Int, x: Int, y: Int) -> Unit) {
    private val on = LinkedHashMap<Int, DualSenseUsb.Finger>()

    fun read(now: List<DualSenseUsb.Finger>) {
        for (last in on.values.filter { was -> now.none { it.id == was.id } }) {
            on.remove(last.id)
            tell("up", last)
        }
        for (f in now) {
            val last = on.put(f.id, f)
            if (last != f) tell(if (last == null) "down" else "move", f)
        }
    }

    // numbers of their own, beside the fingers that touch the picture
    private fun tell(action: String, f: DualSenseUsb.Finger) = say(action, 1000 + f.id, f.x, f.y * 942 / 1079)
}

/** does this device give a game the fast sound path? Dolby processing (a Shield's) takes it away, ~265 ms */
object GameAudio {
    fun fastPath(rate: Int = 48000): Boolean? = runCatching {
        val fmt = android.media.AudioFormat.Builder().setSampleRate(rate)
            .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_STEREO).build()
        val t = android.media.AudioTrack.Builder()
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_GAME).build())
            .setAudioFormat(fmt)
            .setPerformanceMode(android.media.AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        try {
            t.performanceMode == android.media.AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
        } finally {
            t.release()
        }
    }.getOrNull()
}
