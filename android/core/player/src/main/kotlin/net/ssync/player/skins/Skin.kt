package net.ssync.player.skins

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * how Now Playing looks: a small file of names and colours, nothing that runs.
 * the phone, the tv and the web player read the same one. what a player
 * doesn't know (a newer stage, say) it says no to, it doesn't guess.
 */
@Serializable
data class Skin(
    val id: String,
    val name: String,
    val by: String = "SoulSync",
    /** the format's version, not the skin's */
    val v: Int = VERSION,
    /** what's in the middle: one of [STAGES] */
    val stage: String = "cover",
    val back: SkinBack = SkinBack(),
    /** text and buttons */
    val ink: String = "#FFFFFF",
    /** the played part, and whatever is switched on */
    val accent: String = "\$main+0.25",
    /** the seek bar: one of [SEEKS] */
    val seek: String = "wave",
    /** one of [FONTS], for the title */
    val font: String = "sans",
    /** the cover's corners, in dp */
    val corner: Int = 22,
    /** the stage's own colours, by part: "shell", "label", "plate" */
    val parts: Map<String, String> = emptyMap(),
) {
    /** what's wrong with it, in words for whoever made it. null: nothing */
    fun problem(): String? {
        if (v > VERSION) return "It was made for a newer SoulSync."
        if (!ID.matches(id)) return "The id may only have small letters, numbers and dashes, 40 at most."
        if (name.isBlank() || name.length > 40) return "The name has to be 1 to 40 letters long."
        if (by.length > 40) return "\"by\" can be 40 letters at most."
        if (stage !in STAGES) return "There's no stage called \"$stage\"."
        if (seek !in SEEKS) return "There's no seek bar called \"$seek\"."
        if (font !in FONTS) return "There's no font called \"$font\"."
        if (corner !in 0..200) return "Corners go from 0 to 200."
        if (back.kind !in BACKS) return "There's no background called \"${back.kind}\"."
        if (back.colors.isEmpty() || back.colors.size > 4) return "A background has 1 to 4 colours."
        if (back.dim !in 0f..1f) return "\"dim\" goes from 0 to 1."
        if (parts.size > 24) return "That's too many parts, 24 at most."
        val wrong = (listOf(ink, accent) + back.colors + parts.values).firstOrNull { !SkinColor.ok(it) }
        return wrong?.let { "\"${it.take(24)}\" isn't a colour." }
    }

    companion object {
        const val VERSION = 1
        const val MOST_LETTERS = 20_000
        val ID = Regex("^[a-z0-9][a-z0-9-]{0,39}$")
        val STAGES = listOf("cover", "poster", "polaroid", "vinyl", "cassette", "reel", "disc", "meters", "tuner", "orbit", "type", "globe", "desktop", "pocket", "rack")

        /** these are the whole player, buttons and all, not only what's in the middle */
        val WHOLE = setOf("desktop", "pocket", "rack")
        val SEEKS = listOf("wave", "line", "dots", "ticks")
        val FONTS = listOf("sans", "condensed", "serif", "mono", "hand", "script")
        val BACKS = listOf("blur", "cover", "flat", "fade", "glow")

        private val json = Json { ignoreUnknownKeys = true }

        /** a skin somebody made. [Result.failure] carries the words to show */
        fun read(text: String): Result<Skin> {
            if (text.length > MOST_LETTERS) return Result.failure(IllegalArgumentException("That file is too big for a skin."))
            val skin = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
                ?: return Result.failure(IllegalArgumentException("That isn't a skin file."))
            return skin.problem()?.let { Result.failure(IllegalArgumentException(it)) } ?: Result.success(skin)
        }

        fun write(skin: Skin): String = Json { prettyPrint = true; encodeDefaults = true }.encodeToString(serializer(), skin)
    }
}

@Serializable
data class SkinBack(
    /** blur: the cover, out of focus. cover: the cover itself. flat, fade, glow: only [colors] */
    val kind: String = "blur",
    val colors: List<String> = listOf("#07080E"),
    /** how much of the first colour lies over a cover, 0 to 1 */
    val dim: Float = 0.62f,
    /** film grain */
    val grain: Boolean = false,
)
