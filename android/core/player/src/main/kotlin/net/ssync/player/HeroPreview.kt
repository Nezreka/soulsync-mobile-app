package net.ssync.player

/**
 * the tv home's hero preview (Dec 16): once focus rests on a movie, show or
 * episode for a moment, a muted clip plays in the hero's art. which clip is
 * the server's call (GET /api/player/preview/<kind>/<id>, SoulSync
 * core/player/hero_preview.py), so the tv app and the roku show the same:
 *
 * - part way in: the 30 s before the resume point; Play carries on from
 *   the moment on screen
 * - a show on an unstarted episode: the end of the one before, "Previously";
 *   Play starts the next episode from the top
 * - otherwise its trailer; Play starts from the start
 * - no trailer: the art stays
 * - a downloaded youtube video (/api/player/preview/youtube/<video id>): part
 *   way in, the 30 s before the resume point like a film; otherwise its own
 *   first 30 s ("start"), Play from the top. one that isn't downloaded: the art
 *
 * a clip plays as the file is. the one exception (Boulder, Dec 16): a card
 * in home's Continue Watching row whose file the tv can't play as it is (a
 * 4K AV1 youtube download on the Shield) gets just its clip converted, at
 * 720p H.264, from the clip's start to its end (the converter's ?preview=1,
 * ?t=, ?end=). every other row keeps the art.
 *
 * this file is the app's half, pure so the jvm tests reach it: the plan's
 * shape, when a preview may start, what it plays, and where Play starts.
 */
data class HeroClip(val itemType: String, val itemId: String, val startMs: Long, val endMs: Long)

data class HeroTrailer(val key: String, val url: String, val streamUrl: String? = null)

data class HeroPlay(val itemType: String, val itemId: String, val startMs: Long)

data class HeroPreviewPlan(
    val mode: String,
    val label: String? = null,
    val clip: HeroClip? = null,
    val trailer: HeroTrailer? = null,
    val play: HeroPlay? = null,
)

/**
 * what the preview player loads: an address and the window of it to show.
 * [converted]: the server's converter, asked from [startMs] to [endMs]: the
 * stream itself starts at the clip (its 0 is [startMs]) and ends with it
 */
data class HeroSource(
    val url: String,
    val startMs: Long,
    val endMs: Long?,
    val isTrailer: Boolean,
    val converted: Boolean = false,
)

object HeroPreviewRules {
    const val MODE_RESUME = "resume"
    const val MODE_PREVIOUSLY = "previously"
    const val MODE_TRAILER = "trailer"
    const val MODE_START = "start"
    const val MODE_NONE = "none"

    /** the modes that play a clip of a file (checked with playable first: direct play only) */
    fun isClip(mode: String?): Boolean = mode == MODE_RESUME || mode == MODE_PREVIOUSLY || mode == MODE_START

    /** the quality a converted clip asks for (Continue Watching only) */
    const val CONVERT_QUALITY = "720p"

    /** the home row whose clips may be converted */
    const val CONVERT_ROW = "continue"

    /**
     * may this card's clip be converted when its file doesn't play as it is:
     * only a clip, and only from home's Continue Watching row
     */
    fun mayConvert(plan: HeroPreviewPlan?, rowId: String?): Boolean =
        plan != null && isClip(plan.mode) && rowId == CONVERT_ROW

    /** how long focus rests on a card before its clip starts */
    const val REST_MS = 1_500L

    /** the fade back to the art */
    const val FADE_OUT_MS = 320L

    // the setting (Player settings > Home previews)
    const val SETTING_OFF = "off"
    const val SETTING_UNMETERED = "unmetered"
    const val SETTING_ALWAYS = "always"
    val SETTINGS = listOf(SETTING_OFF, SETTING_UNMETERED, SETTING_ALWAYS)

    fun cleanSetting(raw: String?): String = raw?.takeIf { it in SETTINGS } ?: SETTING_UNMETERED

    /** off never; wi-fi only (the default) not on a metered network; always always */
    fun mayStart(setting: String, metered: Boolean): Boolean = when (cleanSetting(setting)) {
        SETTING_OFF -> false
        SETTING_UNMETERED -> !metered
        else -> true
    }

    /** the movie, show, episode or youtube video a home card previews, or null (music, live, home videos) */
    fun target(detailKind: String?, detailId: Int?, episodeId: Int? = null, youtubeId: String? = null): Pair<String, String>? {
        if (episodeId != null) return "episode" to episodeId.toString()
        if (!youtubeId.isNullOrBlank()) return "youtube" to youtubeId
        val kind = detailKind ?: return null
        val id = detailId ?: return null
        return if (kind == "movie" || kind == "show") kind to id.toString() else null
    }

    /**
     * what the preview plays. a clip of the library plays as the file is
     * ([clipDirect] = the playable answer converts nothing; [clipUrl] is that
     * direct address). one that would convert keeps the art, unless the card
     * is in Continue Watching ([rowId], see [mayConvert]) and [convertUrl] is
     * playable's converter address asked at [CONVERT_QUALITY]: then just the
     * clip is converted ([convertedUrl]). null: the art stays
     */
    fun source(
        plan: HeroPreviewPlan?,
        base: String,
        clipUrl: String?,
        clipDirect: Boolean,
        rowId: String? = null,
        convertUrl: String? = null,
        screenId: String? = null,
    ): HeroSource? {
        plan ?: return null
        return when (plan.mode) {
            MODE_RESUME, MODE_PREVIOUSLY, MODE_START -> {
                val clip = plan.clip ?: return null
                if (clip.endMs <= clip.startMs) return null
                if (clipDirect && !clipUrl.isNullOrBlank()) {
                    return HeroSource(previewUrl(clipUrl), clip.startMs, clip.endMs, isTrailer = false)
                }
                if (!mayConvert(plan, rowId) || convertUrl.isNullOrBlank()) return null
                HeroSource(convertedUrl(convertUrl, clip, screenId), clip.startMs, clip.endMs,
                    isTrailer = false, converted = true)
            }
            MODE_TRAILER -> {
                val t = plan.trailer ?: return null
                val url = if (t.url.startsWith("/")) base.trimEnd('/') + t.url else t.url
                if (url.isBlank()) null else HeroSource(url, 0L, null, isTrailer = true)
            }
            else -> null
        }
    }

    /**
     * the converter's address for just the clip: from its start (t=) to its
     * end (end=), at [CONVERT_QUALITY], as a preview (out of Server Activity,
     * refused while a game streams or the converter is full), on this tv's
     * own preview screen (ps=: the next card's preview stops this one). the
     * server keeps a preview at 720p H.264 whatever the address says
     */
    fun convertedUrl(url: String, clip: HeroClip, screenId: String?): String {
        fun secs(ms: Long) = String.format(java.util.Locale.US, "%.3f", ms / 1000.0)
        val hash = url.indexOf('#')
        var head = if (hash >= 0) url.substring(0, hash) else url
        // what the address already says about these is the clip's to say
        val q = head.indexOf('?')
        if (q >= 0) {
            val kept = head.substring(q + 1).split('&').filter { p ->
                val k = p.substringBefore('=')
                p.isNotEmpty() && k !in setOf("t", "end", "q", "ps", "preview")
            }
            head = head.substring(0, q) + (if (kept.isEmpty()) "" else "?" + kept.joinToString("&"))
        }
        val args = buildList {
            add("q=$CONVERT_QUALITY")
            if (clip.startMs > 0L) add("t=" + secs(clip.startMs))
            add("end=" + secs(clip.endMs))
            if (!screenId.isNullOrBlank()) add("ps=$screenId")
            add("preview=1")
        }
        return head + (if (head.contains('?')) "&" else "?") + args.joinToString("&")
    }

    /** a library stream asked as a preview (?preview=1): Server Activity leaves it out */
    fun previewUrl(url: String): String {
        if (url.contains("preview=1")) return url
        val hash = url.indexOf('#')
        val head = if (hash >= 0) url.substring(0, hash) else url
        val tail = if (hash >= 0) url.substring(hash) else ""
        return head + (if (head.contains('?')) "&" else "?") + "preview=1" + tail
    }

    /** does the clip show part of what Play plays (so Play carries on from it) */
    fun clipIsPlayTarget(plan: HeroPreviewPlan): Boolean {
        val clip = plan.clip ?: return false
        val play = plan.play ?: return false
        return plan.mode == MODE_RESUME && clip.itemType == play.itemType && clip.itemId == play.itemId
    }

    /**
     * where Play starts. [shownMs]: the moment on screen, on the item's own
     * clock (null when no clip is showing). resume: carry on from that
     * moment (kept inside the clip, so Play never jumps past the resume
     * point into what wasn't watched); otherwise the plan's start
     */
    fun playStartMs(plan: HeroPreviewPlan, shownMs: Long?): Long {
        val play = plan.play ?: return 0L
        val clip = plan.clip
        if (shownMs != null && clip != null && clipIsPlayTarget(plan)) {
            return shownMs.coerceIn(clip.startMs, clip.endMs)
        }
        return play.startMs.coerceAtLeast(0L)
    }
}

/**
 * when the preview runs. every focus move stops what's playing and starts
 * the rest over; leaving the hero (the sidebar, another page, a video, the
 * app in the background, a row scrolling) stops it. a clip that played out
 * isn't played again until focus moves. [now] is any monotonic clock.
 */
class HeroPreviewGate(private val restMs: Long = HeroPreviewRules.REST_MS) {
    var key: String? = null
        private set
    private var since: Long = 0L
    private var away = false
    private var done = false

    /** the clip is up (loading or playing) */
    var running: Boolean = false
        private set

    /** focus landed on a card (null: on something with no preview) */
    fun focus(cardKey: String?, now: Long) {
        if (cardKey != key) done = false
        key = cardKey
        since = now
        away = false
        running = false
    }

    /** focus left the hero, the app went to the background, a video opened */
    fun leave() {
        away = true
        running = false
    }

    /** a row moved under the card: stop, and rest again from here */
    fun moved(now: Long) {
        since = now
        running = false
    }

    /** back on the same card (the app came back, the sidebar closed) */
    fun back(now: Long) {
        if (!away) return
        away = false
        since = now
        running = false
    }

    /** how long until the rest is over (0: now), null when nothing may start */
    fun waitMs(now: Long): Long? {
        if (key == null || away || done || running) return null
        return (since + restMs - now).coerceAtLeast(0L)
    }

    fun due(now: Long): Boolean = waitMs(now) == 0L

    fun started() {
        running = true
    }

    /** played to its end, or failed: the art, until focus moves */
    fun ended() {
        running = false
        done = true
    }
}

/** the route's {mode, label, clip, trailer, play}, seconds turned to ms. a junk answer is no preview */
fun parseHeroPreview(o: kotlinx.serialization.json.JsonObject?): HeroPreviewPlan {
    o ?: return HeroPreviewPlan(HeroPreviewRules.MODE_NONE)
    fun str(x: kotlinx.serialization.json.JsonObject?, k: String): String? =
        (x?.get(k) as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString || it.content != "null" }
            ?.content?.takeIf { it.isNotBlank() && it != "null" }
    fun ms(x: kotlinx.serialization.json.JsonObject?, k: String): Long? =
        str(x, k)?.toDoubleOrNull()?.takeIf { it >= 0.0 }?.let { (it * 1000.0).toLong() }
    fun obj(k: String) = o[k] as? kotlinx.serialization.json.JsonObject
    val c = obj("clip")
    val clip = if (c != null) {
        val type = str(c, "item_type")
        val id = str(c, "item_id")
        val start = ms(c, "start")
        val end = ms(c, "end")
        if (type != null && id != null && start != null && end != null) HeroClip(type, id, start, end) else null
    } else null
    val t = obj("trailer")
    val trailer = str(t, "key")?.let { key -> str(t, "url")?.let { HeroTrailer(key, it, str(t, "stream_url")) } }
    val p = obj("play")
    val play = if (p != null) {
        val type = str(p, "item_type")
        val id = str(p, "item_id")
        if (type != null && id != null) HeroPlay(type, id, ms(p, "start") ?: 0L) else null
    } else null
    val mode = str(o, "mode")?.takeIf { HeroPreviewRules.isClip(it) || it == HeroPreviewRules.MODE_TRAILER }
        ?: HeroPreviewRules.MODE_NONE
    // a mode without what it plays is no preview
    val usable = when (mode) {
        HeroPreviewRules.MODE_RESUME, HeroPreviewRules.MODE_PREVIOUSLY, HeroPreviewRules.MODE_START -> clip != null
        HeroPreviewRules.MODE_TRAILER -> trailer != null
        else -> false
    }
    return HeroPreviewPlan(
        mode = if (usable) mode else HeroPreviewRules.MODE_NONE,
        label = str(o, "label"),
        clip = clip,
        trailer = trailer,
        play = play,
    )
}
