package net.ssync.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** whether this phone may let others in, and what it has to send along */
@Serializable
data class LinkStanding(
    val available: Boolean = false,
    val allowed: Boolean = false,
    /** why not, in the server's words */
    val words: String? = null,
    /** pin, password, browser (only one can do it), or nothing to ask */
    val proof: String? = null,
    @SerialName("profile_name") val profile: String? = null,
    val fingerprint: String? = null,
) {
    /** "AE03-96A6-68C3", the way the other screen shows it */
    val print: String get() = fingerprint.orEmpty().uppercase().chunked(4).joinToString("-")
}

/** the device that shows the code */
@Serializable
data class LinkAsk(
    @SerialName("claim_id") val id: String = "",
    @SerialName("device_name") val name: String = "",
    val app: String = "",
    @SerialName("app_version") val version: String = "",
    /** it joins as whoever lets it in, instead of picking its profile itself */
    @SerialName("binds_profile") val joinsAsYou: Boolean = false,
)

/**
 * lets a tv in by the short code on its screen, from a phone that's paired.
 * a server up to 3.8.0 only takes it from a browser: 403
 */
class LinkClient(baseUrl: String, private val http: Call.Factory) {
    private val base = "${baseUrl.trimEnd('/')}/api/devices/link"

    suspend fun standing(): Reply<LinkStanding> = call(Request.Builder().url(base).build()) { lenient.decodeFromString(it) }

    suspend fun find(code: String): Reply<LinkAsk> = post("/claim", "code" to shortCode(code)) { lenient.decodeFromString<Found>(it).claim }

    /** [way]: pin or password, as [LinkStanding.proof] says. [stillWaits] tells a wrong one from a request that's gone */
    suspend fun letIn(id: String, way: String?, proof: String): Reply<Unit> =
        post("/${seg(id)}/approve", *listOfNotNull(way?.let { it to proof }).toTypedArray()) { }

    suspend fun turnAway(id: String): Reply<Unit> = post("/${seg(id)}/deny") { }

    private suspend fun <T> post(path: String, vararg what: Pair<String, String>, parse: (String) -> T): Reply<T> {
        val body = buildJsonObject { what.forEach { (k, v) -> put(k, JsonPrimitive(v)) } }
        return call(Request.Builder().url(base + path).post(body.toString().toRequestBody(JSON)).build(), parse)
    }

    private suspend fun <T> call(request: Request, parse: (String) -> T): Reply<T> = withContext(Dispatchers.IO) {
        try {
            http.newCall(request).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (r.isSuccessful) Reply.Ok(parse(body)) else Reply.Refused(r.code, words(body))
            }
        } catch (_: Exception) {
            Reply.Unreachable
        }
    }

    private fun words(body: String): String {
        val said: JsonObject? = runCatching { lenient.parseToJsonElement(body).jsonObject }.getOrNull()
        return (said?.get("message") as? JsonPrimitive)?.contentOrNull.orEmpty()
    }

    @Serializable private class Found(val claim: LinkAsk = LinkAsk())

    companion object {
        const val LETTERS = 6
        private val JSON = "application/json".toMediaType()

        /** what somebody typed, without the dash and the rest */
        fun letters(raw: String): String = raw.filter { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' }.take(LETTERS).uppercase()

        fun shortCode(raw: String): String = letters(raw).let { if (it.length > 3) "${it.take(3)}-${it.drop(3)}" else it }

        /** a wrong pin, or too many of them: the device still waits. anything else, its request is gone */
        fun stillWaits(code: Int): Boolean = code == 403 || code == 429
    }
}
