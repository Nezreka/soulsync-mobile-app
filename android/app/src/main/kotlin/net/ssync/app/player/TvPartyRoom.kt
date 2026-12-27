package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.WatchParty

/** a party's video, at the room's place: the room's clock decides where everyone is */
internal fun partyPlayable(api: PlayerApiClient, p: WatchParty) = ActivePlayable(
    itemType = p.itemType,
    itemId = p.itemId,
    title = p.title,
    subtitle = "Watch Party · ${p.hostProfile?.name ?: "Host"}",
    artworkUrl = api.artwork.resolve(p.meta?.backdrop ?: p.meta?.artwork)
        ?: api.artwork.forItem(p.itemType, p.itemId, preferBackdrop = true),
    streamUrl = api.streamUrl(p.itemType, p.itemId),
    isVideo = true,
    resumePositionMs = (p.livePosition * 1000.0).toLong().coerceAtLeast(0L),
    partyId = p.id,
)

/** what the room's buttons do, made once and handed to the small layouts */
private class RoomActions(
    val primary: () -> Unit,
    val toggleReady: () -> Unit,
    val say: () -> Unit,
    val pauseResume: () -> Unit,
    val takeBreak: () -> Unit,
    val muteLobby: () -> Unit,
    val shuffleLobby: () -> Unit,
    val react: (String) -> Unit,
    val leave: () -> Unit,
    val end: () -> Unit,
    /** a scheduled party's Start now (it asks first) */
    val startNow: () -> Unit,
    /** when this device last pressed something that changes the room (WatchPartyText.refocusMain) */
    val ownPressAt: () -> Long,
)

/**
 * a watch party's room on a tv: the waiting room before it starts, the
 * remote for it once it's on. the title and what's happening on the left
 * with the buttons under them (focus starts on the one thing to do next),
 * who's here and the chat on the right. when the host starts it, everyone in
 * the room goes straight into the video. Back closes the room; the party
 * keeps going and Watching Now shows it.
 */
@Composable
internal fun TvPartyRoom(
    partyId: String,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var party by remember(partyId) { mutableStateOf<WatchParty?>(null) }
    var gone by remember(partyId) { mutableStateOf(false) }
    var busy by remember(partyId) { mutableStateOf(false) }
    var note by remember(partyId) { mutableStateOf<String?>(null) }
    var saying by remember(partyId) { mutableStateOf(false) }
    var confirmEnd by remember(partyId) { mutableStateOf(false) }
    var confirmStart by remember(partyId) { mutableStateOf(false) }
    var ownPressAt by remember(partyId) { mutableLongStateOf(0L) }
    var lobbyMuted by remember(partyId) { mutableStateOf(false) }
    var lobbyPlayed by remember(partyId) { mutableStateOf<String?>(null) }
    var prevStatus by remember(partyId) { mutableStateOf<String?>(null) }
    var nowMs by remember(partyId) { mutableLongStateOf(System.currentTimeMillis()) }
    val limiter = remember(partyId) { ReactionLimiter() }
    val bubbles = remember(partyId) { PartyBubbles() }
    val seen = remember(partyId) { HashSet<Int>() }
    var seenReady by remember(partyId) { mutableStateOf(false) }

    fun say(msg: String) {
        note = msg
        scope.launch {
            delay(3_500L)
            if (note == msg) note = null
        }
    }

    fun absorb(p: WatchParty) {
        party = p
        for (m in p.messages) {
            if (!seen.add(m.id) || !seenReady) continue
            val body = m.body.trim()
            // a system note ("🚽 Called a 5-minute pee break!...") is words, not a bubble
            if (m.kind == "reaction" || (m.kind != "system" && body.startsWith("🚽"))) bubbles.add("srv-${m.id}", body, m.profile?.name.orEmpty(), m.id, scope)
        }
        seenReady = true
        // someone started it (here or anywhere): this device's start point is spent
        if (!WatchPartyText.isLobby(p.status)) PartyStartPoints.forget(p.id)
    }

    suspend fun refresh() {
        when (val r = api.fetchWatchParty(partyId)) {
            is MusicApiResult.Success -> absorb(r.data)
            is MusicApiResult.Error -> if (party == null) gone = true
            MusicApiResult.DeviceRevoked -> gone = true
        }
    }

    fun launchVideo(p: WatchParty) {
        coordinator.playVideo(partyPlayable(api, p))
        onDismiss()
    }

    LaunchedEffect(partyId) {
        refresh()
        val p = party
        // opening the room joins it (an rsvp for a scheduled one), as on the phone
        if (p != null && !p.isMember && p.status != "ended") {
            api.joinWatchParty(p.id, rsvp = p.status == "scheduled")
            refresh()
        }
        while (true) {
            delay(2_000L)
            nowMs = System.currentTimeMillis()
            refresh()
        }
    }
    // the host started it: everyone waiting here goes in together
    LaunchedEffect(party?.status) {
        val p = party ?: return@LaunchedEffect
        val old = prevStatus
        prevStatus = p.status
        if (old != null && WatchPartyText.isLobby(old) && p.status == "playing" && !busy) launchVideo(p)
    }
    TvLobbyMusic(party, lobbyMuted, lobbyPlayed, coordinator, api) { lobbyPlayed = it }
    DisposableEffect(partyId) {
        onDispose {
            if (coordinator.activeItem?.subtitle?.contains("Theater Lobby") == true && coordinator.isPlaying) coordinator.togglePlayPause()
        }
    }

    fun act(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        ownPressAt = System.currentTimeMillis()
        scope.launch {
            try {
                block()
            } finally {
                busy = false
            }
        }
    }

    fun start(p: WatchParty) = act {
        when (val r = api.updateWatchPartyState(p.id, action = "start", position = PartyStartPoints.of(p.id))) {
            is MusicApiResult.Success -> {
                PartyStartPoints.forget(p.id)
                launchVideo(r.data)
            }
            is MusicApiResult.Error -> say(r.message)
            MusicApiResult.DeviceRevoked -> Unit
        }
    }

    val actions = RoomActions(
        primary = {
            val p = party
            ownPressAt = System.currentTimeMillis()
            if (p != null) {
                val me = p.members.firstOrNull { it.you }
                val canStart = WatchPartyText.canStart(p.isHost, p.canControl, p.memberCount, p.readyCount, p.majorityReady)
                val onMyBreak = p.peeBreak != null && me?.profileId == p.peeBreak?.profileId
                when (WatchPartyText.primary(p.status, canStart, me?.ready == true, onMyBreak)) {
                    // a guest starts it for everyone: that asks first
                    WatchPartyText.Primary.START -> if (WatchPartyText.startAsksFirst(p.isHost, p.status, p.scheduledFor != null)) confirmStart = true else start(p)
                    WatchPartyText.Primary.WAIT_SCHEDULED -> say("The room opens 15 minutes before. Start now is beside this one.")
                    WatchPartyText.Primary.READY, WatchPartyText.Primary.UNREADY -> act {
                        api.joinWatchParty(p.id, ready = me?.ready != true)
                        refresh()
                    }
                    WatchPartyText.Primary.JOIN -> launchVideo(p)
                    WatchPartyText.Primary.BACK_FROM_BREAK -> act {
                        val r = api.updateWatchPartyState(p.id, action = "resume")
                        if (r is MusicApiResult.Success) launchVideo(r.data) else if (r is MusicApiResult.Error) say(r.message)
                    }
                    WatchPartyText.Primary.CLOSE -> onDismiss()
                }
            }
        },
        toggleReady = {
            val p = party
            if (p != null) act {
                api.joinWatchParty(p.id, ready = p.members.firstOrNull { it.you }?.ready != true)
                refresh()
            }
        },
        say = { saying = true },
        pauseResume = {
            val p = party
            if (p != null) act {
                val action = if (p.status == "playing") "pause" else "resume"
                when (val r = api.updateWatchPartyState(p.id, action = action)) {
                    is MusicApiResult.Success -> if (action == "resume") launchVideo(r.data) else absorb(r.data)
                    is MusicApiResult.Error -> say(r.message)
                    MusicApiResult.DeviceRevoked -> Unit
                }
            }
        },
        takeBreak = {
            val p = party
            if (p != null) act {
                when (val r = api.updateWatchPartyState(p.id, action = "pee_break")) {
                    is MusicApiResult.Success -> {
                        absorb(r.data)
                        api.postWatchPartyChat(p.id, "reaction", "🚽💨")
                    }
                    is MusicApiResult.Error -> say(r.message)
                    MusicApiResult.DeviceRevoked -> Unit
                }
            }
        },
        muteLobby = {
            lobbyMuted = !lobbyMuted
            if (!lobbyMuted) lobbyPlayed = null
        },
        shuffleLobby = {
            val p = party
            if (p != null) act {
                api.updateWatchPartyState(p.id, shuffleLobbyMusic = true)
                refresh()
            }
        },
        react = { emoji ->
            val p = party
            val now = System.currentTimeMillis()
            if (p != null) {
                if (!limiter.tryReact(now)) {
                    say("Easy! Reactions are back in a few seconds.")
                } else {
                    bubbles.add("me-$now", emoji, "You", now.toInt(), scope)
                    scope.launch {
                        val r = api.postWatchPartyChat(p.id, "reaction", emoji)
                        if (r is MusicApiResult.Success) seen += r.data.id
                    }
                }
            }
        },
        leave = {
            val p = party
            scope.launch {
                if (p != null) api.leaveWatchParty(p.id)
                coordinator.detachWatchParty()
                onDismiss()
            }
        },
        end = { confirmEnd = true },
        startNow = { confirmStart = true },
        ownPressAt = { ownPressAt },
    )

    PartyTvLayer(onBack = onDismiss) {
        val p = party
        when {
            gone -> PartyGone(onDismiss)
            p == null -> PartyWaiting("Opening the room…")
            else -> TvPartyRoomLayout(api, p, nowMs / 1000.0, limiter.cooling(nowMs), note, lobbyMuted, actions)
        }
        bubbles.Draw()
    }
    if (saying) {
        TvPartyTextPrompt(
            title = "Say something to the room",
            initial = "",
            placeholder = "Message",
            done = "Send",
            onDone = { text ->
                saying = false
                val p = party
                if (text.isNotBlank() && p != null) scope.launch {
                    api.postWatchPartyChat(p.id, "chat", text)
                    refresh()
                }
            },
            onCancel = { saying = false },
        )
    }
    if (confirmStart) {
        val p = party
        ConfirmSheet(
            title = "Start it for everyone now?",
            body = if (p?.status == "scheduled") {
                "It's set for later (${WatchingNowText.countdown(p.scheduledFor, System.currentTimeMillis() / 1000.0).lowercase()}). Everyone in the room goes in now."
            } else {
                "Everyone in the room goes into the video together."
            },
            confirm = "Start",
            onCancel = { confirmStart = false },
            onConfirm = {
                confirmStart = false
                if (p != null) start(p)
            },
        )
    }
    if (confirmEnd) {
        ConfirmSheet(
            title = "End the party for everyone?",
            body = "Everyone in the room stops watching together. Their own place in it is kept.",
            confirm = "End it",
            onCancel = { confirmEnd = false },
            onConfirm = {
                confirmEnd = false
                val p = party
                scope.launch {
                    if (p != null) api.deleteWatchParty(p.id)
                    p?.let { PartyStartPoints.forget(it.id) }
                    coordinator.detachWatchParty()
                    onDismiss()
                }
            },
        )
    }
}

/** the lobby's song plays on this tv while you wait, unless muted (the phone room's way) */
@Composable
private fun TvLobbyMusic(
    party: WatchParty?,
    muted: Boolean,
    played: String?,
    coordinator: PlaybackCoordinator,
    api: PlayerApiClient,
    onPlayed: (String) -> Unit,
) {
    LaunchedEffect(party?.lobbyTrack?.trackId, party?.status, muted) {
        val p = party ?: return@LaunchedEffect
        val lt = p.lobbyTrack
        if (!muted && lt != null && WatchPartyText.isLobby(p.status)) {
            if (played != lt.trackId || !coordinator.isPlaying) {
                onPlayed(lt.trackId)
                coordinator.playAudio(
                    ActivePlayable(
                        itemType = "track",
                        itemId = lt.trackId,
                        title = lt.title,
                        subtitle = "${lt.artist} · Theater Lobby",
                        artworkUrl = api.artwork.resolve(lt.artwork) ?: api.artwork.albumArtwork(lt.albumId),
                        streamUrl = api.streamUrl("track", lt.trackId),
                        parentId = lt.albumId?.toString(),
                        resumePositionMs = (lt.livePosition * 1000.0).toLong().coerceAtLeast(0L),
                        partyId = p.id,
                    ),
                )
            }
        } else if (muted && coordinator.activeItem?.subtitle?.contains("Theater Lobby") == true && coordinator.isPlaying) {
            coordinator.togglePlayPause()
        }
    }
}

@Composable
private fun PartyGone(onClose: () -> Unit) {
    val close = remember { FocusRequester() }
    var landed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { landFocus(close) { landed } }
    Column(
        Modifier.fillMaxSize().background(SoulSyncColors.Ink),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text("This party has ended", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        PartyTvButton("Close", onClick = onClose, primary = true, focusRequester = close, modifier = Modifier.onFocusChanged { landed = it.isFocused })
    }
}

@Composable
private fun TvPartyRoomLayout(
    api: PlayerApiClient,
    p: WatchParty,
    nowSec: Double,
    cooling: Boolean,
    note: String?,
    lobbyMuted: Boolean,
    a: RoomActions,
) {
    val me = p.members.firstOrNull { it.you }
    val onMyBreak = p.peeBreak != null && me?.profileId == p.peeBreak?.profileId
    val canStart = WatchPartyText.canStart(p.isHost, p.canControl, p.memberCount, p.readyCount, p.majorityReady)
    val primary = WatchPartyText.primary(p.status, canStart, me?.ready == true, onMyBreak)
    Box(Modifier.fillMaxSize()) {
        PartyBackdrop(api.artwork.resolve(p.meta?.backdrop ?: p.meta?.artwork) ?: api.artwork.forItem(p.itemType, p.itemId, preferBackdrop = true))
        Row(
            Modifier.fillMaxSize().padding(start = 56.dp, end = 44.dp, top = 34.dp, bottom = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(36.dp),
        ) {
            Column(
                Modifier.weight(0.6f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RoomHeading(p, nowSec)
                RoomState(p, canStart, nowSec, note)
                RoomButtons(p, primary, canStart, me?.ready == true, onMyBreak, cooling, lobbyMuted, a)
            }
            RoomSide(p, Modifier.weight(0.4f))
        }
    }
}

@Composable
private fun RoomHeading(p: WatchParty, nowSec: Double) {
    val eyebrow = when (p.status) {
        "scheduled" -> "SCHEDULED WATCH PARTY"
        "playing" -> "● LIVE WATCH PARTY"
        "paused" -> "WATCH PARTY · PAUSED"
        else -> "WATCH PARTY · WAITING ROOM"
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(eyebrow, color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
        Text(p.title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val sub = listOfNotNull(
            p.meta?.subtitle?.takeIf { it.isNotBlank() && !p.title.contains(it) },
            "Hosted by ${if (p.isHost) "you" else p.hostProfile?.name ?: "someone"}",
        ).joinToString(" · ")
        Text(sub, color = SoulSyncColors.TextSoft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RoomState(p: WatchParty, canStart: Boolean, nowSec: Double, note: String?) {
    val headline = WatchPartyText.roomHeadline(
        p.status, p.memberCount, p.readyCount, p.scheduledFor, nowSec, p.livePosition, p.peeBreak?.profile?.name,
    )
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black.copy(alpha = 0.38f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(headline, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        WatchPartyText.roomHint(p.status, canStart, p.memberCount)?.let {
            Text(it, color = SoulSyncColors.TextSoft, fontSize = 14.sp)
        }
        val lt = p.lobbyTrack
        if (lt != null && WatchPartyText.isLobby(p.status)) {
            Text(
                "♪ Lobby music: ${lt.title}" + if (lt.artist.isNotBlank()) " · ${lt.artist}" else "",
                color = SoulSyncColors.AccentLight,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (note != null) Text(note, color = Color(0xFFFDE68A), fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RoomButtons(
    p: WatchParty,
    primary: WatchPartyText.Primary,
    canStart: Boolean,
    meReady: Boolean,
    onMyBreak: Boolean,
    cooling: Boolean,
    lobbyMuted: Boolean,
    a: RoomActions,
) {
    val first = remember { FocusRequester() }
    var landed by remember { mutableStateOf(false) }
    var mainFocused by remember { mutableStateOf(false) }
    var landedOnce by remember { mutableStateOf(false) }
    // focus lands on the one thing to do next when the room opens. when that
    // changes, only if the focus was on it or this device just pressed something
    // (WatchPartyText.refocusMain): never pulled onto Start from under a guest
    LaunchedEffect(primary) {
        val firstLanding = !landedOnce
        if (!WatchPartyText.refocusMain(firstLanding, mainFocused, System.currentTimeMillis() - a.ownPressAt())) return@LaunchedEffect
        landedOnce = true
        landed = false
        landFocus(first) { landed }
    }
    val startAt = PartyStartPoints.of(p.id) ?: p.meta?.startAt
    // a focused button that leaves (a guest's ready toggle when the majority goes,
    // the host's Start now at the 15-minute auto-open) took the focus with it: it goes
    // to the main button, or to Say something when the main button is Start
    val safe = remember { FocusRequester() }
    var columnHad by remember { mutableStateOf(false) }
    var lostNonce by remember { mutableStateOf(0) }
    val currentPrimary by androidx.compose.runtime.rememberUpdatedState(primary)
    LaunchedEffect(lostNonce) {
        if (lostNonce == 0) return@LaunchedEffect
        delay(80L)
        // the focus came back on its own (a move between two buttons): nothing was lost
        if (columnHad) return@LaunchedEffect
        landed = false
        landFocus(if (currentPrimary == WatchPartyText.Primary.START) safe else first) { columnHad }
    }
    // a focus group: its focus is "a button in here has it" for as long as one
    // does. without it the column read no focus for a moment on every move
    // between two buttons, the lost-focus rescue fired, and every arrow ended
    // back on Say something (stuck there, Dec 10)
    Column(
        Modifier
            .onFocusChanged { st ->
                if (columnHad && !st.hasFocus) lostNonce++
                columnHad = st.hasFocus
            }
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PartyTvButton(
                WatchPartyText.primaryLabel(primary, startAt, p.livePosition, p.scheduledFor, System.currentTimeMillis() / 1000.0),
                onClick = a.primary,
                primary = true,
                icon = if (primary == WatchPartyText.Primary.START || primary == WatchPartyText.Primary.JOIN) Icons.Default.PlayArrow else null,
                focusRequester = first,
                modifier = Modifier.onFocusChanged {
                    mainFocused = it.isFocused
                    if (it.isFocused) landed = true
                },
            )
            if (primary == WatchPartyText.Primary.WAIT_SCHEDULED) PartyTvButton("Start now", onClick = a.startNow, icon = Icons.Default.PlayArrow)
            // the host can still say they're ready; a guest's ready is the main button
            if (WatchPartyText.isLobby(p.status) && canStart && !p.isHost) {
                PartyTvButton(if (meReady) "Not ready yet" else "I'm ready", onClick = a.toggleReady, icon = if (meReady) Icons.Default.Check else null)
            }
            PartyTvButton("Say something", onClick = a.say, icon = Icons.Default.Chat, focusRequester = safe)
        }
        RoomSecondRow(p, onMyBreak, lobbyMuted, a)
        PartyReactionRow(enabled = !cooling, onReact = a.react)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (p.isMember) PartyTvButton("Leave the party", onClick = a.leave, danger = true)
            if (p.isHost) PartyTvButton("End for everyone", onClick = a.end, danger = true)
        }
    }
}

/** live: pause or resume for everyone and the break. waiting: the lobby music */
@Composable
private fun RoomSecondRow(p: WatchParty, onMyBreak: Boolean, lobbyMuted: Boolean, a: RoomActions) {
    val breakActive = p.peeBreak != null
    if (WatchPartyText.isLive(p.status)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // on my own break the main button is I'm back; the rest see what the server allows them
            if (!onMyBreak) {
                val (label, works) = WatchPartyText.pauseButton(p.status, p.peeBreak?.profile?.name, false, p.isHost, p.canControl)
                PartyTvButton(
                    label,
                    onClick = a.pauseResume,
                    enabled = works,
                    icon = if (p.status == "playing") Icons.Default.Pause else Icons.Default.PlayArrow,
                )
            }
            PartyTvButton(
                WatchPartyText.breakLabel(p.peeCooldownRemaining, breakActive),
                emoji = "🚽",
                onClick = a.takeBreak,
                enabled = WatchPartyText.breakEnabled(p.peeCooldownRemaining, breakActive),
            )
        }
    } else if (p.lobbyTrack != null && WatchPartyText.isLobby(p.status)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PartyTvButton(if (lobbyMuted) "Play lobby music" else "Mute lobby music", onClick = a.muteLobby)
            // the host's or an "anyone" room's: a ready majority's can_control comes and goes, and the button with it
            if (p.isHost || p.controlMode == "everyone") PartyTvButton("Shuffle lobby music", onClick = a.shuffleLobby, icon = Icons.Default.Shuffle)
        }
    }
}

/** who's here and the chat: shown, not focus stops (nothing to do with them) */
@Composable
private fun RoomSide(p: WatchParty, modifier: Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black.copy(alpha = 0.42f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "Who's here · ${p.memberCount}" + if (WatchPartyText.isLobby(p.status)) " · ${p.readyCount} ready" else "",
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        p.members.take(6).forEach { m ->
            val onBreak = p.peeBreak?.profileId == m.profileId
            PartyMemberLine(
                WatchPartyText.memberName(m.profile?.name, m.you),
                WatchPartyText.memberState(m.ready, m.status, m.isHost, onBreak),
                m.ready,
                onBreak,
            )
        }
        if (p.members.size > 6) Text("and ${p.members.size - 6} more", color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Text("Chat", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
        val lines = p.messages.filter { it.kind != "reaction" }.takeLast(5)
        if (lines.isEmpty()) {
            Text("Nothing yet. Say hi with Say something.", color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
        }
        lines.forEach { m -> PartyChatLine(m.profile?.name ?: "Someone", m.body, m.kind == "system") }
    }
}
