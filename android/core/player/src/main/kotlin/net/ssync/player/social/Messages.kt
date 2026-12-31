package net.ssync.player.social

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/*
 * messages with friends (soulsync api/social_messages.py). your own server seals
 * and opens them, this only ever sees the text. it isn't kept on the device.
 */

/** how far one of yours got */
enum class OutState { WAITING, SENT, DELIVERED, READ, FAILED, GONE }

@Serializable
data class ChatMessage(
    val id: String = "",
    /** its place in the conversation */
    val n: Long = 0,
    val mine: Boolean = false,
    /** text, or something only a newer soulsync can show */
    val kind: String = "text",
    val text: String = "",
    /** seconds */
    val at: Double = 0.0,
    val state: String? = null,
    @SerialName("why_not") val whyNot: String? = null,
    val unread: Boolean = false,
) {
    val isText: Boolean get() = kind == "text"

    /** a state nobody here knows yet says nothing */
    val got: OutState? get() = if (mine) OutState.entries.firstOrNull { it.name.equals(state, ignoreCase = true) } else null
}

/** how messages stand for you. only on and waits can write */
@Serializable
data class Standing(
    val state: String = "",
    val words: String? = null,
    @SerialName("read_receipts") val receipts: Boolean = true,
    @SerialName("text_max") val most: Int = 4000,
) {
    val writes: Boolean get() = state == "on" || state == "waits"
}

/** a friend, as a conversation has them */
@Serializable
data class ChatFriend(
    val handle: String = "",
    @SerialName("display_name") val displayName: String = "",
    @SerialName("avatar_data_url") val avatar: String = "",
    @SerialName("avatar_color") val color: String = "",
    /** why nothing can be written to them. null: it can */
    @SerialName("why_not") val whyNot: String? = null,
    val unread: Int = 0,
    val last: ChatMessage? = null,
) {
    val person: Person get() = Person(handle, displayName, avatar = avatar, color = color)
}

@Serializable
data class Conversations(
    val state: String = "",
    val words: String? = null,
    @SerialName("read_receipts") val receipts: Boolean = true,
    @SerialName("text_max") val most: Int = 4000,
    val unread: Int = 0,
    val conversations: List<ChatFriend> = emptyList(),
    /** everybody you could write to */
    val friends: List<ChatFriend> = emptyList(),
) {
    val standing: Standing get() = Standing(state, words, receipts, most)

    fun with(now: Standing): Conversations = copy(state = now.state, words = now.words, receipts = now.receipts, most = now.most)
}

@Serializable
data class Conversation(
    val state: String = "",
    val words: String? = null,
    @SerialName("read_receipts") val receipts: Boolean = true,
    @SerialName("text_max") val most: Int = 4000,
    val person: ChatFriend = ChatFriend(),
    /** the newest of them, or the ones before those */
    val messages: List<ChatMessage> = emptyList(),
    val more: Boolean = false,
    /** the same digits on both sides, as long as nobody swapped a key */
    @SerialName("safety_code") val safetyCode: String = "",
    @SerialName("key_changed_at") val keyChangedAt: Double? = null,
) {
    val standing: Standing get() = Standing(state, words, receipts, most)

    /** why nothing can be written here. null: it can */
    val whyNot: String? get() = if (standing.writes) person.whyNot else words ?: "Messages are off for you."
}

/** what the sidebar asks for */
@Serializable
data class Unread(val on: Boolean = false, val unread: Int = 0)

// ── a conversation as it's drawn ─────────────────────────────────────────

/** what one person writes in this time hangs together */
private const val RUN_S = 5 * 60

/** a row of the page. [key] stays with it */
sealed interface TalkLine {
    val key: String

    data class Day(override val key: String, val at: Double) : TalkLine
    data object New : TalkLine { override val key = "new" }
    data class KeyChanged(val at: Double) : TalkLine { override val key = "key" }

    /** [first], [last]: of what one person wrote in a row */
    data class Said(val message: ChatMessage, val first: Boolean, val last: Boolean) : TalkLine { override val key = message.id }
}

private fun dateOf(at: Double, zone: ZoneId): LocalDate = Instant.ofEpochMilli((at * 1000).toLong()).atZone(zone).toLocalDate()

/** oldest first. [newFrom]: the first one that was unread when it was opened */
fun linesOf(messages: List<ChatMessage>, newFrom: Long? = null, keyChangedAt: Double? = null, zone: ZoneId = ZoneId.systemDefault()): List<TalkLine> {
    val out = ArrayList<TalkLine>(messages.size + 8)
    var key = keyChangedAt
    fun joins(a: ChatMessage, b: ChatMessage) =
        a.mine == b.mine && dateOf(a.at, zone) == dateOf(b.at, zone) && kotlin.math.abs(b.at - a.at) < RUN_S
    messages.forEachIndexed { i, m ->
        val before = messages.getOrNull(i - 1)
        val after = messages.getOrNull(i + 1)
        key?.let {
            if (m.at >= it) {
                if (before != null) out += TalkLine.KeyChanged(it)
                key = null
            }
        }
        if (before == null || dateOf(before.at, zone) != dateOf(m.at, zone)) out += TalkLine.Day("day-${m.id}", m.at)
        val new = newFrom != null && m.n == newFrom
        if (new) out += TalkLine.New
        out += TalkLine.Said(m, first = before == null || new || !joins(before, m), last = after == null || after.n == newFrom || !joins(m, after))
    }
    key?.let { if (messages.isNotEmpty()) out += TalkLine.KeyChanged(it) }
    return out
}

/** the newest answer wins, in the order they stand on the server. what's still on its way goes last */
fun together(vararg lists: List<ChatMessage>): List<ChatMessage> {
    val all = LinkedHashMap<String, ChatMessage>()
    for (list in lists) for (m in list) all[m.id] = m
    return all.values.sortedWith(compareBy({ it.n }, { it.at }))
}

/** how many days ago that was, by the calendar. 0 is today */
fun daysAgo(at: Double, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Long =
    ChronoUnit.DAYS.between(dateOf(at, zone), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())

/** a stretch of what somebody wrote. [link]: it's an address */
data class Piece(val text: String, val link: String? = null)

private val ADDRESS = Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE)
private const val AFTER_AN_ADDRESS = ".,;:!?)]}'’"

/** web addresses in it. only http and https ever become a link */
fun pieces(text: String): List<Piece> {
    val out = ArrayList<Piece>()
    var at = 0
    for (found in ADDRESS.findAll(text)) {
        // the full stop after an address belongs to the sentence
        val link = found.value.trimEnd { it in AFTER_AN_ADDRESS }
        if (link.toHttpUrlOrNull() == null) continue
        if (found.range.first > at) out += Piece(text.substring(at, found.range.first))
        out += Piece(link, link)
        at = found.range.first + link.length
    }
    if (at < text.length) out += Piece(text.substring(at))
    return out
}

private const val JOINER = 0x200D
private val FLAG = 0x1F1E6..0x1F1FF

/** never one by itself: a skin colour, the coloured kind of a sign, the letters inside a flag */
private fun clings(c: Int) = c == JOINER || c == 0xFE0F || c == 0x20E3 || c in 0x1F3FB..0x1F3FF || c in 0xE0020..0xE007F

private fun isPicture(c: Int) = c in 0x1F000..0x1FAFF || c in 0x2600..0x27BF || c in 0x2B00..0x2BFF || c in 0x2300..0x23FF

/** only emoji, and three of them at most: they're shown big */
fun onlyEmoji(text: String): Boolean {
    var count = 0
    var before = 0
    var halfFlag = false
    for (c in text.codePoints().toArray()) {
        if (Character.isWhitespace(c)) continue
        when {
            clings(c) -> if (count == 0) return false
            !isPicture(c) -> return false
            before == JOINER -> Unit
            c in FLAG && halfFlag -> { halfFlag = false; before = c; continue }
            else -> count++
        }
        halfFlag = c in FLAG
        before = c
    }
    return count in 1..3
}
