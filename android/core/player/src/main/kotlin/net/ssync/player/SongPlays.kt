package net.ssync.player

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * when a song counts, by the web player's two marks: it goes into the
 * listening history ten seconds in, and may be scrobbled at half its length
 * or four minutes. by time really listened to, so a skip ahead isn't a play.
 */
class SongListen {
    enum class Mark { NONE, LOGGED, COUNTED }

    private var key: String? = null
    private var heardMs = 0L
    private var logged = false
    private var counted = false

    /** [stepMs] more of [songKey] was heard. [playId]: the server's number for this play, once it said it */
    fun hear(songKey: String, stepMs: Long, durationMs: Long, playId: Long?): Mark {
        if (songKey != key) {
            key = songKey
            heardMs = 0L
            logged = false
            counted = false
        }
        heardMs += stepMs.coerceIn(0L, 5_000L)
        if (!logged && heardMs >= LOG_AFTER_MS) {
            logged = true
            return Mark.LOGGED
        }
        val at = if (durationMs > 0) minOf(durationMs / 2, COUNT_AFTER_MS) else COUNT_AFTER_MS
        if (logged && !counted && playId != null && heardMs >= at) {
            counted = true
            return Mark.COUNTED
        }
        return Mark.NONE
    }

    /** the same song from its start again (repeat one): another play */
    fun again() {
        key = null
    }

    companion object {
        const val LOG_AFTER_MS = 10_000L
        const val COUNT_AFTER_MS = 240_000L
    }
}

/** the two calls behind it. [base] is where the song streams from: a friend's song is logged through the visit */
class SongPlaysClient(private val http: Call.Factory) {
    /** the play's number, or null when it wasn't kept (a private session, the guest, no connection).
     *  [id] null: a song that isn't in the library, known by its name and [album] */
    fun log(
        base: String,
        id: String?,
        title: String,
        artist: String,
        durationMs: Long,
        playlistId: Int?,
        album: String? = null,
        mixKey: String? = null,
    ): Long? = runCatching {
        val track = JSONObject().put("id", id ?: JSONObject.NULL).put("title", title).put("artist", artist)
        id?.toLongOrNull()?.let { track.put("lib2_track_id", it) }
        album?.let { track.put("album", it) }
        val body = JSONObject().put("track", track).put("duration_ms", durationMs.coerceAtLeast(0L))
        contextOf(playlistId, mixKey)?.let { body.put("context", JSONObject(it.toString())) }
        post("$base/api/library/log-play", body)?.optLong("play_id", 0L)?.takeIf { it > 0L }
    }.getOrNull()

    fun counted(base: String, playId: Long) {
        runCatching { post("$base/api/library/log-play/eligible", JSONObject().put("play_id", playId)) }
    }

    companion object {
        /** the server (or the visit) a stream address belongs to; null for a file on the phone */
        fun baseOf(url: String): String? =
            if (url.startsWith("http")) url.substringBefore("/api/player/", "").takeIf { it.isNotBlank() } else null

        /** a song's line can carry more than who it's by: "Artist · Album", "Artist · CH 5 Rock" */
        fun artistOf(line: String?): String = line.orEmpty().substringBefore(" · ").trim()

        /** where a song was started from. a playlist set to "don't count plays" is the server's to
         *  honour, once it knows, and so is one, or a mix, that recommendations aren't learned from */
        fun contextOf(playlistId: Int?, mixKey: String?): JsonObject? {
            val (type, id) = when {
                playlistId != null -> "playlist" to JsonPrimitive(playlistId)
                mixKey != null -> "mix" to JsonPrimitive(mixKey)
                else -> return null
            }
            return buildJsonObject {
                put("type", JsonPrimitive(type))
                put("id", id)
            }
        }
    }

    private fun post(url: String, body: JSONObject): JSONObject? {
        val req = Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return http.newCall(req).execute().use { r -> if (r.isSuccessful) JSONObject(r.body?.string().orEmpty()) else null }
    }
}
