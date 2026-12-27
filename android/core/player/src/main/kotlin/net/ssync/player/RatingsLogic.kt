package net.ssync.player

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * the sums behind the stars, kept apart from the ui so they're tested: where
 * a touch lands as half stars, what a key press does, the words under the
 * chart, what a profile may do (always the server's `can`, never ours).
 */
object StarMath {

    /** the half stars, as the server's distribution keys them */
    val HALVES: List<String> = listOf("0.5", "1", "1.5", "2", "2.5", "3", "3.5", "4", "4.5", "5")

    /** where on the row a finger is, as half stars (0.5 to 5) */
    fun pointToStars(x: Float, width: Float): Double {
        if (width <= 0f) return 0.5
        val half = ceil((x.coerceIn(0f, width) / width) * 10f).toInt()
        return half.coerceIn(1, 10) / 2.0
    }

    /** how full star [i] (0 to 4) is for [value]: 0, 0.5 or 1 */
    fun fill(value: Double?, i: Int): Double = ((value ?: 0.0) - i).coerceIn(0.0, 1.0)

    /** a tap on the rating you already gave takes it back */
    fun tap(current: Double?, picked: Double): Double? = if (current != null && current == picked) null else picked

    /**
     * a d-pad press on a focused star row. right adds a half star (stops at 5),
     * left takes one off and clears below a half. null means the key isn't
     * ours: left on an empty row moves on, so focus can always get out
     */
    fun key(current: Double?, right: Boolean): KeyResult {
        val now = current ?: 0.0
        return if (right) {
            KeyResult(consumed = true, value = (now + 0.5).coerceAtMost(5.0))
        } else {
            if (now <= 0.0) KeyResult(consumed = false, value = null)
            else KeyResult(consumed = true, value = if (now <= 0.5) null else now - 0.5)
        }
    }

    data class KeyResult(val consumed: Boolean, val value: Double?)

    /** keep a server value on the half-star grid (a music app's 3 stays 3, 4.26 reads 4.5) */
    fun snap(v: Double?): Double? {
        if (v == null || v <= 0.0) return null
        return (v * 2).roundToInt().coerceIn(1, 10) / 2.0
    }

    /** a button's word for your rating: 4.5 -> "★ 4½", 4 -> "★ 4", nothing yet -> "Rate" */
    fun buttonLabel(stars: Double?): String {
        if (stars == null || stars <= 0.0) return "Rate"
        val whole = floor(stars).toInt()
        return "★ ${if (whole > 0) whole.toString() else ""}${if (stars % 1.0 != 0.0) "½" else ""}"
    }

    /** 4.5 -> "4.5", 4 -> "4" */
    fun text(stars: Double?): String {
        if (stars == null || stars <= 0.0) return ""
        return if (stars % 1.0 == 0.0) stars.toInt().toString() else String.format(java.util.Locale.US, "%.1f", stars)
    }

    /** for screen readers: "4.5 stars", "1 star", "Not rated" */
    fun label(stars: Double?): String {
        if (stars == null || stars <= 0.0) return "Not rated"
        return "${text(stars)} star${if (stars == 1.0) "" else "s"}"
    }

    /** "½★", "4★", "4½★" */
    fun halfStars(key: String): String {
        val v = key.toDoubleOrNull() ?: 0.0
        val whole = floor(v).toInt()
        return "${if (whole > 0) whole.toString() else ""}${if (v % 1.0 != 0.0) "½" else ""}★"
    }

    /** "12 people gave 4★" */
    fun gaveWords(n: Int, key: String): String {
        val who = when (n) {
            0 -> "Nobody"
            1 -> "1 person"
            else -> "$n people"
        }
        return "$who gave ${halfStars(key)}"
    }

    fun counts(distribution: Map<String, Int>): List<Int> = HALVES.map { distribution[it] ?: 0 }

    /** each half star's bar as a share of the biggest one, 0 to 100 (0: nobody) */
    fun barHeights(distribution: Map<String, Int>): List<Int> {
        val c = counts(distribution)
        val most = c.maxOrNull() ?: 0
        return c.map { if (most > 0) ((it.toDouble() / most) * 100).roundToInt() else 0 }
    }

    /**
     * what the chart says before you pick a bar: the one rating, the most
     * common one, or (a tie) where they range. never a "most" that isn't
     */
    fun restingWords(counts: List<Int>): String {
        val total = counts.sum()
        if (total <= 0) return ""
        val most = counts.max()
        val tops = counts.indices.filter { counts[it] == most }
        if (total == 1) return gaveWords(1, HALVES[tops.first()])
        if (tops.size == 1) return "Most gave ${halfStars(HALVES[tops.first()])}"
        val used = counts.indices.filter { counts[it] > 0 }
        return "From ${halfStars(HALVES[used.first()])} to ${halfStars(HALVES[used.last()])}"
    }

    /** the chart's caption: the picked bar's words, else the resting ones */
    fun caption(distribution: Map<String, Int>, picked: Int?): String =
        if (picked != null && picked in HALVES.indices) gaveWords(distribution[HALVES[picked]] ?: 0, HALVES[picked])
        else restingWords(counts(distribution))

    /** "4.3" from an average, "" when nobody rated it */
    fun average(score: ServerScore?): String {
        val a = score?.average ?: return ""
        if (score.count <= 0) return ""
        return String.format(java.util.Locale.US, "%.1f", a)
    }

    /** "1 person on this server rated it" */
    fun whoRated(count: Int): String = "$count ${if (count == 1) "person" else "people"} on this server rated it"

    fun ratingsCount(count: Int): String = "$count ${if (count == 1) "rating" else "ratings"}"
}

/**
 * what a profile may do with ratings and reviews, read only from the
 * server's `can` (a guest, a kid, an admin are the server's call). a review
 * of someone else's is helped, reacted to and replied to only when it's shared
 */
data class ReviewPowers(
    val showStars: Boolean,
    val canWrite: Boolean,
    val canWriteWords: Boolean,
    val canModerate: Boolean,
) {
    /** helpful on someone else's review (never your own) */
    fun helpful(r: Review, social: Boolean): Boolean = canWrite && social && !r.mine

    /** reactions and replies: shared reviews only, and only for people who take part */
    fun react(r: Review, social: Boolean): Boolean = canWrite && social && r.shared

    fun reply(r: Review, social: Boolean): Boolean = canWriteWords && social && r.shared

    fun edit(r: Review): Boolean = r.mine && canWrite

    /** your own, or an admin's take down of someone's shared one */
    fun remove(r: Review): Boolean = (r.mine && canWrite) || (!r.mine && canModerate && r.shared)

    companion object {
        fun from(can: RateCan?): ReviewPowers {
            val c = can ?: RateCan()
            return ReviewPowers(
                showStars = c.rate,
                canWrite = c.review,
                canWriteWords = c.review && c.words,
                canModerate = c.moderate,
            )
        }

        /** the guest with nothing to read gets no section at all */
        fun showSection(page: ReviewsPage): Boolean {
            val empty = page.reviews.isEmpty() && page.mine == null && page.server.count <= 0
            return !(empty && !page.can.review)
        }
    }
}

/**
 * a song ended: was that its album, listened through? the last of the
 * album's songs in the queue, three or more of them and together (a song or
 * two put in between is fine), and most (70%) played to their end here, not
 * skipped. the album's id, or null
 */
object AlbumListen {
    data class Song(val id: String, val albumId: String?)

    fun finished(heard: Set<String>, ended: Song, queue: List<Song>): String? {
        val album = ended.albumId ?: return null
        val songs = queue.filter { it.albumId == album }
        if (songs.size < 3 || songs.last().id != ended.id) return null
        // spread over a playlist or a shuffle they are no album
        if (queue.indexOfLast { it.albumId == album } - queue.indexOfFirst { it.albumId == album } + 1 > songs.size + 2) return null
        val got = songs.count { it.id in heard }
        return if (got >= ceil(songs.size * 0.7).toInt()) album else null
    }
}

/** where a rated title opens, for the ones the app can't name from the id alone */
object RateLinks {
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** a youtube video has no page of its own: its channel, on that video. no channel, no link */
    fun youtubeHref(videoId: String, channelId: String?): String? {
        if (videoId.isBlank() || channelId.isNullOrBlank()) return null
        return "/player/youtube/${enc(channelId)}?video=${enc(videoId)}"
    }

    /** what the app sends when it rates something: a youtube video carries its channel and page */
    fun meta(kind: String, id: String, title: String?, subtitle: String?, artwork: String?, parentId: String?): RateMeta {
        val yt = kind == "youtube"
        return RateMeta(
            title = title?.takeIf { it.isNotBlank() },
            subtitle = subtitle?.takeIf { it.isNotBlank() },
            artwork = artwork?.takeIf { it.isNotBlank() },
            href = if (yt) youtubeHref(id, parentId) else null,
            parentId = if (yt) parentId?.takeIf { it.isNotBlank() } else null,
        )
    }

    /** a Your ratings row's page: the server's link, else a youtube row's channel on that video */
    fun hrefFor(row: MyRating): String? {
        if (row.itemType == "youtube") {
            val href = row.href
            // an old bare /player/youtube goes nowhere useful: build it from the channel
            if (href != null && href.startsWith("/player/youtube/")) return href
            return youtubeHref(row.itemId, row.parentId) ?: href
        }
        return row.href
    }
}

/** where a title's stars stand: still asking, here, or the server has no ratings at all */
enum class RateAvailability { LOADING, READY, UNAVAILABLE }

/**
 * what a star row may do and what it says under it. the row only takes keys
 * (and only invites them) once the server answered and said this profile
 * rates: a row that says "◀ ▶ to rate" and ignores the keys was the shield bug
 */
data class StarRowState(val enabled: Boolean, val hint: String) {
    companion object {
        fun of(availability: RateAvailability, rating: TitleRating?, isTv: Boolean): StarRowState {
            val v = rating?.rating
            return when {
                availability == RateAvailability.UNAVAILABLE -> StarRowState(false, RatingsApiClient.NOT_ON_SERVER)
                rating == null -> StarRowState(false, "Loading…")
                !rating.can.rate -> StarRowState(false, "This profile can't rate.")
                v != null -> StarRowState(true, "${StarMath.text(v)} stars")
                isTv -> StarRowState(true, "◀ ▶ to rate")
                else -> StarRowState(true, "Tap a star")
            }
        }
    }
}
