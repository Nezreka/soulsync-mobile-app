package net.ssync.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * the order a person's playlists stand in: Liked Songs, the pinned ones, the
 * ones never placed (new ones) as they come, then the ones they put in an
 * order. the web's rules (features/playlists/own-order.ts), so both show the
 * same list
 */
object PlaylistOrder {
    private enum class Group { LEADS, PINNED, REST }

    private fun group(p: MusicPlaylist) = when {
        p.liked -> Group.LEADS
        p.pinned == true -> Group.PINNED
        else -> Group.REST
    }

    /** they put these in an order once */
    fun isArranged(all: List<MusicPlaylist>): Boolean = all.any { group(it) == Group.REST && it.position != null }

    fun shown(all: List<MusicPlaylist>): List<MusicPlaylist> {
        val placed = all.sortedBy { it.position ?: -1 }
        fun of(list: List<MusicPlaylist>, g: Group) = list.filter { group(it) == g }
        return of(all, Group.LEADS) + of(placed, Group.PINNED) + of(if (isArranged(all)) placed else all, Group.REST)
    }

    /** the ids of its group once [id] is one place earlier (-1) or later (1). null at the edge */
    fun moved(shown: List<MusicPlaylist>, id: String, by: Int): List<Int>? {
        val row = shown.firstOrNull { it.idString == id } ?: return null
        val ids = shown.filter { group(it) == group(row) }.mapNotNull { it.idString.toIntOrNull() }.toMutableList()
        val at = ids.indexOf(id.toIntOrNull() ?: return null)
        if (at + by !in ids.indices) return null
        ids[at] = ids[at + by].also { ids[at + by] = ids[at] }
        return ids
    }

    /** the list as the server sends it once that order is saved */
    fun placed(all: List<MusicPlaylist>, ids: List<Int>): List<MusicPlaylist> =
        all.map { p -> ids.indexOf(p.idString.toIntOrNull()).takeIf { it >= 0 }?.let { p.copy(position = it) } ?: p }

    /** and once their order is gone: pins stay */
    fun unplaced(all: List<MusicPlaylist>, ids: List<Int>): List<MusicPlaylist> =
        all.map { p -> if (p.pinned == true || p.idString.toIntOrNull() !in ids) p else p.copy(position = null) }
}

/** pins and the own order on the server (api/player.py), per profile */
class PlaylistShelfClient(baseUrl: String, private val http: Call.Factory) {
    private val base = baseUrl.trimEnd('/')

    data class Place(val pinned: Boolean, val position: Int?)

    /** where it stands after that */
    suspend fun pin(id: Int, pinned: Boolean): Reply<Place> =
        send("POST", "/$id/pin", buildJsonObject { put("pinned", JsonPrimitive(pinned)) }.toString()) { body ->
            val o = lenient.parseToJsonElement(body).jsonObject
            Place(o["pinned"]?.jsonPrimitive?.booleanOrNull ?: pinned, o["position"]?.jsonPrimitive?.intOrNull)
        }

    suspend fun order(ids: List<Int>): Reply<Unit> = send("PUT", "/order", idsBody(ids)) { }

    /** these back to the usual order */
    suspend fun reset(ids: List<Int>): Reply<Unit> = send("DELETE", "/order", idsBody(ids)) { }

    private fun idsBody(ids: List<Int>) =
        buildJsonObject { put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }) }.toString()

    private suspend fun <T> send(method: String, path: String, body: String, parse: (String) -> T): Reply<T> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$base/api/player/playlists$path")
            .method(method, body.toRequestBody("application/json".toMediaType())).build()
        http.reply(request, parse)
    }
}
