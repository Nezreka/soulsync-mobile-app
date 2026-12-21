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
import kotlin.math.hypot

/**
 * A DualSense plugged in with a cable: rumble, adaptive triggers and motion,
 * as the desktop player gets them through WebHID (dualsense-webhid.ts). Over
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
    private val PADS = setOf(0x0ce6, 0x0df2) // DualSense, DualSense Edge
    private const val ASK = "net.ssync.app.DUALSENSE_USB"

    @Volatile private var conn: UsbDeviceConnection? = null
    @Volatile private var intf: UsbInterface? = null
    @Volatile private var asked = false

    /** what was last sent, so a rumble keeps the triggers and the other way round */
    private val triggers = IntArray(22).also { it[0] = 0x05; it[11] = 0x05 }
    @Volatile private var rumble = intArrayOf(0, 0)
    @Volatile private var rumbleUntil = 0L

    val ready: Boolean get() = conn != null

    fun plugged(context: Context): UsbDevice? {
        val usb = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return null
        return usb.deviceList.values.firstOrNull { it.vendorId == SONY && it.productId in PADS }
    }

    /** open it when it's plugged in, asking once for the system's permission. true: open now */
    fun attach(context: Context): Boolean {
        if (conn != null) return true
        val dev = plugged(context) ?: return false
        val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager
        if (usb.hasPermission(dev)) return open(usb, dev)
        if (asked) return false
        asked = true
        val app = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                runCatching { app.unregisterReceiver(this) }
                asked = false
                if (i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) open(usb, dev)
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

    private fun send(withTriggers: Boolean) {
        val c = conn ?: return
        val i = intf ?: return
        val r = report(rumble[0], rumble[1], if (withTriggers) triggers else null)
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

    private val orient = Orientation()
    private var lastAt = 0L

    /** the controller's gyro (rad/s), accelerometer (g) and orientation, or null when it doesn't answer */
    fun motion(): Triple<FloatArray, FloatArray, FloatArray>? {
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
        return Triple(m.first, m.second, q)
    }

    fun resetOrientation() {
        orient.reset()
        lastAt = 0L
    }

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
