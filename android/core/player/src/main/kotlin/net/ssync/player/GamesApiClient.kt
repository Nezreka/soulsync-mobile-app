package net.ssync.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * The games side of the server (api/games): the profile's library, a
 * game's page, and the play sessions it streams over WebRTC (the web
 * player's use-games-webrtc.ts, the same routes and shapes).
 *
 * Watching a live game needs no Games access: the session list and the
 * watch routes answer every profile (within its age rating), so a profile
 * without Games still sees and spectates live games from Watching now.
 */
class GamesApiClient(
    baseUrl: String,
    private val client: OkHttpClient,
) {
    private val base = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true; explicitNulls = false }

    fun absolute(url: String?): String? = when {
        url.isNullOrBlank() -> null
        url.startsWith("http") -> url
        else -> base + (if (url.startsWith("/")) url else "/$url")
    }

    /** this profile's owned games, Continue playing, favorites and live sessions */
    suspend fun catalog(): GamesResult<GamesCatalog> = get("/api/games/player/catalog") { json.decodeFromString(it) }

    /** live game sessions anyone may watch (Watching now) */
    suspend fun liveSessions(): GamesResult<List<GameSession>> =
        get("/api/games/sessions") { json.decodeFromString<SessionList>(it).sessions }

    suspend fun session(sessionId: String): GamesResult<GameSession> =
        get("/api/games/sessions/${seg(sessionId)}") { json.decodeFromString<SessionEnvelope>(it).session!! }

    // ── remote play: the paired PS5s, PS4s and PCs ───────────────────────
    /** the ones this profile may play: an admin's, and any shared with it.
     *  empty when the server keeps the apps out (and for one without it) */
    suspend fun remoteHosts(): GamesResult<RemoteHostList> =
        get("/api/games/remote/player") { json.decodeFromString<RemoteHostList>(it) }

    /** awake, in rest mode or off, and what's running, by host. it asks the consoles, so it takes a second */
    suspend fun remoteStates(): GamesResult<Map<String, RemoteState>> =
        get("/api/games/remote/player/state") { json.decodeFromString<RemoteStates>(it).states }

    /** a PC game's own cover, as the PC keeps it */
    fun remoteArt(hostId: String, appId: String) = "/api/games/remote/hosts/${seg(hostId)}/apps/${seg(appId)}/art"

    /** a PC's apps (Desktop, Steam Big Picture, whatever Sunshine lists) */
    suspend fun remoteApps(hostId: String): GamesResult<List<RemoteApp>> =
        get("/api/games/remote/hosts/${seg(hostId)}/apps") { json.decodeFromString<RemoteAppList>(it).apps }

    /** wakes it if it sleeps (a PS5 takes up to 35 s) and starts the stream.
     *  [loginPin]: the console user's passcode, kept by the server with the pairing.
     *  [takeOver]: an admin's, ends whoever is playing on it.
     *  [fps]: the most this screen shows (a PC goes above 60 when the server's settings let it).
     *  [ask]: what else this device shows and plays. an older server reads past what it doesn't know */
    suspend fun remoteStart(
        hostId: String, app: RemoteApp? = null, loginPin: String? = null, takeOver: Boolean = false, fps: Int = 60, ask: StreamAsk? = null,
    ): GamesResult<RemoteSession> =
        post(
            "/api/games/remote/hosts/${seg(hostId)}/sessions",
            buildJsonObject {
                put("wake", true)
                app?.let { put("app_id", it.id); put("app_title", it.title) }
                loginPin?.let { put("login_pin", it) }
                if (takeOver) put("take_over", true)
                if (fps > 60) put("fps", fps)
                ask?.let { a ->
                    if (a.lines > 0) put("screen_height", a.lines)
                    a.size?.let { put("height", it) }
                    if (a.fresh) put("fresh", true)
                    if (a.padKind > 0) put("pad_kind", a.padKind)
                    if (a.hevc) put("prefer_hevc", true)
                    if (a.hevc && a.hdr) put("hdr", true)
                    if (a.channels > 2) put("audio_channels", a.channels)
                    a.maxKbps?.let { put("max_kbps", it) }
                }
            },
            with = waking,
        ) { json.decodeFromString<RemoteSessionEnvelope>(it).session!! }

    /** what a start that isn't answered yet is waiting for ([RemoteStarting.stage]) */
    suspend fun remoteStarting(hostId: String): GamesResult<RemoteStarting> =
        get("/api/games/remote/hosts/${seg(hostId)}/starting") { json.decodeFromString<RemoteStarting>(it) }

    suspend fun remoteSession(sessionId: String): GamesResult<RemoteSession> =
        get(at(sessionId)) { json.decodeFromString<RemoteSessionEnvelope>(it).session!! }

    /** [quitApp]: close the game on the PC too, not only the stream. [rest]: the console goes to rest mode with it */
    suspend fun remoteEnd(sessionId: String, quitApp: Boolean = false, rest: Boolean = false): GamesResult<Unit> =
        post("${at(sessionId)}/end", buildJsonObject { put("quit_app", quitApp); if (rest) put("rest", true) }) { }

    private val waking by lazy {
        client.newBuilder()
            .readTimeout(100, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(110, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    /** what the server answers when it's done: a game in a zip is unpacked first, a PS3 one gets three minutes
     *  to start, and a big console 45 seconds to write its state. given up on sooner, it carried on alone */
    private val patient by lazy { client.newBuilder().readTimeout(10, java.util.concurrent.TimeUnit.MINUTES).build() }

    /** asked on its own: a start takes minutes when all is well, and one to a server that's off just as long */
    suspend fun serverState(): ServerState {
        val ask = Request.Builder().url("$base/api/startup-status").get().build()
        return when (val r = call(ask, false, { serverSays(it, "status") }, quick)) {
            is GamesResult.Ok -> if (r.data == "starting") ServerState.Starting else ServerState.Up
            // one that has nothing to say about it answers too, so it's up
            is GamesResult.Failed -> if (r.code in 1..499) ServerState.Up else ServerState.Gone
            GamesResult.Revoked -> ServerState.Up
        }
    }

    private val quick by lazy { client.newBuilder().callTimeout(5, java.util.concurrent.TimeUnit.SECONDS).build() }

    /** where a session's routes live: a remote play one has its own */
    private fun at(sessionId: String) =
        "/api/games/${if (isRemotePlay(sessionId)) "remote/" else ""}sessions/${seg(sessionId)}"

    suspend fun setFavorite(gameId: Int, on: Boolean): GamesResult<Unit> =
        post("/api/games/favorites/$gameId", buildJsonObject { put("on", on) }) { }

    /** start (or Instant Resume) a game; a game this profile is already playing joins that session */
    suspend fun start(gameId: Int, clientKind: String, instantResume: Boolean = true): GamesResult<GameStart> =
        post(
            "/api/games/sessions/start",
            buildJsonObject {
                put("game_id", gameId)
                put("client_kind", clientKind)
                put("instant_resume", instantResume)
            },
            with = patient,
        ) { json.decodeFromString(it) }

    suspend fun iceConfig(sessionId: String): GamesResult<IceConfig> =
        get("${at(sessionId)}/webrtc/ice-config") { json.decodeFromString(it) }

    /**
     * the offer goes up, the host's answer comes back (503 with simulated when
     * no host runs). audioSync false: the host puts the sound in a stream of its
     * own, so WebRTC never holds the picture back to line the sound up
     */
    suspend fun offer(sessionId: String, sdp: String, audioSync: Boolean = true, nativeSync: Boolean = false): GamesResult<WebRtcAnswer> =
        post(
            "${at(sessionId)}/webrtc/offer",
            buildJsonObject {
                put("sdp", sdp)
                put("type", "offer")
                if (!audioSync) put("audio_sync", false)
                if (nativeSync && audioSync) put("native_sync", true)
            },
            acceptErrorBody = true,
        ) { json.decodeFromString(it) }

    suspend fun ice(sessionId: String, candidate: String, sdpMid: String): GamesResult<Unit> =
        post(
            "${at(sessionId)}/webrtc/ice",
            buildJsonObject {
                put("candidate", candidate)
                put("sdpMid", sdpMid)
            },
        ) { }

    /** put the game away for later (Instant Resume). [leftEarly]: you were gone before it was up, so it stays
     *  when somebody came to it meanwhile, you with a second press among them */
    suspend fun park(sessionId: String, leftEarly: Boolean = false): GamesResult<Unit> =
        post("/api/games/sessions/${seg(sessionId)}/park", buildJsonObject { if (leftEarly) put("left_early", true) }) { }
    suspend fun end(sessionId: String): GamesResult<Unit> = post("/api/games/sessions/${seg(sessionId)}/end") { }
    suspend fun pause(sessionId: String): GamesResult<Unit> = post("/api/games/sessions/${seg(sessionId)}/pause") { }

    /** a paused game goes on. refused (409) once the server put it away: [start] brings it back */
    suspend fun resume(sessionId: String): GamesResult<Unit> = post("/api/games/sessions/${seg(sessionId)}/resume") { }

    suspend fun swapDisc(sessionId: String, discIndex: Int): GamesResult<Unit> =
        post("/api/games/sessions/${seg(sessionId)}/disc", buildJsonObject { put("disc_index", discIndex) }, with = patient) { }

    /** the id it was saved under, for [loadState] */
    suspend fun saveState(sessionId: String, slot: Int = 0): GamesResult<Int?> =
        post("/api/games/sessions/${seg(sessionId)}/save-state", buildJsonObject { put("slot", slot) }, with = patient) {
            json.decodeFromString<SavedStateEnvelope>(it).state?.id
        }

    /** what the slot holds, into the running game. [stateId]: the one saved from here last,
     *  an older server doesn't know slots and loads by nothing else */
    suspend fun loadState(sessionId: String, slot: Int = 0, stateId: Int? = null): GamesResult<LoadedState> =
        post(
            "/api/games/sessions/${seg(sessionId)}/load-state",
            buildJsonObject {
                put("slot", slot)
                stateId?.let { put("state_id", it) }
            },
            with = patient,
        ) { json.decodeFromString(it) }

    suspend fun telemetry(sessionId: String, body: JsonObject): GamesResult<GameTelemetry> =
        post("/api/games/sessions/${seg(sessionId)}/telemetry", body) { json.decodeFromString(it) }

    /** spectate: the session's buffered HLS stream (Roku, and anyone without Games) */
    suspend fun watchJoin(sessionId: String, clientKind: String): GamesResult<WatchJoin> =
        post(
            "/api/games/sessions/${seg(sessionId)}/watch/join",
            buildJsonObject { put("client_kind", clientKind) },
        ) { json.decodeFromString(it) }

    suspend fun watchLeave(sessionId: String): GamesResult<Unit> =
        post("/api/games/sessions/${seg(sessionId)}/watch/leave") { }

    /** take a free player slot (P2-P4) of a co-op game */
    /** the device kind rides along (the server treats a missing one as a desktop) */
    suspend fun coopJoin(sessionId: String, clientKind: String): GamesResult<CoopJoin> =
        post(
            "/api/games/sessions/${seg(sessionId)}/coop/join",
            buildJsonObject { put("client_kind", clientKind) },
        ) { json.decodeFromString(it) }

    /** another controller on the screen the game is played on: its own player */
    suspend fun coopAdd(sessionId: String, clientKind: String): GamesResult<CoopJoin> =
        post(
            "/api/games/sessions/${seg(sessionId)}/coop/join",
            buildJsonObject {
                put("client_kind", clientKind)
                put("local", true)
            },
        ) { json.decodeFromString(it) }

    suspend fun coopLeave(sessionId: String, slot: Int): GamesResult<Unit> =
        post("/api/games/sessions/${seg(sessionId)}/coop/leave", buildJsonObject { put("slot", slot) }) { }

    // ── plumbing ───────────────────────────────────────────────────────
    private fun seg(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private suspend fun <T> get(path: String, parse: (String) -> T): GamesResult<T> =
        call(Request.Builder().url(base + path).get().build(), false, parse)

    private suspend fun <T> post(
        path: String,
        body: JsonObject = JsonObject(emptyMap()),
        acceptErrorBody: Boolean = false,
        with: OkHttpClient = client,
        parse: (String) -> T,
    ): GamesResult<T> = call(
        Request.Builder().url(base + path).post(body.toString().toRequestBody(JSON_TYPE)).build(),
        acceptErrorBody,
        parse,
        with,
    )

    private suspend fun <T> call(req: Request, acceptErrorBody: Boolean, parse: (String) -> T, with: OkHttpClient = client): GamesResult<T> =
        withContext(Dispatchers.IO) {
            try {
                with.newCall(req).execute().use { res ->
                    val text = res.body?.string().orEmpty()
                    when {
                        res.isSuccessful || (acceptErrorBody && text.startsWith("{")) ->
                            runCatching { GamesResult.Ok(parse(text)) }
                                .getOrElse { GamesResult.Failed("The server's answer didn't make sense") }
                        res.code == 401 && net.ssync.network.isRevocation(text) -> GamesResult.Revoked
                        else -> GamesResult.Failed(
                            serverSays(text, "error") ?: serverSays(text, "message")
                                ?: if (res.code in PROXY) UNREACHABLE else "Server returned HTTP ${res.code}",
                            res.code,
                            // what our server says about a game has a code: this is a proxy in front, or it's still starting
                            away = res.code >= 502 && serverSays(text, "code") == null,
                        )
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // a screen that went away, not a server that failed
            } catch (e: Exception) {
                // the system's words for that are an address and a number of milliseconds
                val away = e is java.io.IOException
                GamesResult.Failed(e.message?.takeUnless { away } ?: UNREACHABLE, away = away)
            }
        }

    /** a refusal's own sentence ("This game exceeds this profile's maximum age rating."), or its code */
    private fun serverSays(text: String, key: String): String? = runCatching {
        ((json.parseToJsonElement(text) as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull
    }.getOrNull()?.takeIf { it.isNotBlank() }

    companion object {
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
        const val UNREACHABLE = "Can't reach SoulSync."
        /** what a proxy or a tunnel answers for a server it can't reach */
        private val PROXY = setOf(502, 504) + (520..530)

        fun isRemotePlay(sessionId: String) = sessionId.startsWith("remote-")
    }
}

enum class ServerState { Up, Starting, Gone }

sealed interface GamesResult<out T> {
    data class Ok<T>(val data: T) : GamesResult<T>
    /** [away]: nobody was there to answer, or only a proxy, or a server that's still starting */
    data class Failed(val message: String, val code: Int = 0, val away: Boolean = false) : GamesResult<Nothing>
    data object Revoked : GamesResult<Nothing>
}

fun <T> GamesResult<T>.orNull(): T? = (this as? GamesResult.Ok)?.data

@Serializable
data class GamesCatalog(
    val ready: Boolean = false,
    val missing: List<String> = emptyList(),
    val games: List<PlayerGame> = emptyList(),
    val favorites: List<Int> = emptyList(),
    val systems: List<GameSystemCount> = emptyList(),
    @SerialName("continue_playing") val continuePlaying: List<ContinueGame> = emptyList(),
    @SerialName("live_sessions") val liveSessions: List<GameSession> = emptyList(),
)

@Serializable
data class GameSystemCount(val code: String, val name: String, @SerialName("owned_games") val ownedGames: Int = 0)

@Serializable
data class PlayerGame(
    val id: Int,
    val name: String,
    val system: String,
    @SerialName("system_name") val systemName: String = "",
    val region: String? = null,
    val summary: String? = null,
    val genres: List<String> = emptyList(),
    val year: Int? = null,
    val developer: String? = null,
    val publisher: String? = null,
    val rating: Double? = null,
    @SerialName("age_rating") val ageRating: String? = null,
    @SerialName("max_players_offline") val maxPlayers: Int? = null,
    val coop: Boolean = false,
    @SerialName("boxart_url") val boxartUrl: String? = null,
    @SerialName("backdrop_url") val backdropUrl: String? = null,
    @SerialName("has_sram") val hasSram: Boolean = false,
    @SerialName("has_instant_resume") val hasInstantResume: Boolean = false,
    @SerialName("last_played_at") val lastPlayedAt: String? = null,
    @SerialName("play_seconds") val playSeconds: Long = 0,
    @SerialName("disc_count") val discCount: Int = 0,
    val favorite: Boolean = false,
)

@Serializable
data class ContinueGame(
    @SerialName("game_id") val gameId: Int,
    @SerialName("game_name") val gameName: String = "",
    val system: String = "",
    @SerialName("boxart_url") val boxartUrl: String? = null,
    @SerialName("has_instant_resume") val hasInstantResume: Boolean = false,
    @SerialName("last_played_at") val lastPlayedAt: String? = null,
)

@Serializable
data class GameTelemetry(val telemetry: GameTiming? = null)

@Serializable
data class GameTiming(val host: GameHostTiming? = null)

@Serializable
data class GameHostTiming(
    @SerialName("target_fps") val targetFps: Double? = null,
    @SerialName("readback_ms") val captureMs: Double? = null,
    @SerialName("encode_ms") val encodeMs: Double? = null,
    val encoder: String? = null,
    @SerialName("bitrate_ceiling_kbps") val ceiling: Int? = null,
    /** the game takes a keyboard (few consoles have one) */
    val keyboard: Boolean = false,
)

@Serializable
data class GameSession(
    val id: String,
    @SerialName("game_id") val gameId: Int = 0,
    @SerialName("game_name") val gameName: String = "",
    @SerialName("system_code") val systemCode: String = "",
    val state: String = "",
    @SerialName("handoff_state") val handoffState: String = "",
    @SerialName("handoff_epoch") val handoffEpoch: Int = 0,
    @SerialName("host_profile_id") val hostProfileId: Int = 0,
    @SerialName("driver_profile_id") val driverProfileId: Int = 0,
    @SerialName("viewer_count") val viewerCount: Int = 0,
    @SerialName("coop_available") val coopAvailable: Boolean = false,
    @SerialName("max_players") val maxPlayers: Int = 1,
    val slots: Map<String, JsonElement> = emptyMap(),
    @SerialName("hls_url") val hlsUrl: String? = null,
    @SerialName("boxart_url") val boxartUrl: String? = null,
    @SerialName("disc_count") val discCount: Int = 0,
    @SerialName("active_disc_index") val activeDiscIndex: Int = 0,
    /** why the game stopped by itself, a crash or a restart of the server */
    val stopped: String? = null,
)

@Serializable
private data class SessionList(val sessions: List<GameSession> = emptyList())

@Serializable
private data class SessionEnvelope(val session: GameSession? = null)

@Serializable
private data class SavedState(val id: Int)

@Serializable
private data class SavedStateEnvelope(val state: SavedState? = null)

/** [loaded] only when the game took it, else the server's words for why not */
@Serializable
data class LoadedState(val loaded: Boolean = false, val toast: String? = null, val error: String? = null)

@Serializable
data class GameStart(
    val session: GameSession,
    @SerialName("resumed_from") val resumedFrom: String? = null,
    val toast: String? = null,
)

@Serializable
data class IceServer(val urls: JsonElement? = null, val username: String? = null, val credential: String? = null) {
    fun urlList(): List<String> = when (val u = urls) {
        is JsonPrimitive -> listOf(u.content)
        is kotlinx.serialization.json.JsonArray -> u.mapNotNull { (it as? JsonPrimitive)?.content }
        else -> emptyList()
    }
}

@Serializable
data class IceConfig(
    @SerialName("native_host") val nativeHost: Boolean = false,
    val reason: String? = null,
    @SerialName("unavailable_reason") val unavailableReason: String? = null,
    @SerialName("ice_servers") val iceServers: List<IceServer> = emptyList(),
    val webrtc: WebRtcInfo? = null,
)

@Serializable
data class WebRtcInfo(@SerialName("data_channel") val dataChannel: DataChannelInfo? = null)

@Serializable
data class DataChannelInfo(val label: String? = null)

@Serializable
data class WebRtcAnswer(
    val ok: Boolean = false,
    val sdp: String? = null,
    val type: String? = null,
    val simulated: Boolean = false,
    val reason: String? = null,
    val error: String? = null,
    /** the input packets the host reads: 2 has how far a trigger is pulled. an older host says nothing */
    @SerialName("input_version") val inputVersion: Int = 1,
    /** what's likely in the way when the stream can't connect */
    @SerialName("network_hint") val networkHint: String? = null,
)

@Serializable
data class WatchJoin(
    val session: GameSession? = null,
    @SerialName("hls_url") val hlsUrl: String? = null,
    @SerialName("can_request_control") val canRequestControl: Boolean = false,
    @SerialName("can_join_coop") val canJoinCoop: Boolean = false,
)

@Serializable
data class CoopJoin(val slot: Int = 2, val session: GameSession? = null)

/** a paired PS5 / PS4 (chiaki) or PC (moonlight). [canPlay]: the server's bridge can stream it */
@Serializable
data class RemoteHost(
    val id: String,
    val kind: String = "",
    val name: String = "",
    val model: String = "",
    @SerialName("can_play") val canPlay: Boolean = false,
    /** who they sign in as, when it's paired for more than one person */
    val account: String? = null,
    val playing: RemotePlaying? = null,
) {
    val isPlayStation: Boolean get() = kind == "chiaki"
}

/** who's on it now. [sessionId] for them, and for admins (who may stop it) */
@Serializable
data class RemotePlaying(val by: String = "", val me: Boolean = false, @SerialName("session_id") val sessionId: String? = null)

@Serializable
data class RemoteHostList(val hosts: List<RemoteHost> = emptyList(), @SerialName("can_manage") val canManage: Boolean = false)

/** awake | standby | off */
@Serializable
data class RemoteState(val state: String = "", val running: String = "")

@Serializable
private data class RemoteStates(val states: Map<String, RemoteState> = emptyMap())

@Serializable
data class RemoteApp(val id: String, val title: String = "")

@Serializable
private data class RemoteAppList(val apps: List<RemoteApp> = emptyList())

/**
 * what this device makes of a PC's or a console's stream: the lines its screen
 * has, HEVC and HDR, the channels its speakers take, and the most its decoder
 * and its wi-fi get through. the server asks the PC for that, and no more
 */
data class StreamAsk(
    val lines: Int = 0,
    /** a size picked by hand, in place of the screen's own */
    val size: Int? = null,
    val hevc: Boolean = false,
    val hdr: Boolean = false,
    val channels: Int = 2,
    val maxKbps: Int? = null,
    /** the full picture, whatever the network did to the last one */
    val fresh: Boolean = false,
    /** what a PC should take the controller for, when that's not an Xbox one (PadKind) */
    val padKind: Int = 0,
)

/** a start under way. [stage]: waking | connecting | letting_go (the console still has the last stream) | opening; "" when none is */
@Serializable
data class RemoteStarting(val stage: String = "", @SerialName("for_s") val seconds: Double = 0.0)

/** how a PC's surround sound is packed: the player's offer has to say it in the same words */
@Serializable
data class SurroundSound(val channels: Int, val streams: Int, val coupled: Int, val mapping: List<Int>)

@Serializable
data class RemoteSession(
    @SerialName("session_id") val id: String,
    val kind: String = "",
    @SerialName("host_name") val hostName: String = "",
    @SerialName("app_title") val appTitle: String = "",
    @SerialName("native_bridge") val nativeBridge: Boolean = false,
    @SerialName("unavailable_reason") val unavailableReason: String? = null,
    @SerialName("quit_reason") val quitReason: String? = null,
    @SerialName("quit_reason_code") val quitCode: String? = null,
    @SerialName("upstream_connected") val upstreamConnected: Boolean? = null,
    val fps: Int = 60,
    /** null: two channels */
    val sound: SurroundSound? = null,
    /** its rest mode can be asked for on the way out */
    @SerialName("can_rest") val canRest: Boolean = false,
    /** a PC's: it can be told that a controller is a PlayStation one */
    @SerialName("pad_kinds") val padKinds: Boolean = false,
    val height: Int = 0,
    /** a PC's: smaller than asked for, because this device's network didn't carry more */
    val eased: Boolean = false,
) {
    /** the console wants its user's passcode (null: it doesn't); true: the one sent was wrong */
    val passcodeWrong: Boolean?
        get() = when (quitCode) {
            "login_pin_required" -> false
            "login_pin_incorrect" -> true
            else -> null
        }

    /** why it can't play, in the console's or the server's words */
    val refusal: String?
        get() = if (nativeBridge) null else quitReason ?: unavailableReason ?: "Couldn't start $hostName."

    /** the console ended the stream, and said why */
    val stopped: String?
        get() = quitReason?.takeIf { upstreamConnected != true }
}

@Serializable
private data class RemoteSessionEnvelope(val session: RemoteSession? = null)
