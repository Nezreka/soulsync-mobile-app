package net.ssync.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** a song, an artist, a playlist or a mix, as the server keeps it out of the recommendations */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class TasteThing(
    /** "track", "artist", "playlist" or "mix" */
    val kind: String,
    val name: String,
    /** a song's artist */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val artist: String? = null,
    /** a playlist's id, a mix's key */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val key: String? = null,
) {
    /** the same thing as that one: songs and artists by name, whatever their number here */
    fun isSame(o: TasteThing): Boolean = kind == o.kind && when (kind) {
        "mix" -> mixKey(key) == mixKey(o.key)
        "playlist" -> key == o.key
        "artist" -> folded(name) == folded(o.name)
        else -> folded(name) == folded(o.name) && folded(artist) == folded(o.artist)
    }

    private fun folded(s: String?) = s.orEmpty().trim().lowercase()

    /** the player writes a mix's key with dashes, discover with underscores */
    private fun mixKey(s: String?) = folded(s).replace('_', '-')
}

data class LeftOut(val id: Int, val thing: TasteThing)

/** what this profile's recommendations aren't learned from (api/discover_routes.py left-out) */
class TasteClient(baseUrl: String, private val http: Call.Factory) {
    private val url = "${baseUrl.trimEnd('/')}/api/discover/left-out"

    @Serializable
    private data class Row(val id: Int, val kind: String = "", val key: String? = null, val name: String = "", val artist: String? = null)

    @Serializable
    private data class Rows(val items: List<Row> = emptyList())

    data class Kept(val id: Int, val plays: Int)

    suspend fun list(): Reply<List<LeftOut>> = send(Request.Builder().url(url).get().build()) { body ->
        lenient.decodeFromString<Rows>(body).items.map { LeftOut(it.id, TasteThing(it.kind, it.name, it.artist, it.key)) }
    }

    /** its plays go on counting in the history, stats and scrobbles; [Kept.plays] says how many there are */
    suspend fun keepOut(what: TasteThing): Reply<Kept> =
        send(Request.Builder().url(url).post(lenient.encodeToString(what).toRequestBody("application/json".toMediaType())).build()) { body ->
            val o = lenient.parseToJsonElement(body).jsonObject
            Kept(requireNotNull(o["id"]?.jsonPrimitive?.intOrNull), o["plays"]?.jsonPrimitive?.intOrNull ?: 0)
        }

    suspend fun letIn(id: Int): Reply<Unit> = send(Request.Builder().url("$url/$id").delete().build()) { }

    private suspend fun <T> send(request: Request, parse: (String) -> T): Reply<T> =
        withContext(Dispatchers.IO) { http.reply(request, parse) }
}
