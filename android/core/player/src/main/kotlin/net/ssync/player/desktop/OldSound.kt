package net.ssync.player.desktop

import kotlin.math.sqrt

/** the sound of this moment, the way the old screens want it */
class OldSound(bands: Int, wave: Int) {
    val bands = FloatArray(bands)
    val wave = FloatArray(wave)
    var bass = 0f; private set
    var loud = 0f; private set

    /** true for the one frame a beat lands in */
    var beat = false; private set
    private var usual = 0f
    private var since = 1f

    /** after [bands] and [wave] were filled. not [live]: silence, and the screens come to rest */
    fun step(live: Boolean, dt: Float) {
        if (!live) {
            bands.fill(0f)
            wave.fill(0f)
        }
        val low = (bands.size / 8).coerceAtLeast(1)
        var b = 0f
        for (i in 0 until low) b += bands[i]
        bass = b / low
        var all = 0f
        for (v in wave) all += v * v
        loud = if (wave.isEmpty()) 0f else sqrt(all / wave.size).coerceIn(0f, 1f)
        since += dt
        // well over what the bass has been lately, and not twice for one drum
        beat = live && bass > 0.18f && bass > usual * 1.28f && since > 0.22f
        if (beat) since = 0f
        usual += (bass - usual) * (dt * 2.4f).coerceIn(0f, 1f)
    }
}
