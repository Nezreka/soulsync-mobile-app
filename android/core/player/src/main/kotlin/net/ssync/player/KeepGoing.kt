package net.ssync.player

import okhttp3.HttpUrl.Companion.toHttpUrl

/** the names a queued song's media item carries in its extras: the app writes
 *  them, the playback service reads them and marks the songs it adds itself */
object QueueMarks {
    const val TYPE = "itemType"
    const val PARENT = "parentId"
    const val ART = "artworkUrl"
    const val PLAYLIST = "playlistId"
    /** the daily mix or discover playlist it was started from */
    const val MIX = "mixKey"
    /** where a song the service added streams from: a controller may not see the uri */
    const val STREAM = "streamUrl"
    /** how it got into the queue on its own: [RADIO], [SIMILAR] or [DJ] */
    const val ADDED = "added"
    /** what the DJ was set to, and which way it picked this one ("bridge", "twin" ...): "Surprise me" takes all of them */
    const val DJ_MODE = "djMode"
    const val DJ_WAY = "djWay"
    /** a music channel or a watch party: its queue is someone else's to fill */
    const val CLOSED = "closed"
    const val SHUFFLE = "shuffle"
    /** its row in the queue (QueueRows): the same song queued twice has two */
    const val ROW = "row"
    /** "Play next": it goes right after whatever plays when it gets there */
    const val NEXT = "next"
    /** its number in a listening party: everyone's queue, and nothing blends into it (together/) */
    const val ROOM = "room"

    const val RADIO = "radio"
    const val SIMILAR = "similar"
    const val DJ = "dj"

    /** a shuffle's place as one line, for the extras */
    fun write(spot: ShuffleSpot): String = "http://x/".toHttpUrl().newBuilder().apply {
        addQueryParameter("seed", spot.seed)
        spot.after?.let { addQueryParameter("after", it) }
        spot.view.forEach { (k, v) -> addQueryParameter("v.$k", v) }
    }.build().encodedQuery.orEmpty()

    fun readShuffle(line: String?): ShuffleSpot? {
        if (line.isNullOrBlank()) return null
        val url = runCatching { "http://x/?$line".toHttpUrl() }.getOrNull() ?: return null
        return ShuffleSpot(
            view = url.queryParameterNames.filter { it.startsWith("v.") }.associate { it.removePrefix("v.") to url.queryParameter(it).orEmpty() },
            seed = url.queryParameter("seed") ?: return null,
            after = url.queryParameter("after"),
        )
    }
}

/**
 * when the music goes on by itself, and with what. a radio never ends, a
 * shuffle over the whole library asks for its next songs, and any other queue
 * of songs goes on with songs like the last ones when the profile wants that.
 * pure: the service hands it the queue (MusicKeeper), so it's tested here.
 */
object KeepGoing {
    /** songs left after the one playing when it's time to ask */
    const val AHEAD = 2
    /** the last songs heard, which the next ones sound like */
    const val SEEDS = 5
    /** songs a queue is topped up with at a time, so it follows what's heard */
    const val MORE = 10
    /** a new round of a shuffle doesn't start with the songs just played */
    const val APART = 20
    /** played songs an endless shuffle keeps in the queue */
    const val PLAYED = 50

    data class Song(
        val id: String,
        val type: String,
        val added: String? = null,
        val shuffle: ShuffleSpot? = null,
        /** a music channel, a watch party, a friend's song: never topped up */
        val closed: Boolean = false,
        /** when it was queued: a bigger number is later. reordering the queue doesn't change it */
        val queued: Long = 0L,
    ) {
        /** its number in this library; a song that isn't in it has none */
        val number: Int? get() = if (type == "track") id.toIntOrNull() else null

        /** what came after it was cleared: the shuffle or the radio it's from is over */
        fun leftOver(): Song = copy(shuffle = null, added = added.takeUnless { it == QueueMarks.RADIO })
    }

    sealed interface Ask {
        data class Like(val from: Int, val recent: List<Int>, val exclude: List<Int>, val added: String) : Ask
        data class Shuffle(val spot: ShuffleSpot) : Ask
    }

    /**
     * [queue] as it is, [played] the one playing and those before it, newest
     * first, [ahead] what's after it in the order it will play. null: nothing
     * to do now
     */
    fun ask(queue: List<Song>, played: List<Song>, ahead: List<Song>, repeating: Boolean, wanted: Boolean): Ask? {
        val now = played.firstOrNull() ?: return null
        if (now.type != "track" || now.closed || ahead.size > AHEAD) return null
        // the last to say so decides: a radio started inside a shuffle takes over
        queue.filter { it.shuffle != null || it.added == QueueMarks.RADIO }
            .reduceOrNull { a, b -> if (b.queued >= a.queued) b else a }?.shuffle?.let { return Ask.Shuffle(it) }
        val radio = (ahead + now).any { it.added == QueueMarks.RADIO }
        if (!wanted && !radio) return null
        if (repeating || ahead.any { it.type != "track" }) return null
        val heard = played.mapNotNull { it.number }.distinct().take(SEEDS)
        val from = heard.firstOrNull() ?: return null
        return Ask.Like(
            from = from,
            recent = heard,
            exclude = queue.mapNotNull { it.number }.takeLast(MusicNextClient.MOST_EXCLUDED),
            added = if (radio) QueueMarks.RADIO else QueueMarks.SIMILAR,
        )
    }

    /** the songs of an answer that aren't in the queue yet, as many as it's topped up with */
    fun fresh(queue: List<Song>, more: List<ArtistTopTrack>): List<ArtistTopTrack> {
        val there = queue.mapTo(HashSet()) { it.id }
        return more.filter { it.id.toString() !in there }.distinctBy { it.id }.take(MORE)
    }

    /** a shuffle's next songs, the ones that just played last */
    fun apart(queue: List<Song>, more: List<LibSong>): List<LibSong> {
        val justNow = queue.takeLast(APART).mapTo(HashSet()) { it.id }
        val (again, other) = more.partition { it.id.toString() in justNow }
        return other + again
    }

    /** how many of the songs before [at] a long shuffle lets go */
    fun toTrim(at: Int): Int = (at - PLAYED).coerceAtLeast(0)
}
