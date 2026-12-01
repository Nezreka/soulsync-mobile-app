package net.ssync.player

/**
 * what a video offers to skip at a moment, from the server's markers (the
 * same rules as the web player's skippableAt): the span playing now (half a
 * second early counts), where skipping lands (the credits go to a scene after
 * them when there is one, else the end), nothing in a span's last two
 * seconds, no commercials.
 */
data class VideoSkip(
    val kind: String,
    val label: String,
    val toSeconds: Double,
    val fromSeconds: Double,
    val postCredits: Boolean = false,
)

object VideoSkips {
    private val LABELS = mapOf(
        "recap" to "Skip recap",
        "intro" to "Skip intro",
        "credits" to "Skip credits",
        "preview" to "Skip preview",
    )

    fun at(markers: List<VideoMarker>, atSeconds: Double, durationSeconds: Double): VideoSkip? {
        val m = markers.firstOrNull {
            it.kind != "commercial" && it.kind in LABELS && atSeconds >= it.start - 0.5 && atSeconds < it.end
        } ?: return null
        val post = if (m.kind == "credits") m.postCredits else null
        val to = post?.start ?: if (durationSeconds > 0) minOf(m.end, durationSeconds) else m.end
        if (to <= atSeconds + 2) return null
        return VideoSkip(m.kind, m.label?.takeIf { it.isNotBlank() } ?: LABELS.getValue(m.kind), to, m.start, post != null)
    }

    /** the profile's choice for a kind: ask, auto or never */
    fun mode(settings: PlayerSettings, kind: String): String = when (kind) {
        "intro" -> settings.skipIntro
        "credits" -> settings.skipCredits
        "recap" -> settings.skipRecap
        else -> "ask"
    }.takeIf { it in setOf("ask", "auto", "never") } ?: "ask"

    fun creditsStart(markers: List<VideoMarker>): Double? = markers.firstOrNull { it.kind == "credits" }?.start
}
