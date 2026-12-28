package net.ssync.player.together

import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import net.ssync.player.lenient
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** what a room answered: how it is now, or why not */
sealed interface RoomReply<out T> {
    data class Ok<T>(val data: T) : RoomReply<T>

    /** the server's own words, to show as they are */
    data class No(val code: Int, val why: String) : RoomReply<Nothing>
    data object Unreachable : RoomReply<Nothing>
}

data class RoomStart(
    val tracks: List<Int>,
    val index: Int,
    val seconds: Double,
    val title: String?,
    val adds: PartyAdds,
    val everyoneSteers: Boolean,
    val invite: List<Int>,
    /** only this device plays, the others pick */
    val jukebox: Boolean = false,
)

/** where songs go in a room's queue. NOW: next, and the first of them comes on */
enum class RoomWhere(val key: String) { END("end"), NEXT("next"), NOW("now") }

enum class SongAct(val key: String) { MOVE("move"), REMOVE("remove"), ACCEPT("accept"), DISMISS("dismiss") }

/** [suggested]: up for the host to decide, not in the queue yet */
data class RoomAdded(val party: ListeningParty, val suggested: Boolean)

interface RoomServer {
    suspend fun list(): RoomReply<List<ListeningParty>>

    /** [rev]: the queue they already have, it only comes along when it's another */
    suspend fun get(id: String, rev: Int?): RoomReply<ListeningParty>
    suspend fun start(what: RoomStart): RoomReply<ListeningParty>
    suspend fun join(id: String): RoomReply<ListeningParty>
    suspend fun leave(id: String): RoomReply<Unit>
    suspend fun end(id: String): RoomReply<Unit>
    suspend fun steer(id: String, action: String, seconds: Double? = null, song: Int? = null): RoomReply<ListeningParty>
    suspend fun rules(id: String, adds: PartyAdds? = null, everyoneSteers: Boolean? = null, jukebox: Boolean? = null): RoomReply<ListeningParty>

    /** the host's jukebox plays on this device from now on */
    suspend fun playHere(id: String): RoomReply<ListeningParty>
    suspend fun add(id: String, tracks: List<Int>, where: RoomWhere): RoomReply<RoomAdded>
    suspend fun change(id: String, song: Int, act: SongAct, before: Int? = null): RoomReply<ListeningParty>
    suspend fun say(id: String, text: String): RoomReply<Unit>

    /** ask more people along. an older server doesn't know this */
    suspend fun invite(id: String, people: List<Int>): RoomReply<Unit>

    /** a guest who came by link has to go */
    suspend fun putOut(id: String, guest: Int): RoomReply<ListeningParty>
}

/**
 * the party routes, as far as they're about music (api/player.py, api/player_listening.py).
 * [device]: this install's name. one person may be in a room with two devices, and a
 * jukebox plays on one of them
 */
class ListeningClient(baseUrl: String, private val http: Call.Factory, private val device: String) : RoomServer {
    private val url = "${baseUrl.trimEnd('/')}/api/player/parties"

    @Serializable
    private data class One(val party: ListeningParty, val added: String? = null)

    @Serializable
    private data class Many(val parties: List<ListeningParty> = emptyList())

    override suspend fun list() = send(Request.Builder().url("$url?music=1").get()) { b ->
        lenient.decodeFromString<Many>(b).parties.filter { it.itemType == "track" }
    }

    override suspend fun get(id: String, rev: Int?) =
        send(Request.Builder().url(of(id) + if (rev != null) "?rev=$rev" else "").get(), ::party)

    override suspend fun start(what: RoomStart) = post(url, ::party) {
        put("item_type", "track")
        putJsonArray("tracks") { what.tracks.forEach { add(it) } }
        put("index", what.index)
        put("position", what.seconds)
        what.title?.takeIf { it.isNotBlank() }?.let { put("title", it) }
        put("adds", what.adds.key)
        put("control_mode", if (what.everyoneSteers) "everyone" else "host")
        if (what.jukebox) put("sound", ListeningParty.JUKEBOX)
        put("player", device)
        if (what.invite.isNotEmpty()) putJsonArray("invite") { what.invite.forEach { add(it) } }
    }

    override suspend fun join(id: String) = post("${of(id)}/join", ::party) { put("ready", true) }

    override suspend fun leave(id: String) = post("${of(id)}/leave", { }) { }

    override suspend fun end(id: String) = send(Request.Builder().url(of(id)).delete()) { }

    override suspend fun steer(id: String, action: String, seconds: Double?, song: Int?) = post("${of(id)}/state", ::party) {
        put("action", action)
        if (seconds != null) put("position", seconds)
        if (song != null) put("song_id", song)
    }

    override suspend fun rules(id: String, adds: PartyAdds?, everyoneSteers: Boolean?, jukebox: Boolean?) = post("${of(id)}/state", ::party) {
        if (adds != null) put("adds", adds.key)
        if (everyoneSteers != null) put("control_mode", if (everyoneSteers) "everyone" else "host")
        if (jukebox != null) put("sound", if (jukebox) ListeningParty.JUKEBOX else ListeningParty.EVERYONE)
        if (jukebox == true) put("player", device)
    }

    override suspend fun playHere(id: String) = post("${of(id)}/state", ::party) { put("player", device) }

    override suspend fun add(id: String, tracks: List<Int>, where: RoomWhere) =
        post("${of(id)}/songs", { b -> lenient.decodeFromString<One>(b).let { RoomAdded(it.party, it.added == "suggested") } }) {
            putJsonArray("tracks") { tracks.forEach { add(it) } }
            put("where", where.key)
        }

    override suspend fun change(id: String, song: Int, act: SongAct, before: Int?) = post("${of(id)}/songs/$song", ::party) {
        put("action", act.key)
        if (before != null) put("before", before)
    }

    override suspend fun say(id: String, text: String) = post("${of(id)}/chat", { }) {
        put("kind", "chat")
        put("body", text)
    }

    override suspend fun invite(id: String, people: List<Int>) = post("${of(id)}/invite", { }) {
        put("invite", JsonArray(people.map(::JsonPrimitive)))
    }

    override suspend fun putOut(id: String, guest: Int) = send(Request.Builder().url("${of(id)}/guests/$guest").delete(), ::party)

    private fun of(id: String) = "$url/${URLEncoder.encode(id, "UTF-8")}"

    private fun party(body: String): ListeningParty = lenient.decodeFromString<One>(body).party

    private suspend fun <T> post(to: String, parse: (String) -> T, body: JsonObjectBuilder.() -> Unit): RoomReply<T> =
        send(Request.Builder().url(to).post(buildJsonObject(body).toString().toRequestBody("application/json".toMediaType())), parse)

    private suspend fun <T> send(request: Request.Builder, parse: (String) -> T): RoomReply<T> = withContext(Dispatchers.IO) {
        try {
            http.newCall(request.header(DEVICE, device).build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (r.isSuccessful) return@use RoomReply.Ok(parse(body))
                val o = runCatching { lenient.parseToJsonElement(body).jsonObject }.getOrNull()
                val said = o?.get("message") ?: o?.get("error")
                RoomReply.No(r.code, runCatching { said?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty())
            }
        } catch (_: Exception) {
            RoomReply.Unreachable
        }
    }

    private companion object {
        const val DEVICE = "X-Room-Player"
    }
}
