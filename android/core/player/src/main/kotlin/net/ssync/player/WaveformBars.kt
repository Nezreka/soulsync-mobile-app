package net.ssync.player

/**
 * the now playing scrubber's bars from the song's measured loudness: the
 * server's music analysis keeps 200 rms levels per song (0..255,
 * lib2_music_analysis.waveform_json). the bars used to be sine waves seeded
 * from the track id, the same made-up shape whatever played.
 */
object WaveformBars {
    /** bar heights (0..1) shown before the song's levels are known: even and
     *  quiet, so nothing pretends to be the song */
    fun placeholder(count: Int): List<Float> = List(count) { 0.3f }

    /**
     * [levels] squeezed into [count] bars: each bar is the loudest level in
     * its stretch (a quiet bridge between two loud beats still shows the
     * beats), scaled to the song's own loudest, with a floor so a silent
     * stretch is still a visible bar. null when there's nothing to draw.
     */
    fun fromLevels(levels: List<Int>, count: Int): List<Float>? {
        if (count <= 0 || levels.isEmpty()) return null
        val top = levels.maxOrNull() ?: return null
        if (top <= 0) return null
        return List(count) { i ->
            val from = (i.toLong() * levels.size / count).toInt()
            val to = (((i + 1).toLong() * levels.size + count - 1) / count).toInt().coerceAtMost(levels.size)
            val peak = (from until maxOf(to, from + 1)).maxOf { levels[it.coerceAtMost(levels.size - 1)] }
            val v = peak.toFloat() / top
            // a gentle curve: rms bunches loud songs near the top
            (0.14f + 0.86f * v * v).coerceIn(0.14f, 1f)
        }
    }
}
