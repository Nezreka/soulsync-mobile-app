package net.ssync.player

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.ssync.network.VisitPaths

/** the sizes a song can be streamed in: kbps, 0 is the song as it is */
object SongSize {
    const val ORIGINAL = 0
    /** this device's choice, on a free network and on a metered one (mobile data) */
    const val PREF_FREE = "song_kbps_wifi"
    const val PREF_METERED = "song_kbps_mobile"
    /** the ones the server makes, as the app wrote them down. empty: an older server, or it can't */
    const val PREF_MADE = "song_kbps_made"

    fun made(prefs: SharedPreferences): List<Int> =
        prefs.getString(PREF_MADE, null).orEmpty().split(',').mapNotNull { it.toIntOrNull() }.sortedDescending()

    /** what the network there is now asks for. null: there's none */
    fun wanted(context: Context, prefs: SharedPreferences): Int? {
        val net = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return ORIGINAL
        if (net.activeNetwork == null) return null
        return prefs.getInt(if (net.isActiveNetworkMetered) PREF_METERED else PREF_FREE, ORIGINAL)
    }
}

/**
 * Which size each song is loaded in. One song is one size from its first byte to
 * its last, whatever happens to the network meanwhile: the player keeps parts of
 * a file, and half of one and half of another is noise.
 *
 * A copy that's all here already is played, when it's as good as what's wanted or
 * better: it costs nothing. [made]: the sizes the server has. [wanted]: null when
 * there's no network, then the best one that's here.
 *
 * Asked on the loading threads. [keep] is the main thread's, so the lock is
 * never held while the disk is asked: a slow one is written to for seconds when
 * songs are fetched ahead, and the whole app stood still on a song change.
 */
class SongSizes(
    private val made: () -> List<Int>,
    private val wanted: () -> Int?,
    /** all of it is on this device, under this name */
    private val whole: (key: String) -> Boolean,
) {
    /** what the player opened, by the song's own name in the cache */
    private val opened = HashMap<String, Int>()

    /** [plays]: the player opens it. else it's only fetched ahead, and can still become another */
    fun pick(url: String, key: String, plays: Boolean): Int {
        of(key)?.let { return it }
        // a friend's server has its own idea of what goes over the line
        if (!STREAM.containsMatchIn(url) || VisitPaths.friendId(url) != null) return SongSize.ORIGINAL
        val want = wanted()
        val all = listOf(SongSize.ORIGINAL) + made()
        val here = all.firstOrNull { whole(named(key, it)) }
        val size = when {
            here != null && (want == null || rank(here) >= rank(want)) -> here
            want != null && want in all -> want
            else -> SongSize.ORIGINAL
        }
        return if (plays) open(key, size) else size
    }

    /** both decks can ask for one song at once: the first answer is the song's */
    @Synchronized
    private fun open(key: String, size: Int): Int {
        opened[key]?.let { return it }
        opened[key] = size
        tell()
        return size
    }

    /** the song that plays and the ones beside it: any other is free to be another size next time */
    @Synchronized
    fun keep(keys: Set<String>) {
        if (opened.keys.retainAll(keys)) tell()
    }

    /** what a song that's open is played in. null: it isn't */
    @Synchronized
    fun of(key: String): Int? = opened[key]

    private fun tell() {
        _open.value = opened.toMap()
    }

    private fun rank(size: Int) = if (size == SongSize.ORIGINAL) Int.MAX_VALUE else size

    companion object {
        private val STREAM = Regex("""^https?://.*/api/player/stream/track/\d+(\?|$)""")

        private val _open = MutableStateFlow<Map<String, Int>>(emptyMap())

        /** the size of every song the player has open, for a screen that says how good it sounds */
        val open: StateFlow<Map<String, Int>> = _open

        fun named(key: String, size: Int) = if (size == SongSize.ORIGINAL) key else "$key@$size"
    }
}

/** [spec] as the picked size: another address, and another name in the cache */
@OptIn(UnstableApi::class)
internal fun SongSizes.applied(spec: DataSpec, plays: Boolean): DataSpec {
    val url = spec.uri.toString()
    val key = spec.key ?: url
    val size = pick(url, key, plays)
    if (size == SongSize.ORIGINAL) return spec
    val at = Uri.parse(url).buildUpon().appendQueryParameter("kbps", "$size").build()
    return spec.buildUpon().setUri(at).setKey(SongSizes.named(key, size)).build()
}

@OptIn(UnstableApi::class)
internal fun Cache.hasWhole(key: String): Boolean {
    val length = ContentMetadata.getContentLength(getContentMetadata(key))
    return length > 0 && isCached(key, 0, length)
}
