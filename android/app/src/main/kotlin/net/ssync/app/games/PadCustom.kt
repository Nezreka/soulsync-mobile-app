package net.ssync.app.games

import androidx.compose.ui.geometry.Offset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Your own touch pad: each control where you put it and as big as you made
 * it, the ones you hid gone, the console's extras you turned on there, and
 * turbo on the buttons you picked. One per console and per way up (a pad
 * laid out sideways doesn't fit upright), kept on this phone. A control you
 * never touched stays where the planner puts it for the window, so a fold
 * or a new phone still gets a pad that fits.
 */

/** one control's changes: where its centre is (a share of the safe area), its size, hidden, turbo */
data class ControlTweak(
    val fx: Float? = null,
    val fy: Float? = null,
    val scale: Float = 1f,
    val hidden: Boolean = false,
    val turbo: Boolean = false,
) {
    val moved: Boolean get() = fx != null && fy != null
    val isDefault: Boolean get() = !moved && scale == 1f && !hidden && !turbo
}

data class PadCustom(
    val tweaks: Map<String, ControlTweak> = emptyMap(),
    /** the console's optional controls turned on (a PS1 DualShock's sticks) */
    val shown: Set<String> = emptySet(),
) {
    fun tweak(id: String): ControlTweak = tweaks[id] ?: ControlTweak()

    fun with(id: String, change: (ControlTweak) -> ControlTweak): PadCustom {
        val next = change(tweak(id))
        return copy(tweaks = if (next.isDefault) tweaks - id else tweaks + (id to next))
    }

    val turbo: Set<String> get() = tweaks.filterValues { it.turbo }.keys
    val isDefault: Boolean get() = tweaks.isEmpty() && shown.isEmpty()

    fun toJson(): String = buildJsonObject {
        put("v", 1)
        putJsonArray("shown") { shown.sorted().forEach { add(JsonPrimitive(it)) } }
        putJsonObject("tweaks") {
            for ((id, t) in tweaks.toSortedMap()) putJsonObject(id) {
                t.fx?.let { put("fx", it) }
                t.fy?.let { put("fy", it) }
                if (t.scale != 1f) put("scale", t.scale)
                if (t.hidden) put("hidden", true)
                if (t.turbo) put("turbo", true)
            }
        }
    }.toString()

    companion object {
        const val MIN_SCALE = 0.6f
        const val MAX_SCALE = 1.8f

        /** a saved layout, or none for anything unreadable (an older or broken save never breaks the pad) */
        fun fromJson(raw: String?): PadCustom {
            if (raw.isNullOrBlank()) return PadCustom()
            return runCatching {
                val o = Json.parseToJsonElement(raw).jsonObject
                val shown = o["shown"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content.takeIf(String::isNotBlank) }?.toSet() ?: emptySet()
                val tweaks = (o["tweaks"] as? JsonObject)?.mapValues { (_, v) ->
                    val t = v.jsonObject
                    fun f(k: String) = t[k]?.jsonPrimitive?.floatOrNull
                    ControlTweak(
                        fx = f("fx")?.coerceIn(0f, 1f),
                        fy = f("fy")?.coerceIn(0f, 1f),
                        scale = (f("scale") ?: 1f).coerceIn(MIN_SCALE, MAX_SCALE),
                        hidden = t["hidden"]?.jsonPrimitive?.booleanOrNull == true,
                        turbo = t["turbo"]?.jsonPrimitive?.booleanOrNull == true,
                    )
                }?.filterValues { !it.isDefault } ?: emptyMap()
                PadCustom(tweaks, shown)
            }.getOrDefault(PadCustom())
        }

        /** where a console's layout for one way up is kept */
        internal fun key(system: String, mode: PadMode): String =
            "pad_custom_${system.lowercase()}_${if (mode == PadMode.Landscape) "land" else "up"}"
    }
}

/** how the pad feels, for every console: see-through, the haptic tick, the sticks, the dpad */
data class PadFeel(
    val opacity: Float = 0.55f,
    /** 0 off, 1 a light tick, 2 a firm one */
    val haptics: Int = 1,
    /** a stick centres where your thumb lands on it, not at its middle */
    val floatingSticks: Boolean = false,
    /** the dpad's diagonals: off is up, down, left and right only */
    val dpadDiagonals: Boolean = true,
)

/** a region at [k] times its size, about its centre */
internal fun Region.resized(k: Float): Region {
    if (k == 1f) return this
    val c = center
    return scaled(k).moved(c - c * k)
}

/** a region with its centre at [at] */
internal fun Region.centredAt(at: Offset): Region = moved(at - center)

/**
 * [plan] with [custom] laid over it: hidden controls gone, moved ones where
 * you put them (kept inside the safe area), resized ones resized. Nothing
 * here checks for overlaps: where you put a control is your call.
 */
internal fun PadPlan.customized(custom: PadCustom): PadPlan {
    if (custom.tweaks.isEmpty()) return this
    val out = regions.mapNotNull { r ->
        val t = custom.tweak(r.id)
        if (t.hidden) return@mapNotNull null
        var next = r.resized(t.scale)
        if (t.moved) next = next.centredAt(Offset(safe.left + t.fx!! * safe.width, safe.top + t.fy!! * safe.height))
        next.keptIn(this)
    }
    return copy(regions = out)
}

/** moved back inside the safe area if any of it is outside */
internal fun Region.keptIn(plan: PadPlan): Region {
    val b = bounds
    val s = plan.safe
    var dx = 0f
    var dy = 0f
    if (b.left < s.left) dx = s.left - b.left else if (b.right > s.right) dx = s.right - b.right
    if (b.top < s.top) dy = s.top - b.top else if (b.bottom > s.bottom) dy = s.bottom - b.bottom
    return if (dx == 0f && dy == 0f) this else moved(Offset(dx, dy))
}

/** where a region's centre is, as shares of the safe area: how a move is saved */
internal fun PadPlan.shareOf(p: Offset): Pair<Float, Float> =
    ((p.x - safe.left) / safe.width).coerceIn(0f, 1f) to ((p.y - safe.top) / safe.height).coerceIn(0f, 1f)

/** a person's name for a control, for the editor */
internal fun Region.title(): String = when (this) {
    is Region.Button -> when (label) {
        "△" -> "Triangle"
        "○" -> "Circle"
        "✕" -> "Cross"
        "□" -> "Square"
        else -> label
    }
    is Region.Dpad -> "D-pad"
    is Region.Stick -> when {
        yellow -> "C stick"
        right -> "Right stick"
        else -> "Left stick"
    }
    is Region.CButton -> when (label) {
        "C▲" -> "C up"
        "C▼" -> "C down"
        "C◀" -> "C left"
        "C▶" -> "C right"
        else -> label
    }
}
