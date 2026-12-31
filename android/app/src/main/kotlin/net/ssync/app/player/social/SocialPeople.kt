package net.ssync.app.player.social

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.social.OwnPage
import net.ssync.player.social.SavedPage
import net.ssync.player.social.SocialOverview

/**
 * your friends as the server last told, for every page that shows them. one a
 * server and profile: another one starts empty
 */
@Stable
internal class SocialPeople(private val api: PlayerApiClient, private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) {
    var data by mutableStateOf<SocialOverview?>(null)
        private set
    var failed by mutableStateOf(false)
        private set

    /** your own page with changes that aren't saved. it's still there when you come back to it */
    var draft by mutableStateOf<OwnPage?>(null)

    /** what the server kept is what's shown at once, not the page of before until the list is read again */
    suspend fun save(page: OwnPage): Reply<SavedPage> = api.social.save(page).also { r ->
        if (r is Reply.Ok) {
            r.data.profile?.let { data = data?.copy(profile = it) }
            draft = null
        }
    }
    suspend fun newCode(): Reply<Unit> = api.social.newCode()

    /** the button that's waiting for its answer */
    var busy by mutableStateOf<String?>(null)
        private set

    suspend fun load() {
        when (val r = api.social.overview()) {
            is Reply.Ok -> {
                data = r.data
                failed = false
                asks.intValue = r.data.incoming.size
            }
            // what was there stays there
            else -> failed = data == null
        }
    }

    suspend fun answer(id: String, how: String): Reply<Unit> = api.social.answer(id, how)
    suspend fun takeBack(id: String): Reply<Unit> = api.social.takeBack(id)
    suspend fun ask(handle: String): Reply<Unit> = api.social.ask(handle)
    suspend fun askByCode(code: String): Reply<Unit> = api.social.askByCode(code)
    suspend fun unfriend(handle: String): Reply<Unit> = api.social.unfriend(handle)

    fun blocks(handle: String, context: Context, after: () -> Unit = {}) =
        change("safety", context, "@$handle is blocked. You can undo it under Friends.", { api.social.block(handle) }, after)

    /** your page, gone for good. [told] hears first, while the page still stands there */
    fun deletePage(told: (Reply<Unit>) -> Unit) {
        if (busy != null) return
        busy = DELETING
        scope.launch {
            try {
                val r = api.social.deletePage()
                told(r)
                if (r is Reply.Ok) {
                    draft = null
                    data = data?.copy(profile = null, friends = emptyList(), incoming = emptyList(), outgoing = emptyList(), blocked = emptyList())
                    asks.intValue = 0
                    Talks.deleted()
                    load()
                }
            } finally {
                busy = null
            }
        }
    }

    /** one thing at a time: the list is read again before the button lets go */
    fun change(button: String, context: Context, done: String? = null, call: suspend () -> Reply<*>, after: () -> Unit = {}) {
        if (busy != null) return
        busy = button
        val app = context.applicationContext
        scope.launch {
            try {
                val r = call()
                if (r is Reply.Ok) {
                    done?.let { app.says(it) }
                    after()
                    load()
                } else app.says(r.why())
            } finally {
                busy = null
            }
        }
    }

    companion object {
        private var last: Pair<PlayerApiClient, SocialPeople>? = null

        fun of(api: PlayerApiClient): SocialPeople =
            last?.takeIf { it.first === api }?.second ?: SocialPeople(api).also { last = api to it }

        /** requests waiting for an answer, for the sidebar */
        val asks = mutableIntStateOf(0)

        /** what [busy] says while your page is being deleted */
        const val DELETING = "delete page"

        /** how often what they play is asked for again while you look */
        const val AGAIN_MS = 45_000L
    }
}

/** the server's own words when it said no */
internal fun Reply<*>.why(): String = when (this) {
    is Reply.Refused -> error.takeIf { it.contains(' ') }?.replaceFirstChar { it.uppercase() }?.let { if (it.last().isLetterOrDigit()) "$it." else it }
        ?: "That didn't work. Try again in a moment."
    else -> "Your server didn't answer. Try again in a moment."
}

/** hands your code to a chat, a mail, whatever they pick */
internal fun Context.sendCode(code: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Add me on SoulSync: $code")
    runCatching { startActivity(Intent.createChooser(send, "Share your friend code")) }
}

internal fun Context.says(words: String) = Toast.makeText(applicationContext, words, Toast.LENGTH_SHORT).show()

/** asked for when a page opens, and again while it's there */
@Composable
internal fun rememberSocialPeople(api: PlayerApiClient, again: Boolean = true): SocialPeople {
    val people = remember(api) { SocialPeople.of(api) }
    LaunchedEffect(people, again) {
        do {
            people.load()
            delay(SocialPeople.AGAIN_MS)
        } while (again)
    }
    return people
}

@Composable
internal fun rememberSays(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) { { words -> context.says(words) } }
}
