package net.ssync.app.player

import org.json.JSONArray
import org.json.JSONObject
import net.ssync.player.CatalogMovie
import net.ssync.player.CatalogShow

/**
 * plex's smart filters for the movie and show libraries: what you've seen,
 * content rating, length, score, decade, studio or network, any sort either
 * way round, and a filter saved by name to come back to (plex's smart
 * collections, kept on this device).
 *
 * all of it works on the catalog the app already holds (year, runtime,
 * content rating, score, genres, studio / network, the profile's watch
 * place), so it costs no server call and answers as fast as you tap.
 */
enum class WatchState(val label: String) {
    ALL("Any"),
    UNWATCHED("Unwatched"),
    IN_PROGRESS("In progress"),
    WATCHED("Watched"),
}

enum class LengthBand(val label: String, val minMinutes: Int, val maxMinutes: Int) {
    ANY("Any length", 0, Int.MAX_VALUE),
    SHORT("Under 90 min", 0, 90),
    FEATURE("90 min to 2 hours", 90, 120),
    LONG("Over 2 hours", 120, Int.MAX_VALUE),
}

enum class LibrarySortKey(val label: String, val newestFirstLabel: String, val oldestFirstLabel: String) {
    ADDED("Date added", "Newest first", "Oldest first"),
    TITLE("Title", "Z to A", "A to Z"),
    YEAR("Release year", "Newest first", "Oldest first"),
    RATING("Rating", "Highest first", "Lowest first"),
    RUNTIME("Length", "Longest first", "Shortest first"),
    RANDOM("Random", "Shuffled", "Shuffled"),
    ;

    /** the way round a sort starts: newest, highest and longest first; titles A to Z */
    val defaultDescending: Boolean get() = this != TITLE
}

data class SmartFilter(
    val watch: WatchState = WatchState.ALL,
    val contentRatings: Set<String> = emptySet(),
    val length: LengthBand = LengthBand.ANY,
    /** at least this score out of 10; null is any */
    val minRating: Double? = null,
    val studios: Set<String> = emptySet(),
    val genres: Set<String> = emptySet(),
    /** 1990 for the 1990s */
    val decades: Set<Int> = emptySet(),
    val sort: LibrarySortKey = LibrarySortKey.ADDED,
    val descending: Boolean = true,
    /** random's order: the same until the user shuffles again */
    val seed: Long = 0L,
) {
    /** how many filters are on (sorting isn't a filter) */
    val activeCount: Int get() =
        (if (watch != WatchState.ALL) 1 else 0) + contentRatings.size + (if (length != LengthBand.ANY) 1 else 0) +
            (if (minRating != null) 1 else 0) + studios.size + genres.size + decades.size

    val isDefault: Boolean get() = activeCount == 0 && sort == LibrarySortKey.ADDED && descending

    /** "Unwatched · Comedy · 1980s · 7+": what a saved filter's pill and the chips say */
    fun summary(): String = buildList {
        if (watch != WatchState.ALL) add(watch.label)
        addAll(genres.sorted())
        addAll(decades.sorted().map { "${it}s" })
        addAll(contentRatings.sorted())
        if (length != LengthBand.ANY) add(length.label)
        minRating?.let { add("${fmtScore(it)}+") }
        addAll(studios.sorted())
    }.joinToString(" · ").ifBlank { "Everything" }
}

private fun fmtScore(v: Double): String = if (v == v.toInt().toDouble()) v.toInt().toString() else v.toString()

/** what a filter looks at in one title */
data class LibraryFacts(
    val title: String,
    val year: Int?,
    val runtimeMinutes: Int?,
    val contentRating: String?,
    val rating: Double?,
    val genres: List<String>,
    val studio: String?,
    val addedAt: String?,
    /** null: the catalog doesn't say (a show), so watch filters let it through */
    val watched: Boolean?,
    val inProgress: Boolean?,
    val stableId: Int,
)

object SmartFilters {
    /** "the matrix" sorts under m, like plex and every library */
    fun sortTitle(title: String): String {
        val t = title.trim().lowercase()
        for (p in listOf("the ", "a ", "an ")) if (t.startsWith(p) && t.length > p.length) return t.removePrefix(p)
        return t
    }

    fun decadeOf(year: Int?): Int? = year?.takeIf { it > 0 }?.let { (it / 10) * 10 }

    fun matches(f: LibraryFacts, q: SmartFilter): Boolean {
        when (q.watch) {
            WatchState.ALL -> Unit
            WatchState.UNWATCHED -> if (f.watched == true || f.inProgress == true) return false
            WatchState.IN_PROGRESS -> if (f.inProgress == false) return false
            WatchState.WATCHED -> if (f.watched == false) return false
        }
        if (q.contentRatings.isNotEmpty() && q.contentRatings.none { it.equals(f.contentRating, ignoreCase = true) }) return false
        if (q.length != LengthBand.ANY) {
            val m = f.runtimeMinutes ?: return false
            if (m < q.length.minMinutes || m >= q.length.maxMinutes) return false
        }
        q.minRating?.let { min -> if ((f.rating ?: 0.0) < min) return false }
        if (q.studios.isNotEmpty() && q.studios.none { it.equals(f.studio, ignoreCase = true) }) return false
        if (q.genres.isNotEmpty() && q.genres.none { g -> f.genres.any { it.equals(g, ignoreCase = true) } }) return false
        if (q.decades.isNotEmpty() && decadeOf(f.year) !in q.decades) return false
        return true
    }

    fun <T> apply(items: List<T>, q: SmartFilter, facts: (T) -> LibraryFacts): List<T> {
        val kept = items.map { it to facts(it) }.filter { matches(it.second, q) }
        val sorted = when (q.sort) {
            // missing values always sink to the end, whichever way round
            LibrarySortKey.ADDED -> kept.sortedWith(nullsLastBy(q.descending) { it.second.addedAt?.takeIf { s -> s.isNotBlank() } })
            LibrarySortKey.TITLE -> kept.sortedWith(
                if (q.descending) compareByDescending { sortTitle(it.second.title) } else compareBy { sortTitle(it.second.title) },
            )
            LibrarySortKey.YEAR -> kept.sortedWith(nullsLastBy(q.descending) { it.second.year?.takeIf { y -> y > 0 } })
            LibrarySortKey.RATING -> kept.sortedWith(nullsLastBy(q.descending) { it.second.rating?.takeIf { r -> r > 0 } })
            LibrarySortKey.RUNTIME -> kept.sortedWith(nullsLastBy(q.descending) { it.second.runtimeMinutes?.takeIf { r -> r > 0 } })
            LibrarySortKey.RANDOM -> kept.sortedBy { mix(it.second.stableId.toLong() xor q.seed) }
        }
        return sorted.map { it.first }
    }

    private fun <P, K : Comparable<K>> nullsLastBy(descending: Boolean, key: (P) -> K?): Comparator<P> =
        Comparator { a, b ->
            val ka = key(a)
            val kb = key(b)
            when {
                ka == null && kb == null -> 0
                ka == null -> 1
                kb == null -> -1
                descending -> kb.compareTo(ka)
                else -> ka.compareTo(kb)
            }
        }

    /** a stable shuffle: the same seed, the same order (splitmix64) */
    private fun mix(x: Long): Long {
        var z = x + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    fun movieFacts(m: CatalogMovie): LibraryFacts {
        val inProgress = !m.watched && m.positionSeconds > 0.0
        return LibraryFacts(
            title = m.title, year = m.year, runtimeMinutes = m.runtimeSeconds?.takeIf { it > 0 }?.let { it / 60 },
            contentRating = m.contentRating, rating = m.rating, genres = m.genres, studio = m.studio,
            addedAt = m.addedAt, watched = m.watched, inProgress = inProgress, stableId = m.id,
        )
    }

    fun showFacts(s: CatalogShow): LibraryFacts = LibraryFacts(
        title = s.title, year = s.year, runtimeMinutes = null, contentRating = s.contentRating, rating = s.rating,
        genres = s.genres, studio = s.network, addedAt = s.addedAt, watched = null, inProgress = null, stableId = s.id,
    )

    /** the values worth offering, most common first (a content rating, a studio nobody has isn't a choice) */
    fun <T> options(items: List<T>, pick: (T) -> String?): List<String> =
        items.mapNotNull { pick(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key }
}

/** a filter the user named and kept: plex's smart collection, on this device */
data class SavedSmartFilter(val name: String, val filter: SmartFilter)

/** saved filters, per library page ("movies", "shows", "movies:lib:4"), in the app's own prefs */
object SmartFilterStore {
    private const val PREFS = "soulsync_smart_filters"

    fun load(context: android.content.Context, page: String): List<SavedSmartFilter> = runCatching {
        val raw = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getString(page, null)
        if (raw.isNullOrBlank()) emptyList() else decode(raw)
    }.getOrDefault(emptyList())

    fun save(context: android.content.Context, page: String, list: List<SavedSmartFilter>) {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putString(page, encode(list)).apply()
    }

    fun encode(list: List<SavedSmartFilter>): String = JSONArray().apply {
        list.forEach { s ->
            val f = s.filter
            put(
                JSONObject()
                    .put("name", s.name)
                    .put("watch", f.watch.name)
                    .put("content_ratings", JSONArray(f.contentRatings.sorted()))
                    .put("length", f.length.name)
                    .put("min_rating", f.minRating ?: JSONObject.NULL)
                    .put("studios", JSONArray(f.studios.sorted()))
                    .put("genres", JSONArray(f.genres.sorted()))
                    .put("decades", JSONArray(f.decades.sorted()))
                    .put("sort", f.sort.name)
                    .put("descending", f.descending),
            )
        }
    }.toString()

    /** a saved filter an older or newer build wrote: unknown values fall back, never crash */
    fun decode(raw: String): List<SavedSmartFilter> {
        val arr = JSONArray(raw)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            fun strings(key: String): Set<String> = o.optJSONArray(key)?.let { a ->
                (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
            }.orEmpty()
            SavedSmartFilter(
                name,
                SmartFilter(
                    watch = WatchState.entries.firstOrNull { it.name == o.optString("watch") } ?: WatchState.ALL,
                    contentRatings = strings("content_ratings"),
                    length = LengthBand.entries.firstOrNull { it.name == o.optString("length") } ?: LengthBand.ANY,
                    minRating = if (o.isNull("min_rating")) null else o.optDouble("min_rating").takeIf { !it.isNaN() },
                    studios = strings("studios"),
                    genres = strings("genres"),
                    decades = strings("decades").mapNotNull { it.toIntOrNull() }.toSet(),
                    sort = LibrarySortKey.entries.firstOrNull { it.name == o.optString("sort") } ?: LibrarySortKey.ADDED,
                    descending = o.optBoolean("descending", true),
                ),
            )
        }
    }

    /** a new one, or the one with the same name replaced; newest first */
    fun upsert(list: List<SavedSmartFilter>, item: SavedSmartFilter): List<SavedSmartFilter> =
        listOf(item) + list.filterNot { it.name.equals(item.name, ignoreCase = true) }
}
