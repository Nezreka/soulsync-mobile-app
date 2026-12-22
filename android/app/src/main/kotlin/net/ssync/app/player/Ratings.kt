package net.ssync.app.player

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.RateMeta
import net.ssync.player.StarMath
import net.ssync.player.TitleRating

/** a title the server rates: its kind and id, and what the app knows of it */
data class RateTarget(val kind: String, val id: String, val meta: RateMeta? = null) {
    val key: String get() = "$kind:$id"
}

/**
 * every screen's view of a title's stars, so the page, its reviews, a sheet
 * and the rate-it card all show the same thing. a change shows at once and
 * saves a beat later: a remote held on right sends one save, not eight, and
 * only the newest choice is kept whatever order the server answers in.
 * cleared on a profile switch.
 */
object RatingsHub {
    private val titles = mutableStateMapOf<String, TitleRating>()
    private val failed = mutableStateMapOf<String, Boolean>()

    /** false once the server showed it has no ratings routes: every rating ui stays out of the way */
    private var hasRoutes by mutableStateOf(true)

    /** (none at a friend's place: the stars kept here are your own titles') */
    val serverHasRatings: Boolean get() = hasRoutes && Visiting.place == null

    /** bumps after any save: reviews sections and lists read again */
    var version by mutableIntStateOf(0)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pending = mutableMapOf<String, Job>()
    private val loading = mutableSetOf<String>()
    private var appContext: Context? = null

    fun bind(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    fun get(t: RateTarget): TitleRating? = if (Visiting.place == null) titles[t.key] else null

    fun availability(t: RateTarget): net.ssync.player.RateAvailability = when {
        get(t) != null -> net.ssync.player.RateAvailability.READY
        !serverHasRatings || failed[t.key] == true -> net.ssync.player.RateAvailability.UNAVAILABLE
        else -> net.ssync.player.RateAvailability.LOADING
    }

    suspend fun load(api: PlayerApiClient, t: RateTarget, force: Boolean = false) {
        if (!serverHasRatings) return
        if (!force && titles.containsKey(t.key)) return
        if (!loading.add(t.key)) return
        try {
            when (val got = api.ratings.fetchRating(t.kind, t.id)) {
                is MusicApiResult.Success -> {
                    failed.remove(t.key)
                    // a save in flight wins over a read that started before it
                    if (pending[t.key]?.isActive != true) titles[t.key] = got.data.copy(rating = StarMath.snap(got.data.rating))
                }
                is MusicApiResult.Error -> {
                    if (got.message == net.ssync.player.RatingsApiClient.NOT_ON_SERVER) hasRoutes = false
                    failed[t.key] = true
                }
                MusicApiResult.DeviceRevoked -> Unit
            }
        } finally {
            loading.remove(t.key)
        }
    }

    /** your stars: drawn now, saved after [waitMs] unless another change comes first */
    fun rate(api: PlayerApiClient, t: RateTarget, stars: Double?, waitMs: Long = 450L, after: (() -> Unit)? = null) {
        val old = titles[t.key]
        if (old != null) titles[t.key] = old.copy(rating = stars)
        pending[t.key]?.cancel()
        pending[t.key] = scope.launch {
            delay(waitMs)
            when (val got = api.ratings.setRating(t.kind, t.id, stars, t.meta)) {
                is MusicApiResult.Success -> {
                    titles[t.key]?.let { titles[t.key] = it.copy(rating = StarMath.snap(got.data.rating), server = got.data.server) }
                    version++
                    after?.invoke()
                }
                is MusicApiResult.Error -> {
                    say(got.message.ifBlank { "That rating didn't save." })
                    pending.remove(t.key)
                    load(api, t, force = true)
                }
                MusicApiResult.DeviceRevoked -> Unit
            }
            pending.remove(t.key)
        }
    }

    /** a review saved, deleted or answered: the page reads its numbers again */
    fun changed(api: PlayerApiClient, t: RateTarget) {
        version++
        scope.launch { load(api, t, force = true) }
    }

    fun say(text: String) {
        val c = appContext ?: return
        Toast.makeText(c, text, Toast.LENGTH_SHORT).show()
    }

    fun forget() {
        pending.values.forEach { it.cancel() }
        pending.clear()
        titles.clear()
        failed.clear()
        hasRoutes = true
        RatePrompts.dismiss()
        RecentReviews.forget()
        net.ssync.player.EndRating.forget()
        version++
    }
}

/**
 * a review notification links to its title with ?review=<id>: the title's
 * reviews section takes the id, opens on it and lights it for a moment
 */
object ReviewJump {
    var reviewId by mutableStateOf<Int?>(null)
        private set

    fun request(id: Int?) {
        reviewId = id
    }

    /** the section that has the review takes it, once */
    fun take(id: Int): Boolean {
        if (reviewId != id) return false
        reviewId = null
        return true
    }

    /** "?review=12" in a notification's link */
    fun idIn(link: String?): Int? {
        val q = link?.substringBefore('#')?.substringAfter('?', "") ?: return null
        return q.split('&').firstNotNullOfOrNull { part ->
            if (part.substringBefore('=') == "review") part.substringAfter('=', "").toIntOrNull()?.takeIf { it > 0 } else null
        }
    }
}

/**
 * a rated title's page from its web link. the app opens a book from the
 * book itself, so a book's link lands on Audiobooks, which then opens it
 */
object TitleLinks {
    var audiobook by mutableStateOf<String?>(null)

    /** "/player/audiobooks/B00X" -> "B00X" */
    fun audiobookIn(link: String?): String? {
        val path = link?.substringBefore('#')?.substringBefore('?')?.trimEnd('/') ?: return null
        val at = path.indexOf("/player/audiobooks/")
        if (at < 0) return null
        return path.substring(at + "/player/audiobooks/".length).substringBefore('/')
            .let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            .takeIf { it.isNotBlank() }
    }

    /** remember what the link needs beyond its screen (a book, a review to open on) */
    fun note(link: String?) {
        audiobook = audiobookIn(link)
    }

    fun open(link: String?, onNavigate: (PlayerDestination) -> Unit) {
        note(link)
        NotificationRoutes.destinationFor(link)?.let(onNavigate)
    }
}

/**
 * a page's reviews sit far down a lazy list and aren't composed until they're
 * near, so a review link scrolls the list to the section first; the card
 * then takes the jump and lights itself
 */
@androidx.compose.runtime.Composable
internal fun JumpToReviews(listState: androidx.compose.foundation.lazy.LazyListState) {
    val want = ReviewJump.reviewId
    androidx.compose.runtime.LaunchedEffect(want) {
        if (want == null) return@LaunchedEffect
        delay(350)
        repeat(40) {
            if (ReviewJump.reviewId != want) return@LaunchedEffect
            val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull { (it.key as? String)?.contains("server-reviews") == true }
            if (hit != null) {
                listState.animateScrollToItem(hit.index)
                return@LaunchedEffect
            }
            if (!listState.canScrollForward) return@LaunchedEffect
            listState.scrollBy(listState.layoutInfo.viewportSize.height * 0.9f)
            delay(30)
        }
    }
}
