package net.ssync.player

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * the playable answer's quality block (core/player/quality_badges.py on the
 * server): what the file is and how it plays. every fact the server doesn't
 * know is left out, so each is null here and gets no badge
 */
data class PlayQuality(
    /** "4K", "1080p", "720p", "SD" */
    val resolution: String? = null,
    /** "Dolby Vision", "HDR10+", "HDR10", "HLG", "HDR" */
    val hdr: String? = null,
    /** "TrueHD", "DTS-HD MA", "EAC3", "AAC" */
    val audioCodec: String? = null,
    /** "7.1", "5.1", "Stereo" */
    val audioChannels: String? = null,
    val atmos: Boolean = false,
    /** "direct" or "converted" */
    val delivery: String = "direct",
    /** what the viewer gets of what changed: "1080p · SDR", "AAC stereo" */
    val convertedTo: String? = null,
)

enum class BadgeTone { PLAIN, HDR, ATMOS, DIRECT, CONVERTED }

data class QualityBadge(val text: String, val tone: BadgeTone)

private fun JsonObject?.text(key: String): String? =
    ((this?.get(key)) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

/** the block from the answer, or null when the server sent none (an older server, a song) */
fun parsePlayQuality(root: JsonObject?): PlayQuality? {
    val q = root?.get("quality") as? JsonObject ?: return null
    val audio = q["audio"] as? JsonObject
    return PlayQuality(
        resolution = q.text("resolution"),
        hdr = q.text("hdr"),
        audioCodec = audio.text("codec"),
        audioChannels = audio.text("channels"),
        atmos = (audio?.get("atmos") as? JsonPrimitive)?.booleanOrNull == true,
        delivery = if (q.text("delivery") == "converted") "converted" else "direct",
        convertedTo = q.text("converted_to"),
    )
}

private val RUNGS = setOf("2160p", "1080p", "720p", "480p")

/**
 * the badges in reading order: picture, hdr, atmos, sound, then how it
 * plays. [converting] is what the player is really doing (it may convert
 * after the answer said direct: a pick, a fallback, a delay); [rung] the
 * quality it converts at ("1080p"), anything else meaning the file's own size
 */
fun qualityBadges(q: PlayQuality?, converting: Boolean, rung: String?): List<QualityBadge> {
    val out = mutableListOf<QualityBadge>()
    q?.resolution?.let { out += QualityBadge(it, BadgeTone.PLAIN) }
    q?.hdr?.let { out += QualityBadge(it, BadgeTone.HDR) }
    if (q?.atmos == true) out += QualityBadge("Atmos", BadgeTone.ATMOS)
    val sound = listOfNotNull(q?.audioCodec, q?.audioChannels).joinToString(" ")
    if (sound.isNotEmpty()) out += QualityBadge(sound, BadgeTone.PLAIN)
    if (q == null && !converting) return out
    if (converting) {
        val to = when {
            rung in RUNGS -> rung
            q?.delivery == "converted" -> q.convertedTo
            else -> null
        }
        out += QualityBadge(if (to.isNullOrBlank()) "Converted" else "Converted · $to", BadgeTone.CONVERTED)
    } else {
        out += QualityBadge("Direct", BadgeTone.DIRECT)
    }
    return out
}
