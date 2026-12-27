package net.ssync.player.car

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import net.ssync.player.BookShelf
import net.ssync.player.MusicApiResult
import net.ssync.player.OwnedBook
import net.ssync.player.PlayerApiClient
import net.ssync.player.PodcastEpisode
import net.ssync.player.PodcastShelf
import net.ssync.player.PodcastSub
import net.ssync.player.ProgressRow
import net.ssync.player.ResumeRules
import net.ssync.player.car.CarIds.How

/** a book or an episode as it plays. [startMs]: where it goes on */
internal data class CarSpoken(
    val type: String,
    val id: String,
    val title: String,
    val by: String?,
    val art: String?,
    val url: String,
    val startMs: Long = 0L,
    val lengthMs: Long? = null,
)

/** how far somebody got */
internal data class CarPlace(val positionMs: Long, val finished: Boolean) {
    /** where it goes on: from the top once it's finished, and when it hardly began */
    val startMs: Long get() = ResumeRules.resumePointMs(positionMs, finished)
}

private val ProgressRow.begun: Boolean get() = ResumeRules.resumePointMs(positionSeconds, finished) > 0

private fun <T> MusicApiResult<T>.data(): T? = (this as? MusicApiResult.Success)?.data
private fun <T> MusicApiResult<T>.need(): T = data() ?: throw NoAnswer()

/** audiobooks and podcasts: what's begun, what's on the shelf, the shows you follow */
internal class CarBooks(
    private val api: PlayerApiClient,
    private val scope: CoroutineScope,
    /** a place the server doesn't know yet (PlaceBook) */
    private val unsent: suspend (type: String, id: String) -> CarPlace? = { _, _ -> null },
    private val nowSec: () -> Long = { System.currentTimeMillis() / 1000 },
) {
    // ── the lists ──

    /** begun and not finished, the last one first. null: the server didn't say */
    suspend fun begun(group: String): List<CarRow>? = api.fetchListening(limit = 20).data()?.filter { it.begun }?.take(8)?.map { row ->
        val book = row.itemType == "audiobook"
        CarRow(
            if (book) "book:${row.itemId}" else CarIds.episode(null, row.itemId),
            row.meta?.title ?: if (book) "Audiobook" else "Episode",
            line(row.meta?.subtitle, BookShelf.timeLeft(row.positionSeconds, row.durationSeconds)),
            picture(row.meta?.artwork ?: if (book) coverOf(row.itemId) else null),
            plays = true, group = group, card = true, done = row.progressFraction,
        )
    }

    suspend fun anyBooks(): Boolean = api.fetchAudiobooks().data().orEmpty().isNotEmpty()
    suspend fun anyShows(): Boolean = api.fetchPodcastSubs().data().orEmpty().isNotEmpty()

    suspend fun books(): List<CarRow> {
        val places = scope.async { api.fetchListening().data().orEmpty() }
        val all = api.fetchAudiobooks().need()
        val begun = BookShelf.listening(all, places.await().filter { it.begun })
        val rows = begun.map { it.book.row("Go on listening", it.left, it.fraction) }
        val new = if (all.size > FEW) BookShelf.recentlyAdded(all).take(10).map { it.row("Recently added") } else emptyList()
        return rows + new + all.sortedBy { CarSearch.plain(it.title) }.take(CarMenu.MOST_ROWS).map { it.row("All books") }
    }

    suspend fun shows(): List<CarRow> = api.fetchPodcastSubs().need().take(CarMenu.MOST_ROWS).map { it.row() }

    suspend fun episodes(show: Int): List<CarRow> {
        val at = shelf(show) ?: return emptyList()
        val next = at.next()?.let {
            CarRow(CarIds.play(How.PLAY, "podcast:$show"), if (at.place(it) != null) "Go on" else "Play the newest", it.title, icon = CarIcon.LISTEN, plays = true)
        }
        return listOfNotNull(next.takeIf { at.episodes.size > 1 }) + at.episodes.take(MOST_EPISODES).map { ep ->
            val key = PodcastShelf.episodeKey(ep)
            val place = at.place(ep)
            val length = ep.durationSeconds?.let { BookShelf.runtime(it / 60) }
            CarRow(
                CarIds.episode(show, key), ep.title,
                line(
                    PodcastShelf.age(PodcastShelf.pubEpoch(ep.pubDate), nowSec()),
                    if (key in at.played) "Played" else place?.let { BookShelf.timeLeft(it.positionSeconds, it.durationSeconds) } ?: length,
                ),
                picture(ep.artworkUrl ?: at.sub.artworkUrl), plays = true,
                done = if (key in at.played) 1f else place?.progressFraction,
            )
        }
    }

    // ── what plays ──

    suspend fun play(what: CarIds.Thing): CarQueue? = when (what.kind) {
        "book" -> api.fetchAudiobooks().need().firstOrNull { it.asin == what.key }?.let { CarQueue(spoken = listOf(it.spoken(start("audiobook", it.asin)))) }
        "podcast" -> what.number?.let { shelf(it) }?.let { at -> at.next()?.let { at.from(it) } }
        "episode" -> {
            val (show, key) = CarIds.episode(what)
            (if (show != null) shelf(show) else find(key))?.let { at -> at.episodes.firstOrNull { PodcastShelf.episodeKey(it) == key }?.let { at.from(it) } }
        }
        else -> null
    }

    /** what this phone couldn't tell yet is newer than what the server knows. null: nobody knows */
    suspend fun place(type: String, id: String): CarPlace? =
        unsent(type, id) ?: api.fetchProgress(type, id).data()?.let { (seconds, finished) -> CarPlace((seconds * 1000).toLong(), finished) }

    private suspend fun start(type: String, id: String): Long = place(type, id)?.startMs ?: 0L

    /** a show with what was heard of it */
    private class Shelf(val sub: PodcastSub, val episodes: List<PodcastEpisode>, val places: Map<String, ProgressRow>, val played: Set<String>) {
        fun place(ep: PodcastEpisode): ProgressRow? = places[PodcastShelf.episodeKey(ep)]?.takeIf { it.begun }
        private fun heard(ep: PodcastEpisode) = PodcastShelf.episodeKey(ep) in played

        /** as the app's own Play: the one that's begun, else the newest not heard, else the newest */
        fun next(): PodcastEpisode? = episodes.firstOrNull { place(it) != null } ?: episodes.firstOrNull { !heard(it) } ?: episodes.firstOrNull()

        /** after it the ones that came out later, not heard yet: a show goes on by itself on a long drive */
        fun after(ep: PodcastEpisode): List<PodcastEpisode> {
            val out = PodcastShelf.pubEpoch(ep.pubDate) ?: return emptyList()
            return episodes.mapNotNull { e -> PodcastShelf.pubEpoch(e.pubDate)?.let { it to e } }
                .filter { (at, e) -> at > out && !heard(e) && place(e) == null }.sortedBy { it.first }.map { it.second }.take(20)
        }
    }

    private suspend fun shelf(show: Int): Shelf? = api.fetchPodcastSubs().need().firstOrNull { it.id == show }?.let { shelf(it) }

    private suspend fun shelf(sub: PodcastSub): Shelf {
        val places = scope.async { api.fetchListening().data().orEmpty() }
        val played = scope.async { api.fetchWatchedIds("podcast_episode").data().orEmpty() }
        val show = api.fetchPodcastShow(sub.feedUrl).need()
        return Shelf(sub, show.episodes.filter { !it.enclosureUrl.isNullOrBlank() }, places.await().filter { it.itemType == "podcast_episode" }.associateBy { it.itemId }, played.await())
    }

    private suspend fun Shelf.from(ep: PodcastEpisode): CarQueue {
        val first = ep.spoken(sub, start("podcast_episode", PodcastShelf.episodeKey(ep)))
        return CarQueue(spoken = listOf(first) + after(ep).map { it.spoken(sub, 0L) })
    }

    /** the show an episode is from: its place only knows the show's name. that one first, then all of them */
    private suspend fun find(key: String): Shelf? {
        val name = scope.async { api.fetchListening().data()?.firstOrNull { it.itemId == key }?.meta?.subtitle }
        val subs = api.fetchPodcastSubs().need()
        suspend fun PodcastSub.has(): Shelf? = runCatching { shelf(this) }.getOrNull()?.takeIf { s -> s.episodes.any { PodcastShelf.episodeKey(it) == key } }
        val likely = name.await()?.let { n -> subs.firstOrNull { it.title == n } }
        likely?.has()?.let { return it }
        val few = Semaphore(4)
        return subs.filter { it != likely }.map { scope.async { few.withPermit { it.has() } } }.awaitAll().firstNotNullOfOrNull { it }
    }

    // ── search, typed or said ──

    suspend fun named(query: String): List<CarRow> {
        val q = CarSearch.plain(query)
        if (q.length < 2) return emptyList()
        val shows = scope.async { api.fetchPodcastSubs().data().orEmpty() }
        val books = api.fetchAudiobooks().data().orEmpty()
        return books.filter { q in CarSearch.plain("${it.title} ${it.author.orEmpty()}") }.take(5).map { it.row("Audiobooks") } +
            shows.await().filter { q in CarSearch.plain(it.title) }.take(5).map { it.row("Podcasts") }
    }

    /** a book or a show said by its name. [sure]: they said which of the two, so a part of the name will do */
    data class Said(val id: String, val sure: Boolean)

    suspend fun said(query: String): Said? {
        val (words, kind) = kind(CarSearch.plain(query))
        if (words.isEmpty()) return null
        val shows = scope.async { if (kind == "book") emptyList() else api.fetchPodcastSubs().data().orEmpty() }
        val books = if (kind == "podcast") emptyList() else api.fetchAudiobooks().data().orEmpty()
        // "project hail mary by andy weir", and nobody says "a novel"
        fun OwnedBook.names() = listOf(title, title.substringBefore(':')).map(CarSearch::plain).flatMap { listOf(it, "$it by ${CarSearch.plain(author)}") }
        fun book(fits: (String) -> Boolean) = books.firstOrNull { b -> b.names().any(fits) }?.let { "book:${it.asin}" }
        fun show(all: List<PodcastSub>, fits: (String) -> Boolean) = all.firstOrNull { fits(CarSearch.plain(it.title)) }?.let { CarIds.play(How.PLAY, "podcast:${it.id}") }
        val followed = shows.await()
        val whole = book { it == words } ?: show(followed) { it == words }
        if (whole != null) return Said(whole, kind != null)
        if (kind == null) return null
        return (book { " $words " in " $it " } ?: show(followed) { " $words " in " $it " })?.let { Said(it, true) }
    }

    private fun kind(said: String): Pair<String, String?> {
        for ((word, kind) in listOf("audiobook" to "book", "audio book" to "book", "podcast" to "podcast", "book" to "book")) {
            if (said.startsWith("$word ")) return CarSearch.plain(said.removePrefix("$word ")) to kind
            if (said.endsWith(" $word")) return said.removeSuffix(" $word") to kind
        }
        return said to null
    }

    // ── the pieces ──

    private fun OwnedBook.row(group: String, left: String? = null, done: Float? = null) =
        CarRow("book:$asin", title, line(author, left), picture(coverUrl ?: coverOf(asin)), plays = true, group = group, card = true, done = done)

    private fun PodcastSub.row(group: String? = null) = CarRow("podcast:$id", title, author, picture(artworkUrl), group = group, card = true)

    private fun OwnedBook.spoken(startMs: Long) = CarSpoken(
        "audiobook", asin, title, author, api.artwork.resolve(coverUrl ?: coverOf(asin)), api.streamUrl("audiobook", asin), startMs,
        runtimeMinutes?.takeIf { it > 0 }?.let { it * 60_000L },
    )

    private fun PodcastEpisode.spoken(sub: PodcastSub, startMs: Long) = CarSpoken(
        "podcast_episode", PodcastShelf.episodeKey(this), title, sub.title, api.artwork.resolve(artworkUrl ?: sub.artworkUrl),
        api.podcastAudioUrl(enclosureUrl!!), startMs, durationSeconds?.takeIf { it > 0 }?.let { it * 1000L },
    )

    private fun coverOf(asin: String) = "/api/audiobooks/library/$asin/cover"
    private fun picture(url: String?): String? = url?.takeIf { it.isNotBlank() }?.let { "cover/$it" }
    private fun line(vararg parts: String?): String? = parts.filterNot { it.isNullOrBlank() }.joinToString(" · ").ifEmpty { null }

    companion object {
        const val MOST_EPISODES = 100
        /** a shelf that fits on the screen needs no second order */
        const val FEW = 20
    }
}
