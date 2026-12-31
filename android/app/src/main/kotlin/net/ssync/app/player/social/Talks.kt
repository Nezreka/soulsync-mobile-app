package net.ssync.app.player.social

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.social.ChatMessage
import net.ssync.player.social.Conversation
import net.ssync.player.social.Conversations
import net.ssync.player.social.OutState
import net.ssync.player.social.Person
import net.ssync.player.social.Standing
import net.ssync.player.social.daysAgo
import net.ssync.player.social.together

/**
 * what you and your friends wrote, as your server last told. one a server and
 * profile, in memory only: nothing of it is ever put on the device
 */
@Stable
internal class Talks(private val api: PlayerApiClient, private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) {
    var all by mutableStateOf<Conversations?>(null)
        private set

    /** why the list can't be shown. null: it can, or nobody asked yet */
    var problem by mutableStateOf<String?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    private val open = HashMap<String, Talk>()

    fun with(handle: String): Talk = open.getOrPut(handle) { Talk(handle, api, scope) { scope.launch { load() } } }

    suspend fun load() {
        when (val r = api.social.conversations()) {
            is Reply.Ok -> {
                all = r.data
                problem = null
                tell(r.data)
            }
            is Reply.Refused -> if (all == null) problem = if (r.code == 404) OLDER_SERVER else r.why()
            else -> if (all == null) problem = r.why()
        }
    }

    private fun tell(now: Conversations) {
        unread.intValue = now.unread
        if (now.standing.writes != on.value) {
            on.value = now.standing.writes
            if (on.value) asked.intValue += 1
        }
    }

    fun save(context: Context, on: Boolean? = null, receipts: Boolean? = null, newKey: Boolean = false, done: String? = null) {
        if (saving) return
        saving = true
        val app = context.applicationContext
        scope.launch {
            try {
                when (val r = api.social.messageSettings(on, receipts, newKey)) {
                    is Reply.Ok -> {
                        put(r.data)
                        done?.let { app.says(it) }
                        load()
                    }
                    else -> app.says(r.why())
                }
            } finally {
                saving = false
            }
        }
    }

    private fun put(now: Standing) {
        all = all?.with(now)
    }

    companion object {
        const val OLDER_SERVER = "Your server doesn't have messages yet. They come with its next update."

        /** how often the list is asked for while you look at it */
        const val LIST_MS = 10_000L
        const val TALK_MS = 4_000L
        const val BADGE_MS = 30_000L

        private var last: Pair<PlayerApiClient, Talks>? = null

        fun of(api: PlayerApiClient): Talks = last?.takeIf { it.first === api }?.second ?: Talks(api).also { last = api to it }

        /** messages nobody read yet, for the sidebar */
        val unread = mutableIntStateOf(0)

        /** you can write: messages are on for you, and the server has them */
        val on = mutableStateOf(false)

        /** messages were just turned on, so the badge starts asking */
        private val asked = mutableIntStateOf(0)
        val askedAgain: Int get() = asked.intValue

        /** another server or profile: nothing until it says so itself */
        fun forget() {
            unread.intValue = 0
            on.value = false
        }

        /** your page is deleted, and what was written with it: nothing of it stays in memory */
        fun deleted() {
            last = null
            forget()
        }
    }
}

/** one friend, and what you wrote to each other */
@Stable
internal class Talk(val handle: String, private val api: PlayerApiClient, private val scope: CoroutineScope, private val listIsOld: () -> Unit) {
    var said by mutableStateOf<Conversation?>(null)
        private set

    /** oldest first, with what's still on its way at the end */
    var messages by mutableStateOf<List<ChatMessage>>(emptyList())
        private set
    var more by mutableStateOf(false)
        private set

    /** why it can't be shown */
    var problem by mutableStateOf<String?>(null)
        private set

    /** the page before this one is on its way, or didn't come */
    var turning by mutableStateOf(false)
        private set
    var stuck by mutableStateOf(false)
        private set

    /** what stands in the box, also when you looked at somebody else */
    var draft by mutableStateOf("")

    /** the first one that was unread when it was opened */
    var newFrom by mutableStateOf<Long?>(null)
        private set
    private var looked = false
    private var kept: List<ChatMessage> = emptyList()
    private var going: List<ChatMessage> = emptyList()

    /** one that nobody answered for: the same words go again under the same name, so it never arrives twice */
    private var unsure: ChatMessage? = null
    private var asked = false

    private fun put(vararg lists: List<ChatMessage>) {
        kept = together(kept, *lists)
        show()
    }

    private fun show() {
        val next = kept + going.filter { g -> kept.none { it.id == g.id } }
        if (next != messages) messages = next
    }

    /** somebody opens it: what's unread now is what's new */
    fun opened() {
        looked = false
        newFrom = null
    }

    suspend fun load() {
        when (val r = api.social.conversation(handle)) {
            is Reply.Ok -> {
                if (!looked) newFrom = r.data.messages.firstOrNull { it.unread }?.n
                looked = true
                if (!asked) {
                    more = r.data.more
                    asked = true
                }
                said = r.data
                problem = null
                put(r.data.messages)
            }
            is Reply.Refused -> if (said == null) problem = if (r.code == 404) "@$handle isn't one of your friends." else r.why()
            else -> if (said == null) problem = r.why()
        }
    }

    /** the page before the first one here */
    fun older() {
        val first = kept.firstOrNull()?.n ?: return
        if (turning || !more) return
        turning = true
        scope.launch {
            try {
                val r = api.social.conversation(handle, first)
                stuck = r !is Reply.Ok
                if (r is Reply.Ok) {
                    more = r.data.more
                    put(r.data.messages)
                }
            } finally {
                turning = false
            }
        }
    }

    /** it stands there at once. what the server didn't take comes back into the box */
    fun send(context: Context) {
        val text = draft.trim()
        if (text.isEmpty()) return
        draft = ""
        val app = context.applicationContext
        val one = unsure?.takeIf { it.text == text }
            ?: ChatMessage(UUID.randomUUID().toString(), Long.MAX_VALUE, mine = true, text = text, at = System.currentTimeMillis() / 1000.0, state = OutState.WAITING.name)
        unsure = null
        going = going + one
        show()
        scope.launch {
            val r = api.social.write(handle, text, one.id)
            // no answer isn't a no: it may have got there
            if (r is Reply.Unreachable) load()
            going = going - one
            if (r is Reply.Ok) put(listOf(r.data)) else show()
            if (r !is Reply.Ok && kept.none { it.id == one.id }) {
                if (r is Reply.Unreachable) unsure = one
                if (draft.isBlank()) draft = text
                app.says(r.why())
                if (r is Reply.Refused) load()
            }
            listIsOld()
        }
    }

    fun again(context: Context, id: String) {
        val app = context.applicationContext
        scope.launch {
            when (val r = api.social.writeAgain(id)) {
                is Reply.Ok -> put(listOf(r.data))
                else -> app.says(r.why())
            }
        }
    }

    /** you had them in front of you */
    suspend fun read() {
        val upTo = kept.lastOrNull { it.unread }?.n ?: return
        if (api.social.readUpTo(handle, upTo) !is Reply.Ok) return // asked again with the next look
        val count = kept.count { it.unread && it.n <= upTo }
        kept = kept.map { if (it.unread && it.n <= upTo) it.copy(unread = false) else it }
        show()
        Talks.unread.intValue = (Talks.unread.intValue - count).coerceAtLeast(0)
        listIsOld()
    }

    fun clear(context: Context, after: () -> Unit) {
        val app = context.applicationContext
        scope.launch {
            when (val r = api.social.clearMessages(handle)) {
                is Reply.Ok -> {
                    kept = emptyList()
                    more = false
                    newFrom = null
                    said = said?.copy(messages = emptyList(), more = false)
                    show()
                    listIsOld()
                    after()
                }
                else -> app.says(r.why())
            }
        }
    }
}

/** asks again and again while the app is in front of somebody */
@Composable
internal fun WhileInFront(vararg keys: Any?, every: Long, ask: suspend () -> Boolean) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, *keys) {
        var on = true
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (on) {
                on = ask()
                delay(every)
            }
        }
    }
}

/** the number at Social. somebody without messages is asked once and left alone */
@Composable
internal fun MessagesWaiting(api: PlayerApiClient) {
    if (!showsSocial()) return
    WhileInFront(api, Talks.askedAgain, every = Talks.BADGE_MS) {
        when (val r = api.social.unread()) {
            is Reply.Ok -> {
                Talks.unread.intValue = r.data.unread
                Talks.on.value = r.data.on
                r.data.on
            }
            is Reply.Refused -> false
            else -> true
        }
    }
}

/** messages are on for you, and for them */
internal fun canWriteTo(friend: Person?): Boolean = Talks.on.value && friend?.messageKey != null

// ── words ────────────────────────────────────────────────────────────────

internal val OutState.words: String
    get() = when (this) {
        OutState.WAITING -> "Waiting to be sent"
        OutState.SENT -> "Sent"
        OutState.DELIVERED -> "Delivered"
        OutState.READ -> "Read"
        OutState.FAILED -> "Not sent"
        OutState.GONE -> "Not delivered. They haven't been online for 30 days"
    }

/** [far]: how a date is written here, with the year or without */
internal fun dayWords(at: Double, now: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault(), far: (LocalDate, Boolean) -> String): String {
    val day = Instant.ofEpochMilli((at * 1000).toLong()).atZone(zone).toLocalDate()
    return when (daysAgo(at, now, zone)) {
        0L -> "Today"
        1L -> "Yesterday"
        in 2L..6L -> day.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        else -> far(day, day.year != Instant.ofEpochMilli(now).atZone(zone).year)
    }
}

internal fun dayName(at: Double, now: Long): String = dayWords(at, now) { day, year ->
    val locale = Locale.getDefault()
    day.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (year) "EEEdMMMMyyyy" else "EEEdMMMM"), locale))
}

/** the clock the way the phone is set */
@Composable
internal fun timeOf(at: Double): String {
    val context = LocalContext.current
    val clock = remember(context) { DateFormat.getTimeFormat(context) }
    return clock.format(Date((at * 1000).toLong()))
}

/** in the list: the time today, the day before that */
@Composable
internal fun whenOf(at: Double, now: Long): String = if (daysAgo(at, now) == 0L) timeOf(at) else dayName(at, now)
