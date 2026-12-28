package net.ssync.player.together

import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.ssync.player.PlayerApiClient

/** a line to show once. [open]: with a way into the room */
data class RoomLine(val text: String, val open: Boolean = false)

/**
 * the listening party this app is in. it lives with the playback service, in
 * the app's process, so it goes on with the screen off or the app closed. on
 * the main thread.
 */
object ListeningRooms {
    private val now = MutableStateFlow<ListeningRoom?>(null)
    val room: StateFlow<ListeningRoom?> = now.asStateFlow()

    /** the player here is the room's. it isn't when a jukebox plays on another device */
    val on: Boolean get() = now.value?.party?.elsewhere == false

    /** the jukebox plays here: everyone's picks wait on this device */
    val jukebox: Boolean get() = on && now.value?.party?.jukebox == true

    private val lines = MutableSharedFlow<RoomLine>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val said: SharedFlow<RoomLine> = lines.asSharedFlow()

    private var client: RoomServer? = null
    private var items: RoomItems? = null
    private var scope: CoroutineScope? = null
    private var keeper: RoomKeeper? = null
    private var loops: List<Job> = emptyList()

    /**
     * the server the rooms are on: your own, at the address it's reached at
     * now. [device]: this install's name there. [local]: a song's file, when it's downloaded
     */
    fun use(api: PlayerApiClient, device: String, local: (Int) -> String?) {
        client = ListeningClient(api.baseUrl, api.pinnedAuthenticatedClient, device)
        items = RoomItems(api, local)
    }

    internal fun open(player: ExoPlayer, scope: CoroutineScope) {
        this.scope = scope
        keeper = RoomKeeper(
            server = { client ?: error("no server for a room") },
            player = RoomDeck(player) { items ?: error("no server for a room") },
            now = System::currentTimeMillis,
            say = { text, open -> lines.tryEmit(RoomLine(text, open)) },
            changed = ::show,
        )
    }

    internal fun close() {
        loops.forEach { it.cancel() }
        loops = emptyList()
        keeper = null
        scope = null
        now.value = null
    }

    private fun show(room: ListeningRoom?) {
        now.value = room
        val on = scope ?: return
        if (room == null) {
            loops.forEach { it.cancel() }
            loops = emptyList()
        } else if (loops.isEmpty()) {
            loops = listOf(
                on.launch { while (isActive) delay(keeper?.follow() ?: break) },
                on.launch {
                    while (isActive) {
                        delay(RoomKeeper.POLL_MS)
                        keeper?.poll() ?: break
                    }
                },
            )
        }
    }

    /** the room's song now */
    fun playing(): PartySong? = keeper?.song()

    /** where the room is in it: a jukebox somewhere else has no player here to ask */
    fun place(): RoomPlace? = keeper?.place()

    /** the room behind an invite, null when it's gone or it's a film's */
    suspend fun peek(id: String): ListeningParty? =
        (client?.get(id, null) as? RoomReply.Ok)?.data?.takeIf { it.itemType == "track" && it.status != "ended" }

    suspend fun list(): RoomReply<List<ListeningParty>> = client?.list() ?: RoomReply.Unreachable

    suspend fun join(id: String): Boolean = here { join(id) } ?: false

    /** null: it plays. else why not */
    suspend fun start(what: RoomStart): String? {
        if (client == null || keeper == null) return "The player isn't ready yet"
        return here { start(what) }
    }

    /** on the service's own time: the page it was asked from may close first */
    private suspend fun <T> here(does: suspend RoomKeeper.() -> T): T? {
        val k = keeper?.takeIf { client != null } ?: return null
        return scope?.async { k.does() }?.await()
    }

    fun tell(does: suspend RoomKeeper.() -> Unit) {
        val k = keeper ?: return
        scope?.launch { k.does() }
    }

    fun line(text: String) {
        lines.tryEmit(RoomLine(text))
    }
}
