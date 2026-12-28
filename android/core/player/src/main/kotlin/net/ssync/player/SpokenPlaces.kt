package net.ssync.player

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import net.ssync.network.VisitPaths
import net.ssync.storage.PairedServerRecord
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** where somebody is in a book or an episode */
internal data class SpokenPlace(
    val type: String,
    val id: String,
    val positionMs: Long,
    val durationMs: Long,
    val finished: Boolean,
    val meta: ProgressMeta? = null,
) {
    fun event(at: String) = OfflineSyncEvent(if (finished) "watched" else "progress", type, id, positionMs / 1000.0, durationMs / 1000.0, at)
}

/**
 * the place in a book or a podcast. the app's screens save it while they're
 * there. closed, or in a car that never opened the app, hours of a book went
 * by and the next time it was back where the screen was closed.
 */
object SpokenPlaces {
    val TYPES = setOf("audiobook", "podcast_episode")
    private const val APP_LOOKS_EVERY_MS = 5_000L
    @Volatile private var appAt = Long.MIN_VALUE / 2

    /** the app's screens follow the player at this moment, and save the place themselves */
    fun appLooks(now: Long = SystemClock.elapsedRealtime()) {
        appAt = now
    }

    /**
     * the app keeps the place of a download itself too, and wants to hear of a
     * book that went on without it. [missed]: from before the app was there
     */
    fun listen(context: android.content.Context, to: (OfflineSyncEvent) -> Unit) = listen(PlaceBooks.of(context).missed, to)

    internal fun listen(missed: PlaceBook, to: ((OfflineSyncEvent) -> Unit)?) {
        ear = to ?: return
        val was = missed.all()
        was.forEach(to)
        missed.sent(was)
    }

    @Volatile private var ear: ((OfflineSyncEvent) -> Unit)? = null

    internal fun heard(event: OfflineSyncEvent, missed: PlaceBook) = ear?.invoke(event) ?: missed.put(event)

    internal fun appIsThere(now: Long) = now - appAt < APP_LOOKS_EVERY_MS

    /** heard to the end, the credits aside */
    internal fun finished(positionMs: Long, durationMs: Long) = durationMs > 0 && positionMs >= durationMs * 0.95
}

/** when the place is saved: now and then while it plays, and once as it stops */
internal class PlaceClock {
    private var at = 0L
    private var was = false

    fun due(playing: Boolean, now: Long): Boolean {
        if (playing && !was) at = now
        val due = if (playing) now - at >= EVERY_MS else was
        if (due) at = now
        was = playing
        return due
    }

    companion object {
        const val EVERY_MS = 15_000L
    }
}

/** the places the server doesn't have yet: the newest of each book */
internal class PlaceBook(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val shape = ListSerializer(OfflineSyncEvent.serializer())
    private var known: List<OfflineSyncEvent>? = null

    @Synchronized
    fun all(): List<OfflineSyncEvent> = known ?: (
        runCatching { if (file.isFile) json.decodeFromString(shape, file.readText()) else null }.getOrNull().orEmpty()
        ).also { known = it }

    fun of(type: String, id: String): OfflineSyncEvent? = all().firstOrNull { it.itemType == type && it.itemId == id }

    fun put(event: OfflineSyncEvent) = keep(all().filterNot { it.itemType == event.itemType && it.itemId == event.itemId } + event)

    fun sent(events: Collection<OfflineSyncEvent>) = keep(all() - events.toSet())

    @Synchronized
    private fun keep(events: List<OfflineSyncEvent>) {
        if (events == known) return
        known = events
        runCatching {
            if (events.isEmpty()) return@runCatching file.delete()
            file.parentFile?.mkdirs()
            val new = File("${file.path}.new")
            new.writeText(json.encodeToString(shape, events))
            Files.move(new.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }

}

/** one for each profile: what this one listened to is never told as another's */
internal class PlaceBooks(private val dir: File) {
    private val open = HashMap<String, PlaceBook>()

    @Synchronized
    fun of(profile: String): PlaceBook = open.getOrPut(profile) { PlaceBook(File(dir, "${profile.filter { it.isLetterOrDigit() }.ifEmpty { "0" }}.json")) }

    /** heard while the app wasn't there (SpokenPlaces.listen). no profile is called that */
    val missed: PlaceBook get() = of("missed")

    /** nothing is paired any more */
    @Synchronized
    fun clear() {
        open.clear()
        dir.deleteRecursively()
    }

    companion object {
        private const val DIR = "spoken_places"
        @Volatile private var mine: PlaceBooks? = null

        fun of(context: android.content.Context): PlaceBooks =
            mine ?: synchronized(this) { mine ?: PlaceBooks(File(context.filesDir, DIR)).also { mine = it } }
    }
}

/** tells the server, over the player's own signed-in client. true: it's settled, a no is an answer too */
internal class PlaceClient(private val http: Call.Factory) {
    private val json = Json { encodeDefaults = true }

    fun save(base: String, place: SpokenPlace): Boolean = send(
        "$base/api/player/progress", "PUT",
        json.encodeToString(
            PlaybackProgressRequest.serializer(),
            PlaybackProgressRequest(place.type, place.id, place.positionMs / 1000.0, (place.durationMs / 1000.0).takeIf { it > 0 }, place.finished, place.meta),
        ),
    )

    /** with the time of each: the server keeps what it has when that's newer */
    fun sync(base: String, events: List<OfflineSyncEvent>): Boolean = send(
        "$base/api/player/offline/sync", "POST",
        """{"device_id":"android-player","events":${json.encodeToString(ListSerializer(OfflineSyncEvent.serializer()), events)}}""",
    )

    private fun send(url: String, how: String, body: String): Boolean = try {
        http.newCall(Request.Builder().url(url).method(how, body.toRequestBody(JSON)).build()).execute().use { it.code < 500 && it.code !in TRY_LATER }
    } catch (_: IOException) {
        false
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        /** signed out for the moment, or too much at once */
        val TRY_LATER = setOf(401, 408, 429)
    }
}

/** saves the place while nobody else does */
internal class PlaceKeeper(
    private val player: Player,
    private val scope: CoroutineScope,
    private val client: PlaceClient,
    private val books: PlaceBooks,
    private val server: suspend () -> PairedServerRecord?,
) : Player.Listener {
    private val clock = PlaceClock()
    /** of the one that's on. once it's over the player only knows the next one's */
    private var length = 0L

    fun follow() = scope.launch {
        flush()
        while (isActive) {
            delay(1_000)
            val item = player.currentMediaItem?.takeIf { it.isSpoken() }
            if (item != null) player.duration.takeIf { it > 0 }?.let { length = it }
            val due = clock.due(item != null && player.isPlaying, SystemClock.elapsedRealtime())
            if (item != null && due && !appIsThere()) tell(item, player.currentPosition)
        }
    }

    /** the connection is back, or somebody just started: what the server doesn't know yet */
    fun flush() = scope.launch(Dispatchers.IO) {
        val record = record() ?: return@launch
        val book = books.of(record.profileId)
        val waiting = book.all()
        if (waiting.isNotEmpty() && client.sync(record.lastWorkingBaseUrl.trimEnd('/'), waiting)) book.sent(waiting)
    }

    private suspend fun record() = runCatching { server() }.getOrNull()

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        val left = oldPosition.mediaItem ?: return
        val now = newPosition.mediaItem
        if (!left.isSpoken() || (now != null && MusicQueue.rowOf(now) == MusicQueue.rowOf(left))) return
        // the app only looks at the one that's on: the end of the one before is told here
        val ended = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION
        if (ended || !appIsThere()) tell(left, oldPosition.positionMs, ended)
        length = 0L
    }

    private fun appIsThere() = SpokenPlaces.appIsThere(SystemClock.elapsedRealtime())

    private fun tell(item: MediaItem, positionMs: Long, ended: Boolean = false) {
        val at = positionMs.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        val extras = item.mediaMetadata.extras
        val type = extras?.getString(QueueMarks.TYPE) ?: return
        val url = item.localConfiguration?.uri?.toString().orEmpty()
        val length = length
        val art = extras.getString(QueueMarks.ART)
        val title = item.mediaMetadata.title?.toString()
        val by = item.mediaMetadata.artist?.toString()
        scope.launch(Dispatchers.IO) {
            val record = record() ?: return@launch
            val home = record.lastWorkingBaseUrl.trimEnd('/')
            val friend = VisitPaths.friendId(url)
            val place = SpokenPlace(
                type, item.mediaId, at, length, ended || SpokenPlaces.finished(at, length),
                ProgressMeta(title = title, subtitle = by, artwork = shown(art, home), href = if (type == "audiobook") "/player/audiobooks/${item.mediaId}" else "/player/podcasts"),
            )
            // a friend's is kept by nobody here
            if (friend != null) return@launch client.save(VisitPaths.base(home, friend), place).let {}
            val event = place.event(java.time.Instant.now().toString())
            SpokenPlaces.heard(event, books.missed)
            val book = books.of(record.profileId)
            val before = book.all()
            if (!client.save(home, place)) return@launch book.put(event)
            book.of(type, place.id)?.takeIf { it in before }?.let { book.sent(listOf(it)) }
            // it answers again: the others too
            if (book.all().isNotEmpty()) flush()
        }
    }

    companion object {
        /** a picture every device can show: from the server's root, or a store's */
        internal fun shown(art: String?, home: String?): String? = when {
            art == null -> null
            home != null && art.startsWith("$home/") -> art.removePrefix(home)
            "/api/" in art && !art.startsWith("file:") -> art.substring(art.indexOf("/api/"))
            art.startsWith("https://") -> art
            else -> null
        }
    }
}

internal fun MediaItem.isSpoken(): Boolean = mediaMetadata.extras?.getString(QueueMarks.TYPE) in SpokenPlaces.TYPES
