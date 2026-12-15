package net.ssync.app.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.PlayerApiClient
import net.ssync.player.TogetherTitle
import net.ssync.player.WatchParty
import net.ssync.player.WatchingSession

/** the words Watching Now shows, kept apart from the layout so they're tested */
internal object WatchingNowText {
    private val AUDIO = setOf("track", "audiobook", "podcast_episode")
    private val PARTY_KINDS = setOf("movie", "episode", "youtube")

    fun isAudio(itemType: String) = itemType in AUDIO
    fun canParty(itemType: String) = itemType in PARTY_KINDS

    fun clock(sec: Double): String {
        val s = sec.coerceAtLeast(0.0).toLong()
        val h = s / 3600
        val m = (s % 3600) / 60
        val ss = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, ss) else "%d:%02d".format(m, ss)
    }

    /** "Mia is watching", "You're listening", "Sam paused", "Mia is on CH 5 · NBC" */
    fun status(name: String, you: Boolean, itemType: String, playing: Boolean, channel: String?): String {
        val who = if (you) "You" else name
        return when {
            channel != null -> if (you) "You're on $channel" else "$who is on $channel"
            !playing -> "$who paused"
            isAudio(itemType) -> if (you) "You're listening" else "$who is listening"
            else -> if (you) "You're watching" else "$who is watching"
        }
    }

    /** "12:03 of 42:10 · 30 min left"; just the place when the length isn't known */
    fun timeLine(position: Double, duration: Double?): String? {
        if (duration == null || duration <= 0.0) return position.takeIf { it > 0.0 }?.let { "at ${clock(it)}" }
        val left = ((duration - position) / 60.0).coerceAtLeast(0.0)
        val leftText = when {
            left < 1.0 -> "under a minute left"
            left < 60.0 -> "${left.toInt()} min left"
            else -> "${(left / 60).toInt()} h ${(left % 60).toInt()} min left"
        }
        return "${clock(position)} of ${clock(duration)} · $leftText"
    }

    /** what OK does on someone's screen */
    fun joinLabel(you: Boolean, live: Boolean, position: Double): String = when {
        live -> "Tune in here"
        position < 5.0 -> if (you) "Continue here" else "Watch here"
        you -> "Continue here from ${clock(position)}"
        else -> "Watch here from ${clock(position)}"
    }

    /** "With Mia", "With Mia and Sam", "With Mia, Sam and 2 more" */
    fun withLine(names: List<String>): String? {
        val n = names.filter { it.isNotBlank() }.distinct()
        return when (n.size) {
            0 -> null
            1 -> "With ${n[0]}"
            2 -> "With ${n[0]} and ${n[1]}"
            3 -> "With ${n[0]}, ${n[1]} and ${n[2]}"
            else -> "With ${n[0]}, ${n[1]} and ${n.size - 2} more"
        }
    }

    /** "Starts in 20 min", "Starts in 2 h 5 min", "Starting now" */
    fun countdown(scheduledFor: Double?, nowSec: Double): String {
        val at = scheduledFor ?: return "Scheduled"
        val mins = ((at - nowSec) / 60.0).toInt()
        return when {
            mins <= 0 -> "Starting now"
            mins < 60 -> "Starts in $mins min"
            else -> "Starts in ${mins / 60} h ${mins % 60} min"
        }
    }

    fun partyStatus(status: String, livePosition: Double, ready: Int, members: Int, scheduledFor: Double?, nowSec: Double): String = when (status) {
        "playing" -> "Live · ${clock(livePosition)}"
        "paused" -> "Paused · ${clock(livePosition)}"
        "scheduled" -> countdown(scheduledFor, nowSec)
        else -> "In the lobby · $ready of $members ready"
    }

    fun viewers(n: Int) = if (n == 1) "1 viewer" else "$n viewers"

    fun summary(sessions: Int, parties: Int): String = buildList {
        if (sessions > 0) add(if (sessions == 1) "1 screen playing" else "$sessions screens playing")
        if (parties > 0) add(if (parties == 1) "1 watch party" else "$parties watch parties")
    }.joinToString(" · ").ifBlank { "Nothing playing right now" }
}

/** everything Watching Now can do, so the tv and phone layouts share one set of actions */
internal class WatchingNowActions(
    val join: (WatchingSession) -> Unit,
    val partyFromSession: (WatchingSession) -> Unit,
    val details: (WatchingSession) -> Unit,
    val canOpenDetails: (WatchingSession) -> Boolean,
    val jumpIn: (WatchParty) -> Unit,
    val openParty: (WatchParty) -> Unit,
    val resumeTogether: (TogetherTitle) -> Unit,
    val partyFromTogether: (TogetherTitle) -> Unit,
    val startParty: () -> Unit,
)

/**
 * Watching Now on a tv: Home's stage and rows. who is playing what (OK
 * watches it here from their place), the watch parties (OK jumps in or opens
 * the lobby), and what you're partway through with someone. hold OK on any
 * card for everything else.
 */
@Composable
internal fun TvWatchingNow(
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    sessions: List<WatchingSession>,
    parties: List<WatchParty>,
    together: List<TogetherTitle>,
    sharing: Boolean,
    actions: WatchingNowActions,
    /** live games anyone can watch (Games or not) */
    liveGames: List<net.ssync.player.GameSession> = emptyList(),
) {
    var menu by remember { mutableStateOf<MediaContextItem?>(null) }
    val nowSec = System.currentTimeMillis() / 1000.0
    val shelves = buildList {
        if (sessions.isNotEmpty()) {
            add(TvSpotlightShelf("on-air", "Playing now", cardStyle = TvCardStyle.WIDESCREEN, items = sessions.map { s -> sessionCard(api, s, actions) { menu = it } }))
        }
        if (liveGames.isNotEmpty()) {
            add(
                TvSpotlightShelf(
                    "live-games", "Live games", cardStyle = TvCardStyle.WIDESCREEN,
                    items = liveGames.map { g ->
                        TvSpotlightCard(
                            key = "g-${g.id}",
                            title = g.gameName,
                            subtitle = "Watch live · ${g.viewerCount} watching",
                            metaChips = listOfNotNull(g.systemCode.uppercase(), if (g.coopAvailable) "Co-op" else null, "OK: Watch"),
                            posterUrl = g.boxartUrl,
                            backdropUrl = g.boxartUrl,
                            fallbackIcon = Icons.Default.SportsEsports,
                            isLive = true,
                            onClick = { net.ssync.app.games.GameHost.request = net.ssync.app.games.GameRequest.Watch(g) },
                        )
                    },
                ),
            )
        }
        if (parties.isNotEmpty()) {
            add(TvSpotlightShelf("parties", "Watch parties", cardStyle = TvCardStyle.WIDESCREEN, items = parties.map { p -> partyCard(api, p, nowSec, actions) { menu = it } }))
        }
        if (together.isNotEmpty()) {
            add(
                TvSpotlightShelf(
                    "together", "Finish together", subtitle = "started with someone in the last 60 days",
                    cardStyle = TvCardStyle.POSTER, items = together.map { t -> togetherCard(api, t, actions) { menu = it } },
                ),
            )
        }
    }
    val summary = WatchingNowText.summary(sessions.size, parties.size) +
        if (!sharing) " · your activity sharing is off, so nobody sees yours" else ""

    TvStageBrowse(
        screenKey = "watching-now",
        title = "Watching Now",
        summary = summary,
        shelves = shelves,
        actions = { StartPartyButton(actions.startParty) },
        empty = {
            TvStageEmpty(
                headline = "Nothing's playing right now",
                body = "When someone in the house plays something, it shows here and you can watch it on this tv from where they are. " +
                    "Start a watch party to watch something together, in sync.",
            )
        },
        stageExtra = { card -> card.progress?.let { StageProgress(it) } },
    )

    menu?.let { item ->
        MediaContextMenuSheet(item = item, api = api, coordinator = coordinator, onNavigate = onNavigate, onDismiss = { menu = null })
    }
}

@Composable
private fun StartPartyButton(onClick: () -> Unit) {
    TvAwareButton(
        onClick = onClick,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Accent, contentColor = SoulSyncColors.OnAccent),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        modifier = Modifier.dpadFocusable(RoundedCornerShape(999.dp)),
    ) {
        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Start a watch party", fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** a wide bar under the stage's words: how far through they are */
@Composable
private fun StageProgress(frac: Float) {
    Box(
        Modifier.padding(top = 4.dp).fillMaxWidth(0.6f).height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)),
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(frac.coerceIn(0.02f, 1f)).clip(CircleShape).background(SoulSyncColors.AccentLight))
    }
}

private fun sessionCard(api: PlayerApiClient, s: WatchingSession, a: WatchingNowActions, openMenu: (MediaContextItem) -> Unit): TvSpotlightCard {
    val audio = WatchingNowText.isAudio(s.itemType)
    val art = api.artwork.resolve(s.resolvedArtwork) ?: api.artwork.forItem(s.itemType, s.itemId, preferBackdrop = !audio)
    val dur = s.resolvedDuration
    val frac = if (dur != null && dur > 0.0) (s.resolvedPosition / dur).toFloat().coerceIn(0f, 1f) else null
    val channel = s.channel?.takeIf { s.live }?.let { c -> listOfNotNull(c.number?.let { "CH $it" }, c.name.takeIf { it.isNotBlank() }).joinToString(" · ") }
    val join = WatchingNowText.joinLabel(s.you, s.live, s.resolvedPosition)
    val extras = buildList {
        add(ContextExtraAction(Icons.Default.PlayArrow, join) { a.join(s) })
        if (WatchingNowText.canParty(s.itemType)) add(ContextExtraAction(Icons.Default.Groups, "Start a watch party with this") { a.partyFromSession(s) })
        if (a.canOpenDetails(s)) add(ContextExtraAction(Icons.Default.Info, "Go to details") { a.details(s) })
    }
    val menuItem = MediaContextItem(
        itemType = s.itemType, itemId = s.itemId, title = s.resolvedTitle, subtitle = s.resolvedSubtitle.orEmpty(),
        artworkUrl = art, isVideo = !audio, parentId = s.meta?.parentId, actionsOnly = true, extraActions = extras,
    )
    return TvSpotlightCard(
        key = "s-${s.profileId}-${s.itemType}-${s.itemId}",
        title = s.resolvedTitle,
        subtitle = WatchingNowText.status(s.resolvedName, s.you, s.itemType, s.isPlayingNow, channel),
        metaChips = listOfNotNull(s.resolvedSubtitle, WatchingNowText.timeLine(s.resolvedPosition, dur), "OK: $join"),
        posterUrl = art,
        backdropUrl = art,
        fallbackIcon = if (audio) Icons.Default.MusicNote else Icons.Default.Movie,
        progress = frac,
        badge = if (s.you) "You" else s.resolvedName,
        isLive = s.live,
        onLongClick = { openMenu(menuItem) },
        onClick = { a.join(s) },
    )
}

private fun partyCard(api: PlayerApiClient, p: WatchParty, nowSec: Double, a: WatchingNowActions, openMenu: (MediaContextItem) -> Unit): TvSpotlightCard {
    val art = api.artwork.resolve(p.meta?.backdrop ?: p.meta?.artwork) ?: api.artwork.forItem(p.itemType, p.itemId, preferBackdrop = true)
    val live = p.status == "playing" || p.status == "paused"
    val status = WatchingNowText.partyStatus(p.status, p.livePosition, p.readyCount, p.memberCount, p.scheduledFor, nowSec)
    val primary = when {
        live -> "Jump in at ${WatchingNowText.clock(p.livePosition)}"
        p.status == "scheduled" && !p.isMember -> "RSVP and open the lobby"
        else -> "Open the lobby"
    }
    val extras = buildList {
        add(ContextExtraAction(Icons.Default.PlayArrow, primary) { if (live) a.jumpIn(p) else a.openParty(p) })
        if (live) add(ContextExtraAction(Icons.Default.Groups, "Open the lobby (chat, who's here)") { a.openParty(p) })
    }
    val lobby = p.lobbyTrack?.takeIf { p.status == "lobby" || p.status == "scheduled" }
        ?.let { "Lobby music: ${it.title}" + if (it.artist.isNotBlank()) " · ${it.artist}" else "" }
    return TvSpotlightCard(
        key = "p-${p.id}",
        title = p.title,
        subtitle = "Hosted by ${if (p.isHost) "you" else p.hostProfile?.name ?: "someone"} · ${WatchingNowText.viewers(p.memberCount)}",
        metaChips = listOfNotNull(status, p.meta?.subtitle, "OK: $primary"),
        overview = lobby,
        posterUrl = art,
        backdropUrl = art,
        badge = if (live) null else status,
        isLive = p.status == "playing",
        onLongClick = {
            openMenu(MediaContextItem(itemType = p.itemType, itemId = p.itemId, title = p.title, artworkUrl = art, isVideo = true, actionsOnly = true, extraActions = extras))
        },
        onClick = { if (live) a.jumpIn(p) else a.openParty(p) },
    )
}

private fun togetherCard(api: PlayerApiClient, t: TogetherTitle, a: WatchingNowActions, openMenu: (MediaContextItem) -> Unit): TvSpotlightCard {
    val mine = t.mine
    val title = mine?.meta?.parentTitle ?: mine?.meta?.title ?: t.title.ifBlank { "Something you started" }
    val art = api.artwork.resolve(mine?.meta?.artwork ?: t.artwork)
    val itemType = mine?.itemType?.ifBlank { t.itemType } ?: t.itemType
    val names = t.others.mapNotNull { it.profile?.name }.ifEmpty { t.profiles }
    val dur = mine?.duration
    val frac = if (mine != null && dur != null && dur > 0.0) (mine.position / dur).toFloat().coerceIn(0f, 1f) else null
    val canResume = mine != null && !mine.finished
    val extras = buildList {
        if (canResume) add(ContextExtraAction(Icons.Default.PlayArrow, "Resume from ${WatchingNowText.clock(mine!!.position)}") { a.resumeTogether(t) })
        if (WatchingNowText.canParty(itemType)) add(ContextExtraAction(Icons.Default.Groups, "Finish it as a watch party") { a.partyFromTogether(t) })
    }
    return TvSpotlightCard(
        key = "t-${t.key.ifBlank { "${t.itemType}:${t.itemId}" }}",
        title = title,
        subtitle = WatchingNowText.withLine(names),
        metaChips = listOfNotNull(
            mine?.meta?.subtitle,
            if (mine?.finished == true) "You finished it" else mine?.let { WatchingNowText.timeLine(it.position, it.duration) },
        ),
        posterUrl = art,
        backdropUrl = api.artwork.resolve(mine?.meta?.backdrop) ?: art,
        progress = frac,
        watched = mine?.finished == true,
        onLongClick = {
            openMenu(MediaContextItem(itemType = itemType, itemId = mine?.itemId?.ifBlank { t.itemId } ?: t.itemId, title = title, artworkUrl = art, isVideo = !WatchingNowText.isAudio(itemType), actionsOnly = true, extraActions = extras))
        },
        onClick = { if (canResume) a.resumeTogether(t) else if (WatchingNowText.canParty(itemType)) a.partyFromTogether(t) },
    )
}
