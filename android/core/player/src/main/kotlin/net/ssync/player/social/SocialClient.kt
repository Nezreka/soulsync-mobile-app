package net.ssync.player.social

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import net.ssync.player.Reply
import net.ssync.player.lenient
import net.ssync.player.seg
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * friends, their pages and the playlist catalog. the server only answers as the
 * profile this device picked. a [Reply.Refused] says why in words of its own
 */
class SocialClient(baseUrl: String, private val http: Call.Factory) {
    private val base = baseUrl.trimEnd('/')

    /**
     * the server wants a yes to its rules before the first thing that's shared.
     * whoever can put them on the screen does it here, and says true once
     * they're accepted. the call that needed it then goes out once more
     */
    @Volatile var askRules: (suspend () -> Boolean)? = null

    suspend fun overview(): Reply<SocialOverview> = get("social/overview") { lenient.decodeFromString(it) }

    suspend fun page(handle: String): Reply<PersonPage> = get("social/view/${seg(handle)}") { lenient.decodeFromString(it) }

    suspend fun search(words: String): Reply<List<Person>> =
        get("social/search?q=${seg(words)}") { lenient.decodeFromString<Found>(it).results }

    suspend fun ask(handle: String): Reply<Unit> = send("social/friends/request", "target_handle" to handle)
    suspend fun askByCode(code: String): Reply<Unit> = send("social/friends/request", "target_code" to code)

    /** [how]: accept, decline or block */
    suspend fun answer(id: String, how: String): Reply<Unit> = send("social/friends/respond", "friendship_id" to id, "action" to how)

    /** takes a request back, lifts a block */
    suspend fun takeBack(id: String): Reply<Unit> = send("social/friends/remove", "friendship_id" to id)
    suspend fun unfriend(handle: String): Reply<Unit> = send("social/friends/remove", "target_handle" to handle)

    /** ends a friendship too. nobody tells them */
    suspend fun block(handle: String): Reply<Unit> = send("social/friends/block", "target_handle" to handle)

    // ── the rules, and telling the people who run metasync ──

    suspend fun rules(): Reply<SocialRules> = get("social/rules") { lenient.decodeFromString(it) }

    /** a 409: they changed since [version] was read */
    suspend fun acceptRules(version: Int): Reply<Unit> = post("social/rules/accept", "version" to JsonPrimitive(version)) { }

    suspend fun reportPerson(handle: String, why: Complaint): Reply<Unit> = send("social/report", "target_handle" to handle, "reason" to why.reason, "note" to why.note)

    suspend fun reportPlaylist(catalogId: String, why: Complaint): Reply<Unit> = send("playlist-catalog/report", "catalog_id" to catalogId, "reason" to why.reason, "note" to why.note)

    /** only the messages named here can be read by anybody but you two */
    suspend fun reportMessages(handle: String, ids: List<String>, why: Complaint): Reply<Unit> =
        post(
            "social/messages/report", "handle" to JsonPrimitive(handle), "ids" to JsonArray(ids.map(::JsonPrimitive)),
            "reason" to JsonPrimitive(why.reason), "note" to JsonPrimitive(why.note),
        ) { }

    /** your own page, made or changed. an accent or a look that's null is the default */
    suspend fun save(page: OwnPage): Reply<SavedPage> = page.tidy.run {
        post(
            "social/profile/save",
            "enabled" to JsonPrimitive(enabled), "handle" to JsonPrimitive(handle), "display_name" to JsonPrimitive(displayName), "bio" to JsonPrimitive(bio),
            "avatar_data_url" to JsonPrimitive(avatar), "avatar_color" to JsonPrimitive(color), "template_id" to JsonPrimitive(template), "accent" to JsonPrimitive(accent),
            "visibility" to JsonPrimitive(visibility), "show_now_playing" to JsonPrimitive(showsPlaying), "show_top_plays" to JsonPrimitive(showsMost),
            "show_playlists" to JsonPrimitive(showsPlaylists),
        ) { lenient.decodeFromString(it) }
    }

    /** the old code finds nobody any more. friends stay */
    suspend fun newCode(): Reply<Unit> = post("social/profile/rotate-code") { }

    /** your own page, gone here and on metasync, friends and messages with it. 403: a server up to 3.8.0 */
    suspend fun deletePage(): Reply<Unit> = post("social/profile/delete") { }

    suspend fun blend(handle: String): Reply<Blend> =
        post("social/blend", "target_handle" to JsonPrimitive(handle)) { lenient.decodeFromString(it) }

    // ── messages. the server asks metasync for them, a page only asks the server ──

    suspend fun conversations(): Reply<Conversations> = get("social/messages") { lenient.decodeFromString(it) }
    suspend fun unread(): Reply<Unread> = get("social/messages/unread") { lenient.decodeFromString(it) }

    /** the newest ones, or the ones before place [before] */
    suspend fun conversation(handle: String, before: Long? = null): Reply<Conversation> =
        get("social/messages/with/${seg(handle)}${before?.let { "?before=$it" }.orEmpty()}") { lenient.decodeFromString(it) }

    /** the same [id] again is the same message, so asking twice never sends two */
    suspend fun write(handle: String, text: String, id: String): Reply<ChatMessage> =
        post("social/messages/send", "handle" to JsonPrimitive(handle), "text" to JsonPrimitive(text), "id" to JsonPrimitive(id)) { lenient.decodeFromString<Written>(it).message }

    suspend fun writeAgain(id: String): Reply<ChatMessage> =
        post("social/messages/again", "id" to JsonPrimitive(id)) { lenient.decodeFromString<Written>(it).message }

    suspend fun readUpTo(handle: String, n: Long): Reply<Unit> =
        post("social/messages/read", "handle" to JsonPrimitive(handle), "n" to JsonPrimitive(n)) { }

    /** your server's copy. theirs stays theirs */
    suspend fun clearMessages(handle: String): Reply<Unit> = send("social/messages/clear", "handle" to handle)

    suspend fun messageSettings(on: Boolean? = null, receipts: Boolean? = null, newKey: Boolean = false): Reply<Standing> =
        post(
            "social/messages/settings",
            *listOfNotNull(
                on?.let { "on" to JsonPrimitive(it) }, receipts?.let { "read_receipts" to JsonPrimitive(it) }, ("new_key" to JsonPrimitive(true)).takeIf { newKey },
            ).toTypedArray(),
        ) { lenient.decodeFromString(it) }

    /** no words are the newest ones */
    suspend fun catalog(words: String = "", filter: CatalogFilter? = null, offset: Int = 0): Reply<CatalogPage> {
        val chosen = filter?.let { "&${if (it.tag) "tag" else "genre"}=${seg(it.value)}" }.orEmpty()
        return get("playlist-catalog/search?q=${seg(words)}&limit=$PAGE&offset=$offset$chosen") { lenient.decodeFromString(it) }
    }

    suspend fun whole(key: String): Reply<CatalogWhole> = get("playlist-catalog/entries/${seg(key)}") { lenient.decodeFromString(it) }

    suspend fun followed(): Reply<List<Followed>> = get("playlist-follows") { lenient.decodeFromString<Follows>(it).follows }

    /** what a link somebody gave you leads to. nothing is kept by asking */
    suspend fun look(link: String): Reply<LinkedList> =
        post("playlist-follows/preview", "url" to JsonPrimitive(link)) { lenient.decodeFromString<Looked>(it).preview }

    /** [stranger]: a link out of the catalog, so it never leads to a server at home */
    suspend fun follow(link: String, stranger: Boolean = true): Reply<Followed> =
        post("playlist-follows", *linked(link, stranger)) { lenient.decodeFromString<Made>(it).follow }

    /** its songs as a playlist of your own, once */
    suspend fun copy(link: String, stranger: Boolean = true): Reply<CopiedPlaylist> =
        post("playlist-follows/copy", *linked(link, stranger)) { lenient.decodeFromString<Copied>(it).playlist }

    private fun linked(link: String, stranger: Boolean): Array<Pair<String, JsonElement>> =
        listOfNotNull("url" to JsonPrimitive(link), ("from_catalog" to JsonPrimitive(true)).takeIf { stranger }).toTypedArray()

    /** reads it again now. the words: why it couldn't be */
    suspend fun sync(id: Int): Reply<String?> =
        post("playlist-follows/$id/sync") { (lenient.parseToJsonElement(it).jsonObject["problem"] as? JsonPrimitive)?.contentOrNull }

    suspend fun stop(id: Int): Reply<Unit> = call(Request.Builder().url("$base/api/playlist-follows/$id").delete().build()) { }

    suspend fun songs(id: Int): Reply<FollowedPage> = get("playlist-follows/$id/songs") { lenient.decodeFromString(it) }

    /** where a song of it plays from: this server passes the other's on */
    fun sound(id: Int, song: String): String = "$base/api/playlist-follows/$id/songs/${seg(song)}/sound"

    private suspend fun <T> get(path: String, parse: (String) -> T): Reply<T> = call(Request.Builder().url("$base/api/$path").build(), parse)

    private suspend fun send(path: String, vararg what: Pair<String, String>): Reply<Unit> =
        post(path, *what.map { (k, v) -> k to JsonPrimitive(v) }.toTypedArray()) { }

    private suspend fun <T> post(path: String, vararg what: Pair<String, JsonElement>, parse: (String) -> T): Reply<T> {
        val body = buildJsonObject { what.forEach { (k, v) -> put(k, v) } }
        return call(Request.Builder().url("$base/api/$path").post(body.toString().toRequestBody(JSON)).build(), parse)
    }

    private suspend fun <T> call(request: Request, parse: (String) -> T): Reply<T> {
        val (said, rulesFirst) = once(request, parse)
        val ask = askRules
        if (!rulesFirst || ask == null) return said
        return if (ask()) once(request, parse).first else Reply.Refused(409, NOT_NOW)
    }

    /**
     * other servers are asked behind this, one after another: longer than a
     * call of our own. true beside the answer: it's the rules that are missing
     */
    private suspend fun <T> once(request: Request, parse: (String) -> T): Pair<Reply<T>, Boolean> = withContext(Dispatchers.IO) {
        try {
            http.newCall(request).apply { timeout().timeout(WAIT_S, TimeUnit.SECONDS) }.execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (r.isSuccessful) Reply.Ok(parse(body)) to false
                else said(body).let { Reply.Refused(r.code, words(it)) to (it?.word("code") == RULES) }
            }
        } catch (_: Exception) {
            Reply.Unreachable to false
        }
    }

    private fun said(body: String): JsonObject? = runCatching { lenient.parseToJsonElement(body).jsonObject }.getOrNull()

    private fun JsonObject.word(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)

    /** some of these routes put a name in "error" and the words in "message" */
    private fun words(said: JsonObject?): String = said?.word("message") ?: said?.word("error").orEmpty()

    @Serializable private class Found(val results: List<Person> = emptyList())
    @Serializable private class Follows(val follows: List<Followed> = emptyList())
    @Serializable private class Looked(val preview: LinkedList = LinkedList())
    @Serializable private class Made(val follow: Followed = Followed())
    @Serializable private class Written(val message: ChatMessage = ChatMessage())
    @Serializable private class Copied(val playlist: CopiedPlaylist = CopiedPlaylist())

    companion object {
        const val PAGE = 48
        private const val WAIT_S = 90L
        private const val RULES = "rules"
        private const val NOT_NOW = "Nothing was shared. It needs a yes to the rules first."
        private val JSON = "application/json".toMediaType()
    }
}
