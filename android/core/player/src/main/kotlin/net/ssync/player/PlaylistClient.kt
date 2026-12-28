package net.ssync.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** the order a playlist's songs follow each other best in, by sound, key and tempo */
@Serializable
data class SoundOrder(
    /** the playlist's places, from 1, in their new order */
    val order: List<Int> = emptyList(),
    /** how many of its songs the server has listened to */
    val analysed: Int = 0,
    val total: Int = 0,
    @SerialName("too_long")
    val tooLong: Boolean = false,
)

/** a song that would fit in a playlist, and why */
@Serializable
data class SongThatFits(
    @SerialName("track_name")
    val title: String = "",
    @SerialName("artist_name")
    val artist: String = "",
    @SerialName("album_name")
    val album: String? = null,
    @SerialName("image_url")
    val imageUrl: String? = null,
    @SerialName("duration_ms")
    val durationMs: Long? = null,
    /** its number in this library, null when it isn't in it */
    @SerialName("lib2_track_id")
    val trackId: Int? = null,
    /** "Sounds like Kyoto", "Similar to Mitski" */
    val reason: String? = null,
) {
    val key: String get() = "${trackId ?: ""}|$title|$artist".lowercase()
}

@Serializable
data class SongsThatFit(val tracks: List<SongThatFits> = emptyList(), val more: Boolean = false)

/** a song picked out of a playlist: where it was, and which it was */
@Serializable
data class PlaylistPick(val position: Int, val key: String)

/** making a playlist, changing one, and what the server has to say about one (api/user_playlists.py) */
class PlaylistClient(baseUrl: String, private val http: Call.Factory) {
    private val base = baseUrl.trimEnd('/')

    /** this server lets an app make one. known once the playlists were read */
    val mayCreate = MutableStateFlow(false)

    /** nothing is saved by asking */
    suspend fun soundOrder(id: Int): Reply<SoundOrder> =
        ask(Request.Builder().url("$base/api/mirrored-playlists/$id/flow-order")) { lenient.decodeFromString(it) }

    suspend fun fits(id: Int, page: Int = 0): Reply<SongsThatFit> =
        ask(Request.Builder().url("$base/api/user-playlists/$id/suggestions?page=$page")) { lenient.decodeFromString(it) }

    /** how many went in: 0, they're in it already */
    suspend fun add(id: Int, songs: List<SongRefPayload>): Reply<Int> =
        send("POST", "/$id/tracks", "tracks" to lenient.encodeToJsonElement(songs)) { number(it, "added") }

    /** its number */
    suspend fun create(name: String, songs: List<SongRefPayload> = emptyList()): Reply<Int> =
        send(
            "POST", "",
            "name" to JsonPrimitive(name),
            "tracks" to lenient.encodeToJsonElement(songs).takeIf { songs.isNotEmpty() },
        ) { number(it, "id") }

    suspend fun rename(id: Int, name: String, about: String?): Reply<Unit> =
        send("PATCH", "/$id", "name" to JsonPrimitive(name), "description" to about?.let(::JsonPrimitive)) { }

    /** the playlist only, no song's file goes */
    suspend fun delete(id: Int): Reply<Unit> = ask(Request.Builder().url("$base/api/user-playlists/$id").delete()) { }

    /** the songs' places from 1, each once, in their new order */
    suspend fun order(id: Int, places: List<Int>): Reply<Unit> =
        send("PUT", "/$id/order", "order" to JsonArray(places.map(::JsonPrimitive))) { }

    /** what [undo] takes to put them back, null when none of them was there any more */
    suspend fun takeOut(id: Int, picks: List<PlaylistPick>): Reply<String?> =
        send("POST", "/$id/tracks/batch", "action" to JsonPrimitive("remove"), "songs" to lenient.encodeToJsonElement(picks)) {
            (lenient.parseToJsonElement(it).jsonObject["undo"] as? JsonPrimitive)?.contentOrNull
        }

    /** [Reply.Refused] 409: somebody changed it since */
    suspend fun undo(token: String): Reply<Unit> = send("POST", "/undo", "undo" to JsonPrimitive(token)) { }

    private fun number(body: String, key: String): Int =
        (lenient.parseToJsonElement(body).jsonObject[key] as? JsonPrimitive)?.intOrNull ?: 0

    private suspend fun <T> send(how: String, path: String, vararg what: Pair<String, JsonElement?>, parse: (String) -> T): Reply<T> {
        val body = buildJsonObject { what.forEach { (k, v) -> if (v != null) put(k, v) } }
        return ask(Request.Builder().url("$base/api/user-playlists$path").method(how, body.toString().toRequestBody(JSON)), parse)
    }

    private suspend fun <T> ask(request: Request.Builder, parse: (String) -> T): Reply<T> =
        withContext(Dispatchers.IO) { http.reply(request.build(), parse) }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
