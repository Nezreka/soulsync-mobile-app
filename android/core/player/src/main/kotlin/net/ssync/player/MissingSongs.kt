package net.ssync.player

import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * a song of a playlist or a mix that isn't in the library. it sits in the queue
 * under an address of its own ([uri]) and is looked for when its turn comes:
 * the server finds it, or a 30 second clip of it, and streams it
 * (api/player_missing.py)
 */
data class MissingSong(
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long = 0L,
) {
    val id: String get() = "$ID${artist.lowercase()}|${title.lowercase()}".take(180)

    /** the address it has in the queue; [base] is the server that will look for it */
    fun uri(base: String): String = "http://song/".toHttpUrl().newBuilder()
        .addQueryParameter("base", base.trimEnd('/'))
        .addQueryParameter("title", title)
        .addQueryParameter("artist", artist)
        .apply { if (!album.isNullOrBlank()) addQueryParameter("album", album) }
        .addQueryParameter("ms", "$durationMs")
        .build().toString().replaceFirst("http:", "$SCHEME:")

    companion object {
        const val SCHEME = "soulsync-missing"
        private const val ID = "missing:"

        fun isId(itemId: String): Boolean = itemId.startsWith(ID)

        /** the song behind an address and the server to ask; null: an address like any other */
        fun read(uri: String?): Pair<String, MissingSong>? {
            if (uri == null || !uri.startsWith("$SCHEME:")) return null
            val url = runCatching { uri.replaceFirst("$SCHEME:", "http:").toHttpUrl() }.getOrNull() ?: return null
            val song = MissingSong(
                title = url.queryParameter("title") ?: return null,
                artist = url.queryParameter("artist") ?: return null,
                album = url.queryParameter("album"),
                durationMs = url.queryParameter("ms")?.toLongOrNull() ?: 0L,
            )
            return (url.queryParameter("base") ?: return null) to song
        }
    }
}

/** nobody has it, or this profile may not have it. a server in trouble says neither */
internal val Reply<*>.isNo: Boolean get() = this is Reply.Refused && code < 500

/** how a missing song can be heard. [clip]: only 30 seconds of it */
data class FoundSong(val key: String, val url: String, val clip: Boolean)

/**
 * looks missing songs up, one request a song however many ask: the player as it
 * loads the next one, and the service so it's ready by then. blocking, and
 * never for longer than [WAIT_MS]
 */
class MissingSongFinder(private val http: Call.Factory, private val now: () -> Long = System::currentTimeMillis) {
    private class Answer(val at: Long, val reply: Reply<FoundSong>)

    private val answers = object : LinkedHashMap<String, Answer>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Answer>) = size > MOST_KEPT
    }
    private val asking = HashMap<String, FutureTask<Reply<FoundSong>>>()

    /** [again]: it's already playing (a seek), so the address it plays from does, while it lasts:
     *  one paused overnight is looked up once more and goes on where it was */
    fun find(base: String, song: MissingSong, again: Boolean = false): Reply<FoundSong> {
        if (MissingSongs.closed) return Reply.Refused(403)
        val key = "$base ${song.id}"
        val task = synchronized(this) {
            answers[key]?.takeIf { now() - it.at < if (again) SIGNED_MS else KEPT_MS }?.let { return it.reply }
            asking.getOrPut(key) { FutureTask { ask(base, song) } }
        }
        // runs it here, or does nothing when another thread already is: then this one waits
        task.run()
        val reply = runCatching { task.get(WAIT_MS, TimeUnit.MILLISECONDS) }.getOrDefault(Reply.Unreachable)
        synchronized(this) {
            asking.remove(key, task)
            // "nobody has it" is worth remembering, a server that didn't answer isn't
            if (reply is Reply.Ok || (reply is Reply.Refused && reply.code == 404)) answers[key] = Answer(now(), reply)
        }
        if (reply is Reply.Ok) MissingSongs.learn(song.id, reply.data.clip)
        // 403: a profile that may not search music, 409: switched off from another screen
        if (reply is Reply.Refused && (reply.code == 403 || reply.code == 409)) MissingSongs.closed = true
        return reply
    }

    private fun ask(base: String, song: MissingSong): Reply<FoundSong> {
        val body = buildJsonObject {
            put("title", JsonPrimitive(song.title))
            put("artist", JsonPrimitive(song.artist))
            song.album?.let { put("album", JsonPrimitive(it)) }
            if (song.durationMs > 0) put("duration_ms", JsonPrimitive(song.durationMs))
        }
        val request = Request.Builder().url("$base/api/player/music/missing")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return try {
            http.newCall(request).apply { timeout().timeout(WAIT_MS, TimeUnit.MILLISECONDS) }.answer { parse(base, it) }
        } catch (_: Exception) {
            Reply.Unreachable
        }
    }

    companion object {
        /** the server looks for up to 18 seconds before the clip stands in */
        const val WAIT_MS = 25_000L
        const val KEPT_MS = 10 * 60_000L
        /** a signed address lasts six hours (api/player_stream.py); less, so a song can still end on it */
        const val SIGNED_MS = 5 * 3_600_000L
        private const val MOST_KEPT = 100

        internal fun parse(base: String, body: String): FoundSong {
            val o = lenient.parseToJsonElement(body).jsonObject
            // the signed one, which plays by what's in it (the client leaves its token off those).
            // the plain one wants the token, and is all there is when the server signs none
            val url = requireNotNull(o["stream_url"]?.jsonPrimitive?.contentOrNull ?: o["url"]?.jsonPrimitive?.contentOrNull)
            return FoundSong(
                key = o["key"]?.jsonPrimitive?.contentOrNull ?: url,
                url = if (url.startsWith("/")) base + url else url,
                clip = o["clip"]?.jsonPrimitive?.booleanOrNull == true,
            )
        }

        /**
         * may this device play missing songs at all? the server says 404 for a
         * song it never found when it may, and 403 when it may not
         */
        fun allowed(base: String, http: Call.Factory): Boolean {
            val r = http.reply(Request.Builder().url("${base.trimEnd('/')}/api/player/music/missing/none").get().build()) { }
            return r is Reply.Refused && r.code == 404
        }
    }
}

/** what the playback service learned about missing songs, for the pages that list them (same process) */
object MissingSongs {
    private val known = MutableStateFlow<Map<String, Boolean>>(emptyMap())

    /** songs looked up so far, by id; true: only a clip of it was found */
    val clips: StateFlow<Map<String, Boolean>> = known.asStateFlow()

    /** the server said this profile gets none: one song is asked for, not a whole playlist of them.
     *  open again with the next settings */
    @Volatile var closed = false

    internal fun learn(id: String, clip: Boolean) = known.update { if (it[id] == clip) it else it + (id to clip) }
}
