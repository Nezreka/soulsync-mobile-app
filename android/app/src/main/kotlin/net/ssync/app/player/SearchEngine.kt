package net.ssync.app.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.player.LibAlbum
import net.ssync.player.LibArtist
import net.ssync.player.LibSong
import net.ssync.player.MusicPlaylist
import net.ssync.player.OwnedBook
import net.ssync.player.PodcastSub
import net.ssync.player.SearchRank
import net.ssync.player.VideoCatalog
import net.ssync.player.VideoPlaylistSummary

/** typing settles this long before a search goes out; enter searches at once */
internal const val SEARCH_DEBOUNCE_MS = 280L

/**
 * one search at a time. typing waits for a pause ([type]); enter goes now
 * ([submit]). a new search cancels the one before, and anything an older
 * search still hands back (its http call can finish after the cancel) is
 * dropped by its number, so a slow "ma" never lands over "matrix".
 */
internal class SearchRunner<R>(
    private val scope: CoroutineScope,
    private val debounceMs: Long = SEARCH_DEBOUNCE_MS,
    /** the search; [emit] may be called more than once (local rows first, music after) */
    private val search: suspend (query: String, emit: (R) -> Unit) -> Unit,
    private val onResult: (R) -> Unit,
    private val onBusy: (Boolean) -> Unit = {},
) {
    private var job: Job? = null
    private var seq = 0L

    /** searches that went out (for tests and the numbers) */
    var started = 0
        private set

    fun type(query: String) = start(query, debounceMs)

    fun submit(query: String) = start(query, 0L)

    /** the field was emptied: nothing runs, nothing lands */
    fun clear() {
        seq++
        job?.cancel()
        job = null
        onBusy(false)
    }

    private fun start(query: String, wait: Long) {
        val mine = ++seq
        job?.cancel()
        onBusy(true)
        job = scope.launch {
            if (wait > 0) delay(wait)
            started++
            search(query) { r -> if (mine == seq) onResult(r) }
            if (mine == seq) onBusy(false)
        }
    }
}

/** what search looks through on the device (the music library is asked on the server) */
internal data class SearchSources(
    val catalog: VideoCatalog,
    val liveChannels: List<HomeLiveHighlight>,
    val videoPlaylists: List<VideoPlaylistSummary>,
    val musicPlaylists: List<MusicPlaylist>,
    val podcasts: List<PodcastSub>,
    val books: List<OwnedBook>,
)

/** one search's results, whole: the screen only ever shows a finished set */
internal data class SearchResults(
    val query: String = "",
    val channelHits: List<HomeLiveHighlight> = emptyList(),
    val videoPlaylistHits: List<VideoPlaylistSummary> = emptyList(),
    val musicPlaylistHits: List<MusicPlaylist> = emptyList(),
    val movieHits: List<net.ssync.player.CatalogMovie> = emptyList(),
    val showHits: List<net.ssync.player.CatalogShow> = emptyList(),
    val ytHits: List<net.ssync.player.CatalogYoutube> = emptyList(),
    val podcastHits: List<PodcastSub> = emptyList(),
    val bookHits: List<OwnedBook> = emptyList(),
    val artists: List<LibArtist> = emptyList(),
    val albums: List<LibAlbum> = emptyList(),
    val songs: List<LibSong> = emptyList(),
    /** the music library's answer is still on its way */
    val musicPending: Boolean = false,
    /** movies and shows the library doesn't have (tmdb): always the last results */
    val missing: List<net.ssync.player.ExtraTitle> = emptyList(),
    val missingPending: Boolean = false,
)

/** the device-side rows, best match first; plain work, run off the main thread */
internal object LocalSearch {
    fun run(query: String, s: SearchSources): SearchResults {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return SearchResults()
        val tokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        fun matches(vararg fields: String?): Boolean {
            if (tokens.isEmpty()) return false
            val combined = fields.filterNotNull().joinToString(" ").lowercase()
            return tokens.all { combined.contains(it) }
        }
        return SearchResults(
            query = q,
            channelHits = SearchRank.rank(s.liveChannels.filter {
                matches(it.channelName, "ch ${it.channelNumber}", it.channelNumber.toString(), it.programTitle)
            }, q) { it.channelName }.take(24),
            videoPlaylistHits = SearchRank.rank(s.videoPlaylists.filter {
                matches(it.name, it.description, "video playlist")
            }, q) { it.name }.take(16),
            musicPlaylistHits = SearchRank.rank(s.musicPlaylists.filter {
                matches(it.name, "music playlist")
            }, q) { it.name }.take(16),
            // a film in two libraries (Movies and 4K Movies) is one result
            movieHits = SearchRank.rank(s.catalog.movies.filter {
                matches(it.title, it.studio, it.year?.toString(), it.genres.joinToString(" "))
            }, q) { it.title }.distinctBy { it.tmdbId ?: -it.id }.take(24),
            showHits = SearchRank.rank(s.catalog.shows.filter {
                matches(it.title, it.network, it.year?.toString(), it.genres.joinToString(" "))
            }, q) { it.title }.distinctBy { it.tmdbId ?: -it.id }.take(24),
            ytHits = SearchRank.rank(s.catalog.youtube.filter {
                matches(it.title, it.channelTitle)
            }, q) { it.title }.take(20),
            podcastHits = SearchRank.rank(s.podcasts.filter { matches(it.title, it.author) }, q) { it.title }.take(12),
            bookHits = SearchRank.rank(s.books.filter { matches(it.title, it.author) }, q) { it.title }.take(12),
        )
    }
}
