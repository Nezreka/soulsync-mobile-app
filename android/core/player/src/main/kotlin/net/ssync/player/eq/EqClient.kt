package net.ssync.player.eq

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.ssync.player.Reply
import net.ssync.player.lenient
import net.ssync.player.reply
import net.ssync.player.seg
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** a pair of headphones somebody measured. [by] says who */
@Serializable
data class Headphones(val id: String, val name: String, val by: String = "")

/** the person's curves on the server, and autoeq's headphones (api/player.py) */
class EqClient(baseUrl: String, private val http: Call.Factory) {
    private val base = baseUrl.trimEnd('/')

    @Serializable private class Curves(val curves: List<EqCurve> = emptyList())
    @Serializable private class Found(val headphones: List<Headphones> = emptyList())
    @Serializable private class File(val text: String = "")

    suspend fun curves(): Reply<List<EqCurve>> = ask("/api/player/eq-curves") { lenient.decodeFromString(Curves.serializer(), it).curves.map(EqCurve::clean) }

    suspend fun keep(curve: EqCurve): Reply<Unit> {
        val body = whole.encodeToString(EqCurve.serializer(), curve).toRequestBody("application/json".toMediaType())
        return ask("/api/player/eq-curves/${seg(curve.id)}", { put(body) }) { }
    }

    suspend fun delete(id: String): Reply<Unit> = ask("/api/player/eq-curves/${seg(id)}", { delete() }) { }

    /** the ones with every word of [query] in their name */
    suspend fun find(query: String): Reply<List<Headphones>> =
        ask("/api/player/headphones?q=${seg(query)}") { lenient.decodeFromString(Found.serializer(), it).headphones }

    /** the parametric eq file of one of them */
    suspend fun file(id: String): Reply<String> = ask("/api/player/headphones?id=${seg(id)}") { lenient.decodeFromString(File.serializer(), it).text }

    private suspend fun <T> ask(path: String, how: Request.Builder.() -> Request.Builder = { get() }, parse: (String) -> T): Reply<T> =
        withContext(Dispatchers.IO) { http.reply(Request.Builder().url(base + path).how().build(), parse) }

    private companion object {
        // the server wants every band whole
        val whole = Json { encodeDefaults = true }
    }
}
