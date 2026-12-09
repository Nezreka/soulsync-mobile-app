package net.ssync.app.player

import java.util.concurrent.ConcurrentHashMap
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ShowDetail

/**
 * a watch party's words and rules, kept apart from the layouts so they're
 * tested (WatchPartyTextTest). the server's rules are in core/player/parties.py:
 * movies, episodes and youtube only; the host, "anyone" rooms, or a ready
 * majority of two or more start it; a pee break is 5 minutes, then a 10 minute
 * cooldown; resuming counts down 5 seconds for everyone.
 */
internal object WatchPartyText {
    /** what the server plays in a party (parties.ALLOWED_ITEM_TYPES) */
    val PARTY_TYPES = setOf("movie", "episode", "youtube")

    /** the start screen's "when": now, or a scheduled premiere this many minutes out */
    val SCHEDULES: List<Int?> = listOf(null, 30, 60, 120)

    /** the reactions, with the word a remote reads under each */
    val REACTIONS = listOf("🍿" to "Popcorn", "🔥" to "Fire", "😂" to "Haha", "😮" to "Wow", "👏" to "Clap", "❤️" to "Love")

    fun clock(sec: Double): String = WatchingNowText.clock(sec)

    fun whenLabel(min: Int?): String = when {
        min == null -> "Now"
        min < 60 -> "In $min min"
        min == 60 -> "In 1 hour"
        min % 60 == 0 -> "In ${min / 60} hours"
        else -> "In ${min / 60} h ${min % 60} min"
    }

    fun controlLabel(mode: String): String = if (mode == "everyone") "Anyone" else "Just me"

    fun createLabel(scheduleMin: Int?, creating: Boolean): String = when {
        creating -> "Opening…"
        scheduleMin == null -> "Open the lobby"
        else -> "Schedule it"
    }

    /** the line under the button. a scheduled party invites everyone who may
     *  watch it (api/player._tell_party_guests); an instant one invites nobody */
    fun createNote(scheduleMin: Int?): String = if (scheduleMin == null) {
        "Opens a waiting room now. Anyone in the house can join it from Watching Now."
    } else {
        "Everyone who can watch this gets an invite."
    }

    /** finish together: start where you got to, unless that's barely in */
    fun startPoint(positionSec: Double?, finished: Boolean): Double? =
        positionSec?.takeIf { !finished && it >= 30.0 }

    fun fromHereLabel(sec: Double): String = "Where you left off (${clock(sec)})"

    /** who may press start in the lobby: the phone's rule and the server's */
    fun canStart(isHost: Boolean, canControl: Boolean, memberCount: Int, readyCount: Int, majorityReady: Boolean): Boolean {
        val majority = majorityReady || (memberCount > 0 && readyCount * 2 > memberCount)
        return isHost || canControl || (memberCount > 1 && majority)
    }

    fun isLobby(status: String) = status == "lobby" || status == "scheduled"
    fun isLive(status: String) = status == "playing" || status == "paused"

    /** the room's big line */
    fun roomHeadline(
        status: String,
        memberCount: Int,
        readyCount: Int,
        scheduledFor: Double?,
        nowSec: Double,
        livePosition: Double,
        breakName: String?,
    ): String = when (status) {
        "scheduled" -> WatchingNowText.countdown(scheduledFor, nowSec)
        "playing" -> "Playing now at ${clock(livePosition)}"
        "paused" -> if (breakName != null) "$breakName is on a break" else "Paused at ${clock(livePosition)}"
        "ended" -> "This party has ended"
        else -> when {
            memberCount <= 1 -> "Waiting for others to join"
            readyCount >= memberCount -> "Everyone's ready"
            else -> "$readyCount of $memberCount ready"
        }
    }

    /** the line under it: what happens next */
    fun roomHint(status: String, canStart: Boolean, memberCount: Int): String? = when {
        isLobby(status) && canStart && memberCount <= 1 -> "Start now, or wait for people to join from Watching Now."
        isLobby(status) && canStart -> "Start whenever you like. Everyone here jumps in together."
        isLobby(status) -> "It starts when the host does, or once most of the room is ready."
        status == "paused" -> "Anyone can pause. Resuming counts everyone down from 5."
        else -> null
    }

    enum class Primary { START, READY, UNREADY, JOIN, BACK_FROM_BREAK, CLOSE }

    /** the one thing OK does when the room opens (focus lands on it) */
    fun primary(status: String, canStart: Boolean, meReady: Boolean, onMyBreak: Boolean): Primary = when {
        onMyBreak -> Primary.BACK_FROM_BREAK
        isLive(status) -> Primary.JOIN
        isLobby(status) && canStart -> Primary.START
        isLobby(status) && !meReady -> Primary.READY
        isLobby(status) -> Primary.UNREADY
        else -> Primary.CLOSE
    }

    fun primaryLabel(p: Primary, startAtSec: Double?, livePosition: Double): String = when (p) {
        Primary.START -> if (startAtSec != null) "Start for everyone at ${clock(startAtSec)}" else "Start for everyone"
        Primary.READY -> "I'm ready"
        Primary.UNREADY -> "Not ready yet"
        Primary.JOIN -> "Join at ${clock(livePosition)}"
        Primary.BACK_FROM_BREAK -> "I'm back, resume"
        Primary.CLOSE -> "Close"
    }

    /** a member's words: "Host · Ready", "Not ready yet", "On a break" */
    fun memberState(ready: Boolean, status: String, isHost: Boolean, onBreak: Boolean): String {
        val state = when {
            onBreak -> "On a break"
            status == "rsvp" && !ready -> "Coming"
            ready -> "Ready"
            else -> "Not ready yet"
        }
        return if (isHost) "Host · $state" else state
    }

    fun memberName(name: String?, you: Boolean): String {
        val n = name?.takeIf { it.isNotBlank() } ?: "Someone"
        return if (you) "$n (you)" else n
    }

    fun breakLabel(cooldownSec: Int, breakActive: Boolean): String = when {
        breakActive -> "Break in progress"
        cooldownSec > 0 -> "Break again in ${(cooldownSec + 59) / 60} min"
        else -> "Take a 5-min break"
    }

    fun breakEnabled(cooldownSec: Int, breakActive: Boolean) = cooldownSec <= 0 && !breakActive

    /** pausing is anyone's; resuming during someone's break is theirs or the host's */
    fun pauseLabel(status: String) = if (status == "playing") "Pause for everyone" else "Resume for everyone"

    fun pauseEnabled(breakActive: Boolean, onMyBreak: Boolean, isHost: Boolean) = !breakActive || onMyBreak || isHost

    /** a show isn't a party title: its next episode (the one to resume, else
     *  the one after the last watched, else the first owned) stands in */
    fun episodeSeed(show: ShowDetail, base: MobilePartySeed): MobilePartySeed? {
        val nu = show.nextUp
        val owned = show.seasons
            .sortedBy { if (it.seasonNumber == 0) Int.MAX_VALUE else it.seasonNumber }
            .flatMap { s -> s.episodes.filter { it.owned }.sortedBy { it.episodeNumber }.map { s.seasonNumber to it } }
        val nuId = nu?.episodeId
        val pick: Triple<Int, Int, Pair<Int, String?>>? = when {
            nu != null && nuId != null -> {
                val ep = owned.firstOrNull { it.second.id == nuId }?.second
                Triple(nu.seasonNumber, nu.episodeNumber, nuId to ep?.title)
            }
            owned.isNotEmpty() -> owned.first().let { (s, ep) -> Triple(s, ep.episodeNumber, ep.id to ep.title) }
            else -> null
        }
        pick ?: return null
        val (season, episode, idTitle) = pick
        val code = "S$season E$episode"
        val resumeAt = if (nu?.resume == true && nu.episodeId == idTitle.first) startPoint(nu.viewOffsetMs / 1000.0, false) else null
        return base.copy(
            itemType = "episode",
            itemId = idTitle.first.toString(),
            title = "${show.title} · $code",
            subtitle = code + (idTitle.second?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
            showId = show.id,
            startAtSec = resumeAt ?: base.startAtSec,
        )
    }
}

/** a party seed the server can play: a show becomes its next episode. null: nothing to play */
internal suspend fun resolvePartySeed(api: PlayerApiClient, seed: MobilePartySeed): MobilePartySeed? {
    if (seed.itemType in WatchPartyText.PARTY_TYPES) return seed
    if (seed.itemType != "show") return null
    val id = seed.showId ?: seed.itemId.toIntOrNull() ?: return null
    val show = (api.fetchShowDetail(id) as? MusicApiResult.Success)?.data ?: return null
    return WatchPartyText.episodeSeed(show, seed)
}

/**
 * where a "finish together" party starts, by party id. the server keeps no
 * start point for a lobby (its meta keeps display words only), so the device
 * that opened the party remembers it and sends it with "start".
 */
internal object PartyStartPoints {
    private val points = ConcurrentHashMap<String, Double>()

    fun remember(partyId: String, sec: Double?) {
        if (sec != null && sec > 0.0) points[partyId] = sec else points.remove(partyId)
    }

    fun of(partyId: String): Double? = points[partyId]

    fun forget(partyId: String) {
        points.remove(partyId)
    }
}

/** five reactions in four seconds, then a short cooldown (the phone room's rule) */
internal class ReactionLimiter(
    private val max: Int = 5,
    private val windowMs: Long = 4_000L,
    private val coolMs: Long = 2_800L,
) {
    private val times = ArrayDeque<Long>()
    var coolUntil = 0L
        private set

    fun cooling(now: Long) = now < coolUntil

    fun tryReact(now: Long): Boolean {
        if (now < coolUntil) return false
        while (times.isNotEmpty() && now - times.first() >= windowMs) times.removeFirst()
        if (times.size >= max) {
            coolUntil = now + coolMs
            return false
        }
        times.addLast(now)
        return true
    }
}
