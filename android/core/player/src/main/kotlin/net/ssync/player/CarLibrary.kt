package net.ssync.player

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaConstants
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.ssync.network.CertPinningOkHttp
import net.ssync.network.VisitPaths
import net.ssync.player.car.CarAsk
import net.ssync.player.car.CarIcon
import net.ssync.player.car.CarBooks
import net.ssync.player.car.CarIds
import net.ssync.player.car.CarMenu
import net.ssync.player.car.CarPlace
import net.ssync.player.car.CarQueue
import net.ssync.player.car.CarRow
import net.ssync.player.car.CarSpoken
import net.ssync.player.car.KeptMenu
import net.ssync.player.car.KeptSongs
import net.ssync.player.car.NoAnswer
import net.ssync.storage.KeystoreServerVault

/**
 * what Android Auto (and any media browser) sees: the music side of the
 * library as tabs and lists, search, and a pick turned into its whole queue.
 * the menus themselves are in car/ (CarMenu, KeptMenu); this finds the
 * server and speaks media3.
 *
 * the server is reached the way the widgets reach it: the paired, pinned,
 * signed-in client, at the last address that worked, then the others. what's
 * downloaded needs none of it.
 */
internal class CarLibrary(
    private val context: Context,
    /** a place in a book the server doesn't know yet (PlaceBook) */
    private val unsent: suspend (type: String, id: String) -> CarPlace? = { _, _ -> null },
) {
    /** what to play, and where in it */
    class Pick(val items: List<MediaItem>, val start: Int, val startMs: Long = C.TIME_UNSET)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val files = KeptSongs(File(context.filesDir, KEPT_DIR))
    private val kept = KeptMenu(files)
    private val finding = Mutex()
    private var api: PlayerApiClient? = null
    private var menu: CarMenu? = null
    @Volatile private var foundAt = 0L
    @Volatile private var missedAt = 0L
    private val granted = HashSet<Uri>()

    fun release() = scope.cancel()

    /** another network: look for the server again */
    fun moved() {
        foundAt = 0L
        missedAt = 0L
    }

    /** the address is picked again every couple of minutes: a drive starts on
     * the home wifi and carries on over mobile data. a car opens its tabs all
     * at once, so one looks and the others wait for it */
    private suspend fun menu(): CarMenu? = finding.withLock {
        val now = System.currentTimeMillis()
        menu?.takeIf { now - foundAt < 120_000L }?.let { return it }
        if (now - missedAt < 5_000L) return null
        menu = null
        val record = runCatching { KeystoreServerVault(context).load() }.getOrNull() ?: return null
        val http = CertPinningOkHttp.createPinnedClient(
            expectedCertFingerprintSha256 = record.certFingerprintSha256,
            deviceTokenProvider = { record.deviceToken },
            connectTimeoutSeconds = 5,
            readTimeoutSeconds = 15,
        )
        // the app isn't open to have done it
        runCatching { provePublic(record) }
        val bases = (listOf(record.lastWorkingBaseUrl) + record.candidateAddresses.map { it.url })
            .map { it.trimEnd('/') }.filter { it.isNotBlank() }.distinct()
        for (base in bases) {
            val candidate = PlayerApiClient(baseUrl = base, pinnedAuthenticatedClient = http)
            if (candidate.fetchRecentAlbums(limit = 1) is MusicApiResult.Success) {
                api = candidate
                foundAt = System.currentTimeMillis()
                return CarMenu(candidate, scope, books = CarBooks(candidate, scope, unsent)).also { menu = it }
            }
        }
        missedAt = System.currentTimeMillis()
        null
    }

    /** asked twice, the second time wherever the server is now. null: no answer */
    private suspend fun <T> ask(work: suspend (CarMenu) -> T): T? {
        repeat(2) {
            val menu = menu() ?: return null
            try {
                return withContext(Dispatchers.IO) { work(menu) }
            } catch (_: NoAnswer) {
                finding.withLock { foundAt = 0L }
            }
        }
        return null
    }

    fun root(): MediaItem = item(CarRow(CarIds.ROOT, "SoulSync"))

    suspend fun children(parentId: String): List<MediaItem> = rows(parentId).map(::item)

    private suspend fun rows(parentId: String): List<CarRow> {
        CarIds.thing(parentId)?.takeIf { it.kind == CarIds.AGAIN }?.let {
            finding.withLock { missedAt = 0L }
            return rows(it.key)
        }
        // the tabs need no server: a car that starts in a garage has them at once
        if (parentId == CarIds.ROOT) {
            return listOf(
                CarRow(CarIds.LISTEN, "Listen", icon = CarIcon.LISTEN, cards = true),
                CarRow(CarIds.LIBRARY, "Library", icon = CarIcon.LIBRARY),
                CarRow(CarIds.PLAYLISTS, "Playlists", icon = CarIcon.PLAYLISTS),
                CarRow(CarIds.KEPT, "Downloads", icon = CarIcon.KEPT, cards = true),
            )
        }
        withContext(Dispatchers.IO) { kept.rows(parentId) }?.let { return it }
        ask { it.rows(parentId) }?.let { return it }
        val here = withContext(Dispatchers.IO) { if (kept.any()) kept.rows(CarIds.KEPT) else null }.orEmpty()
        return listOf(CarMenu.note(parentId, "Can't reach your SoulSync server", if (here.isEmpty()) "Try again" else "Try again, or play what's downloaded")) + here
    }

    suspend fun search(query: String): List<MediaItem> =
        (ask { it.search(query) } ?: withContext(Dispatchers.IO) { kept.search(query) }).map(::item)

    /** a picked row as what to play, and where to start */
    suspend fun resolve(mediaId: String): Pick? =
        (withContext(Dispatchers.IO) { kept.play(mediaId) } ?: orKept({ kept.instead(mediaId) }) { it.play(mediaId) })?.let { items(it) }

    /** what somebody asked for by voice */
    suspend fun asked(what: CarAsk): Pick? = orKept({ kept.asked(what) }) { it.asked(what) }?.let { items(it) }

    /** no server: the downloads, what was picked first if that's one of them */
    private suspend fun orKept(here: () -> CarQueue?, work: suspend (CarMenu) -> CarQueue?): CarQueue? {
        var answered = false
        val queue = ask { menu -> work(menu).also { answered = true } }
        return queue ?: if (answered) null else withContext(Dispatchers.IO) { here() }
    }

    /** how far somebody got in a book, on any device. null: nobody can say now */
    suspend fun place(type: String, id: String): CarPlace? =
        unsent(type, id) ?: withTimeoutOrNull(PLACE_MS) { ask { it.books.place(type, id) } }

    private suspend fun items(queue: CarQueue): Pick {
        queue.spoken.firstOrNull()?.let { first ->
            // a downloaded one knows how far this phone got, the server how far everybody did
            val start = (if (first.url.startsWith("/")) place(first.type, first.id) else null)?.startMs ?: first.startMs
            return Pick(withContext(Dispatchers.IO) { queue.spoken.map(::spoken) }, 0, start)
        }
        return songs(queue)
    }

    private fun spoken(s: CarSpoken): MediaItem {
        val here = files.spokenFile(s.type, s.id) ?: s.url.takeIf { it.startsWith("/") }?.let(::File)
        val url = here?.let { Uri.fromFile(it).toString() } ?: s.url
        val art = s.art?.let { if (it.startsWith("/")) Uri.fromFile(File(it)).toString() else it }
        val extras = Bundle().apply {
            putString(QueueMarks.TYPE, s.type)
            putString(QueueMarks.STREAM, url)
            putString(QueueMarks.ROW, QueueRows.next())
            art?.let { putString(QueueMarks.ART, it) }
        }
        val meta = MediaMetadata.Builder().setTitle(s.title).setArtist(s.by).setIsPlayable(true).setIsBrowsable(false)
            .setMediaType(if (s.type == "audiobook") MediaMetadata.MEDIA_TYPE_AUDIO_BOOK else MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .setDurationMs(s.lengthMs).setExtras(extras)
            .apply { art?.let { setArtworkUri(Uri.parse(it)) } }
            .build()
        return MediaItem.Builder().setMediaId(s.id).setUri(url).setCustomCacheKey(VisitPaths.itemKey(s.type, s.id, url)).setMediaMetadata(meta).build()
    }

    private suspend fun songs(queue: CarQueue): Pick {
        // a download plays from its file; the address is for its cover and its count
        val base = (api?.baseUrl ?: runCatching { KeystoreServerVault(context).load()?.lastWorkingBaseUrl }.getOrNull()).orEmpty().trimEnd('/')
        val spot = queue.spot?.let(QueueMarks::write)
        val items = queue.songs.mapIndexed { i, s ->
            songItem(base, s.id, s.title, s.artist, s.albumId, s.cover?.let { Uri.fromFile(File(it)).toString() }) {
                queue.playlist?.let { putInt(QueueMarks.PLAYLIST, it) }
                queue.mix?.let { putString(QueueMarks.MIX, it) }
                spot?.let { putString(QueueMarks.SHUFFLE, it) }
                if (queue.foundFrom != null && i >= queue.foundFrom) putString(QueueMarks.ADDED, QueueMarks.RADIO)
            }
        }
        return Pick(items, queue.start)
    }

    // ── a row as media3 has it ──

    private fun item(row: CarRow): MediaItem {
        val opens = !row.plays
        val extras = Bundle().apply {
            row.group?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) }
            row.done?.let { done ->
                putDouble(MediaConstants.EXTRAS_KEY_COMPLETION_PERCENTAGE, done.toDouble())
                putInt(
                    MediaConstants.EXTRAS_KEY_COMPLETION_STATUS,
                    when {
                        done >= 0.95f -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED
                        done > 0f -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED
                        else -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED
                    },
                )
            }
            putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM, look(row.card))
            if (opens) {
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, look(row.cards))
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, look(row.cards))
            }
        }
        return MediaItem.Builder().setMediaId(row.id).setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(row.title)
                // without this one media3 leaves the line under it out
                .setDisplayTitle(row.title)
                .setSubtitle(row.about)
                .setArtist(row.about.takeIf { row.plays })
                .setArtworkUri(row.art?.let(::picture) ?: row.icon?.let(::icon))
                .setIsPlayable(row.plays)
                .setIsBrowsable(opens)
                .setMediaType(
                    when {
                        opens -> MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                        row.id.startsWith("track:") -> MediaMetadata.MEDIA_TYPE_MUSIC
                        else -> MediaMetadata.MEDIA_TYPE_PLAYLIST
                    },
                )
                .setExtras(extras)
                .build(),
        ).build()
    }

    private fun look(card: Boolean) =
        if (card) MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM else MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM

    /** a cover the car may read. one album's is asked for by all its songs, and allowed once */
    private fun picture(art: String): Uri = ArtworkProvider.uri(context, art).also { uri ->
        if (synchronized(granted) { granted.add(uri) }) ArtworkProvider.grantToCar(context, uri)
    }

    private fun icon(icon: CarIcon): Uri {
        val id = when (icon) {
            CarIcon.LISTEN -> R.drawable.ic_car_listen
            CarIcon.LIBRARY -> R.drawable.ic_car_library
            CarIcon.PLAYLISTS -> R.drawable.ic_car_playlists
            CarIcon.KEPT -> R.drawable.ic_car_kept
            CarIcon.SHUFFLE -> R.drawable.ic_car_shuffle
            CarIcon.HEART -> R.drawable.ic_car_heart
            CarIcon.RADIO -> R.drawable.ic_car_radio
            CarIcon.ARTISTS -> R.drawable.ic_car_artists
            CarIcon.ALBUMS -> R.drawable.ic_car_albums
            CarIcon.NEW -> R.drawable.ic_car_new
            CarIcon.BOOKS -> R.drawable.ic_car_books
            CarIcon.PODCASTS -> R.drawable.ic_car_podcasts
        }
        return Uri.Builder().scheme("android.resource").authority(context.packageName)
            .appendPath("drawable").appendPath(context.resources.getResourceEntryName(id)).build()
    }

    companion object {
        /** where the app keeps its downloads (OfflineDownloads) */
        const val KEPT_DIR = "soulsync_offline"
        /** how long a tap on a downloaded book waits for the server's word */
        private const val PLACE_MS = 2_500L
    }
}
