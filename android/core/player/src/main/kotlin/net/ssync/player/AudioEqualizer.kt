package net.ssync.player

import android.content.SharedPreferences
import android.media.audiofx.Equalizer
import android.util.Log
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * plexamp's equalizer: presets and a five band custom curve, on every song
 * this device plays (both decks of the crossfade, so a fade doesn't jump
 * between an equalized song and a flat one).
 *
 * a curve is five gains at fixed centres (60 Hz to 14 kHz). a device's
 * equalizer has its own bands (usually five, sometimes more or fewer, at
 * its own centres), so each device band takes the curve's gain at its
 * centre, read off the curve on a log scale and held inside what the
 * device can do. the maths is pure ([EqCurves]) and tested; [AudioEqualizer]
 * is the thin part that talks to android.
 *
 * settings live in the device prefs the service already reads, and a
 * change applies at once, mid-song, through a prefs listener.
 */
object EqCurves {
    const val KEY_ENABLED = "eq_enabled"
    const val KEY_PRESET = "eq_preset"
    const val KEY_CUSTOM = "eq_custom"

    /** the curve's five centres, in Hz */
    val CENTERS_HZ = intArrayOf(60, 230, 910, 3600, 14000)
    val BAND_LABELS = listOf("60", "230", "910", "3.6k", "14k")
    const val MAX_DB = 12f

    data class Preset(val key: String, val label: String, val gainsDb: List<Float>)

    val PRESETS: List<Preset> = listOf(
        Preset("flat", "Flat", listOf(0f, 0f, 0f, 0f, 0f)),
        Preset("bass", "Bass boost", listOf(6f, 4f, 0f, 0f, 0f)),
        Preset("treble", "Treble boost", listOf(0f, 0f, 0f, 3f, 6f)),
        Preset("loudness", "Loudness", listOf(5f, 2f, -1f, 2f, 4f)),
        Preset("vocal", "Vocal", listOf(-2f, -1f, 3f, 3f, 0f)),
        Preset("rock", "Rock", listOf(4f, 2f, -1f, 2f, 4f)),
        Preset("electronic", "Electronic", listOf(5f, 3f, 0f, 2f, 4f)),
        Preset("hiphop", "Hip-hop", listOf(5f, 3f, 0f, 1f, 2f)),
        Preset("acoustic", "Acoustic", listOf(3f, 1f, 1f, 2f, 2f)),
        Preset("classical", "Classical", listOf(3f, 2f, -1f, 2f, 3f)),
        Preset("small", "Small speakers", listOf(-3f, 0f, 2f, 3f, 1f)),
        Preset("night", "Late night", listOf(-3f, -1f, 2f, 1f, -2f)),
    )

    fun preset(key: String?): Preset? = PRESETS.firstOrNull { it.key == key }

    /** "3,0,-2,1,4" from the prefs; anything unreadable is flat */
    fun parseCustom(raw: String?): List<Float> {
        val parts = raw?.split(",")?.mapNotNull { it.trim().toFloatOrNull() }.orEmpty()
        if (parts.size != CENTERS_HZ.size) return List(CENTERS_HZ.size) { 0f }
        return parts.map { it.coerceIn(-MAX_DB, MAX_DB) }
    }

    fun formatCustom(gains: List<Float>): String = gains.joinToString(",") { ((it * 2).roundToInt() / 2f).toString() }

    /** the curve to play: a preset's, or "custom"'s from the prefs */
    fun gainsFor(presetKey: String?, customRaw: String?): List<Float> =
        if (presetKey == "custom") parseCustom(customRaw) else (preset(presetKey) ?: PRESETS.first()).gainsDb

    /** the curve's gain at [hz], on a log frequency scale, flat past the ends */
    fun gainAt(gains: List<Float>, hz: Int): Float {
        if (hz <= CENTERS_HZ.first()) return gains.first()
        if (hz >= CENTERS_HZ.last()) return gains.last()
        val x = ln(hz.toDouble())
        for (i in 0 until CENTERS_HZ.size - 1) {
            val a = ln(CENTERS_HZ[i].toDouble())
            val b = ln(CENTERS_HZ[i + 1].toDouble())
            if (x <= b) {
                val t = ((x - a) / (b - a)).toFloat()
                return gains[i] + (gains[i + 1] - gains[i]) * t
            }
        }
        return gains.last()
    }

    /**
     * each device band's level in millibels: the curve at the band's centre
     * ([bandCentersMilliHz], as android reports them), held in the device's
     * range
     */
    fun bandLevels(gains: List<Float>, bandCentersMilliHz: IntArray, minMb: Int, maxMb: Int): ShortArray =
        ShortArray(bandCentersMilliHz.size) { i ->
            val db = gainAt(gains, bandCentersMilliHz[i] / 1000)
            (db * 100).roundToInt().coerceIn(minMb, maxMb).toShort()
        }

    /** is this curve flat (nothing to do: leave the device's equalizer off) */
    fun isFlat(gains: List<Float>): Boolean = gains.all { abs(it) < 0.05f }
}

/** the android side: one [Equalizer] per audio session the service plays on */
class AudioEqualizer(private val prefs: SharedPreferences) {
    private val bySession = HashMap<Int, Equalizer>()
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == EqCurves.KEY_ENABLED || key == EqCurves.KEY_PRESET || key == EqCurves.KEY_CUSTOM) applyAll()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    /** start shaping a session (a deck's audio). a session id of 0 or less isn't one yet */
    fun attach(sessionId: Int) {
        if (sessionId <= 0 || bySession.containsKey(sessionId)) return
        val eq = runCatching { Equalizer(0, sessionId) }.getOrElse {
            // some devices have no equalizer effect: the music plays as it is
            Log.w(TAG, "no equalizer for session $sessionId: ${it.message}")
            return
        }
        bySession[sessionId] = eq
        apply(eq)
    }

    /** a deck moved to a new session: shape the new one, let go of the old */
    fun moveSession(oldId: Int, newId: Int) {
        if (oldId == newId) return
        bySession.remove(oldId)?.let { runCatching { it.release() } }
        attach(newId)
    }

    fun release() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        bySession.values.forEach { runCatching { it.release() } }
        bySession.clear()
    }

    private fun applyAll() = bySession.values.forEach { apply(it) }

    private fun apply(eq: Equalizer) {
        runCatching {
            val on = prefs.getBoolean(EqCurves.KEY_ENABLED, false)
            val gains = EqCurves.gainsFor(prefs.getString(EqCurves.KEY_PRESET, "flat"), prefs.getString(EqCurves.KEY_CUSTOM, null))
            if (!on || EqCurves.isFlat(gains)) {
                eq.enabled = false
                return
            }
            val n = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            val centers = IntArray(n) { eq.getCenterFreq(it.toShort()) }
            val levels = EqCurves.bandLevels(gains, centers, range[0].toInt(), range[1].toInt())
            for (b in 0 until n) eq.setBandLevel(b.toShort(), levels[b])
            eq.enabled = true
        }.onFailure { Log.w(TAG, "couldn't apply the equalizer: ${it.message}") }
    }

    private companion object {
        const val TAG = "SoulSyncEq"
    }
}
