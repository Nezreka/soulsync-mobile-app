package net.ssync.player.eq

import kotlinx.serialization.Serializable
import net.ssync.player.fx.Effects
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt

/** a curve of somebody's own, from a headphone's file or made by hand. the server keeps the list per profile */
@Serializable
data class EqCurve(val id: String, val name: String, val preampDb: Double = 0.0, val filters: List<EqBand> = emptyList()) {
    fun clean() = copy(
        name = name.trim().replace(Regex("\\s+"), " ").take(MOST_NAME).ifEmpty { "My curve" },
        preampDb = rounded(preampDb.coerceIn(EqMath.PREAMP_MIN, EqMath.PREAMP_MAX), 2),
        filters = filters.take(EqBand.MOST).map(EqBand::clean),
    )

    companion object {
        const val MOST_NAME = 80

        fun newId(): String = "a" + java.util.UUID.randomUUID().toString().replace("-", "").take(18)
    }
}

/** the equalizer's ten sliders and the presets for them: the web players have the same ten */
object EqSliders {
    val HZ = doubleArrayOf(32.0, 64.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16_000.0)
    val LABELS = listOf("32", "64", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
    const val MOST_DB = 12f
    val FLAT: List<Float> = List(10) { 0f }

    class Preset(val key: String, val label: String, val gains: List<Float>)

    /** the first twelve were five gains at these centres: they sound as they did */
    private val FIVE = doubleArrayOf(60.0, 230.0, 910.0, 3600.0, 14_000.0)

    private fun five(key: String, label: String, vararg gains: Float) = Preset(key, label, fromFive(gains.toList()))
    private fun ten(key: String, label: String, vararg gains: Float) = Preset(key, label, gains.toList())

    val PRESETS: List<Preset> = listOf(
        Preset("flat", "Flat", FLAT),
        five("bass", "Bass boost", 6f, 4f, 0f, 0f, 0f),
        five("treble", "Treble boost", 0f, 0f, 0f, 3f, 6f),
        five("loudness", "Loudness", 5f, 2f, -1f, 2f, 4f),
        five("vocal", "Vocal", -2f, -1f, 3f, 3f, 0f),
        ten("warm", "Warm", 2.5f, 2f, 1.5f, 1f, 0.5f, 0f, -1f, -1.5f, -2f, -2f),
        five("rock", "Rock", 4f, 2f, -1f, 2f, 4f),
        five("electronic", "Electronic", 5f, 3f, 0f, 2f, 4f),
        ten("dance", "Dance", 5f, 4f, 3f, 1f, 0f, -1f, 1f, 2f, 3f, 4f),
        five("hiphop", "Hip-hop", 5f, 3f, 0f, 1f, 2f),
        ten("jazz", "Jazz", 3f, 2f, 1f, 0f, 0f, 0f, 1f, 2f, 3f, 2f),
        five("acoustic", "Acoustic", 3f, 1f, 1f, 2f, 2f),
        five("classical", "Classical", 3f, 2f, -1f, 2f, 3f),
        ten("podcast", "Podcast", -3f, -2f, -1f, 0f, 2f, 3f, 3f, 2f, 0f, -2f),
        five("small", "Small speakers", -3f, 0f, 2f, 3f, 1f),
        five("night", "Late night", -3f, -1f, 2f, 1f, -2f),
    )

    fun preset(key: String?): Preset? = PRESETS.firstOrNull { it.key == key }

    /** a curve of five gains at the ten sliders, read off on a log scale */
    fun fromFive(five: List<Float>): List<Float> = HZ.map { hz ->
        val next = FIVE.indexOfFirst { it >= hz }
        val db = when {
            next < 0 -> five.last()
            next == 0 -> five.first()
            else -> {
                val t = ln(hz / FIVE[next - 1]) / ln(FIVE[next] / FIVE[next - 1])
                (five[next - 1] + (five[next] - five[next - 1]) * t).toFloat()
            }
        }
        half(db)
    }

    /** a slider goes in halves */
    fun half(db: Float): Float = ((db.coerceIn(-MOST_DB, MOST_DB) * 2).roundToInt() / 2f).let { if (it == 0f) 0f else it }

    /** the ten as bands: the ones at the ends reach on to where nobody hears */
    fun bands(gains: List<Float>): List<EqBand> = HZ.mapIndexed { i, hz ->
        val kind = when (i) {
            0 -> EqKind.LOW_SHELF
            HZ.lastIndex -> EqKind.HIGH_SHELF
            else -> EqKind.PEAK
        }
        EqBand(kind = kind, freq = hz, gain = gains.getOrElse(i) { 0f }.toDouble(), q = if (kind == EqKind.PEAK) 1.4 else EqBand.SHELF_Q)
    }
}

/** what the equalizer is set to */
@Serializable
data class EqSetting(
    val on: Boolean = false,
    /** a preset's key, or [CUSTOM] for [gains]. what's on while there's no [curve] */
    val preset: String = "flat",
    val gains: List<Float> = EqSliders.FLAT,
    /** a curve instead of the sliders: its own copy, so it plays with no server in reach */
    val curve: EqCurve? = null,
    /** turned down by as much as the bands turn up, so nothing clips */
    val guard: Boolean = true,
    /** the dials beside it. they work with the bands off too */
    val effects: Effects = Effects.NONE,
) {
    /** the ten gains the sliders show */
    fun sliders(): List<Float> = if (preset == CUSTOM) gains else (EqSliders.preset(preset) ?: EqSliders.PRESETS.first()).gains

    fun bands(): List<EqBand> = curve?.filters ?: EqSliders.bands(sliders())

    fun preampDb(): Double {
        val own = curve?.preampDb ?: 0.0
        return if (guard) min(own, -EqMath.peakDb(bands())) else own
    }

    /** what's to be heard, null for the song as it is */
    fun sound(): EqSound? {
        if (!on) return null
        val bands = bands().filter { it.on && (abs(it.gain) >= 0.05 || !it.kind.hasGain) }
        val preamp = preampDb()
        return if (bands.isEmpty() && abs(preamp) < 0.05) null else EqSound(preamp, bands)
    }

    fun name(): String = curve?.name ?: EqSliders.preset(preset)?.label ?: "Custom"

    companion object {
        const val CUSTOM = "custom"

        /** from the five bands it had until 1.0.25 */
        fun fromOld(on: Boolean, preset: String?, custom: String?): EqSetting {
            val five = custom?.split(",")?.mapNotNull { it.trim().toFloatOrNull() }?.takeIf { it.size == 5 }
            return EqSetting(
                on = on,
                preset = if (preset == CUSTOM) CUSTOM else EqSliders.preset(preset)?.key ?: "flat",
                gains = five?.let(EqSliders::fromFive) ?: EqSliders.FLAT,
            )
        }
    }
}
