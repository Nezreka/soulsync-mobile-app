package net.ssync.player.skins

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import net.ssync.player.Reply
import net.ssync.player.SocialProfileRef
import net.ssync.player.lenient
import net.ssync.player.reply
import net.ssync.player.seg
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** a look somebody shares with everyone on the server. [id]: its name there, [skin] may have another one here */
data class SharedSkin(val id: String, val skin: Skin, val yours: Boolean)

/** the looks people share on this server (api/player.py) */
class SkinClient(baseUrl: String, private val http: Call.Factory) {
    private val base = baseUrl.trimEnd('/')

    @Serializable private class Row(val skin: JsonElement, val yours: Boolean = false, val profile: SocialProfileRef = SocialProfileRef())
    @Serializable private class Rows(val skins: List<Row> = emptyList())

    /** the newest first. one made for a newer app is left out */
    suspend fun shared(): Reply<List<SharedSkin>> = ask("/api/player/skins") { body ->
        lenient.decodeFromString(Rows.serializer(), body).skins.mapNotNull { row ->
            val skin = runCatching { lenient.decodeFromJsonElement(Skin.serializer(), row.skin) }.getOrNull()?.takeIf { it.problem() == null }
            skin?.let { SharedSkin(it.id, it.copy(by = if (row.yours) "You" else row.profile.name.take(40)), row.yours) }
        }
    }

    suspend fun share(skin: Skin): Reply<Unit> =
        ask("/api/player/skins/${seg(skin.id)}", { put(Skin.write(skin).toRequestBody("application/json".toMediaType())) }) { }

    /** whoever took it keeps their copy */
    suspend fun unshare(id: String): Reply<Unit> = ask("/api/player/skins/${seg(id)}", { delete() }) { }

    private suspend fun <T> ask(path: String, how: Request.Builder.() -> Request.Builder = { get() }, parse: (String) -> T): Reply<T> =
        withContext(Dispatchers.IO) { http.reply(Request.Builder().url(base + path).how().build(), parse) }
}
