package net.ssync.app.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.onPreviewKeyEvent
import net.ssync.player.MediaKeys
import net.ssync.player.WatchParty

/**
 * the tv player's Party pill and the panel it opens, kept out of the player's
 * own functions (they sit near the shield's method size limit). closing puts
 * the focus back on the pill first: the controls stay up while it's open.
 */
internal class TvPartyPill {
    var open by mutableStateOf(false)
        private set
    val focus = FocusRequester()

    fun show() {
        open = true
    }

    fun close() {
        runCatching { focus.requestFocus() }
        open = false
    }
}

/** what the in-video party panel does, made by the player's party layer */
internal class TvPartyPanelActions(
    val pauseResume: () -> Unit,
    val takeBreak: () -> Unit,
    val react: (String) -> Unit,
    val say: () -> Unit,
    val toggleReactions: () -> Unit,
    val leave: () -> Unit,
    val close: () -> Unit,
)

/**
 * the party's remote while the video plays: the player's "Party" pill opens
 * it at the side. pause or resume for everyone, a break, the reactions, a
 * chat message, hiding reactions, leaving; who's here and the latest chat
 * under them. focus starts on the first button; Back closes it.
 */
@Composable
internal fun TvPartyPanel(
    party: WatchParty?,
    resumeIn: Int?,
    muted: Boolean,
    cooling: Boolean,
    a: TvPartyPanelActions,
    /** the panel is its own window: play/pause on the remote goes on to the player */
    onMediaKey: (android.view.KeyEvent) -> Boolean = { false },
) {
    var confirmLeave by remember { mutableStateOf(false) }
    AdaptiveTvSheet(onDismissRequest = a.close, containerColor = SoulSyncColors.Panel2, panelWidth = 470.dp) {
        val first = remember { FocusRequester() }
        var landed by remember { mutableStateOf(false) }
        // the first focus, and again when my break has really started (the break button
        // greys out under the focus; "I'm back, resume" takes over at the top). a refused
        // break (the cooldown) leaves the focus where it is
        val me = party?.members?.firstOrNull { it.you }
        val onMyBreak = party?.peeBreak != null && me?.profileId == party?.peeBreak?.profileId
        var landNonce by remember { mutableStateOf(0) }
        LaunchedEffect(onMyBreak) { if (onMyBreak) landNonce++ }
        LaunchedEffect(landNonce) {
            landed = false
            landFocus(first) { landed }
        }
        val panelActions = remember(a) {
            TvPartyPanelActions(
                pauseResume = a.pauseResume,
                takeBreak = a.takeBreak,
                react = a.react,
                say = a.say,
                toggleReactions = a.toggleReactions,
                leave = { confirmLeave = true },
                close = a.close,
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { ev -> MediaKeys.isPlayPauseKey(ev.nativeKeyEvent.keyCode) && onMediaKey(ev.nativeKeyEvent) }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Watch party", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            val p = party
            if (p == null) {
                Text("Connecting to the room…", color = SoulSyncColors.TextSoft, fontSize = 14.sp)
                PartyTvButton("Close", onClick = a.close, primary = true, focusRequester = first, modifier = Modifier.onFocusChanged { if (it.isFocused) landed = true })
                return@Column
            }
            Text(panelStatus(p, resumeIn), color = SoulSyncColors.TextSoft, fontSize = 14.sp)
            PanelButtons(p, muted, cooling, panelActions, first) { landed = true }
            PanelPeople(p)
        }
    }
    if (confirmLeave) {
        ConfirmSheet(
            title = "Leave the watch party?",
            body = "The video keeps playing here, on its own. You can join again from Watching Now.",
            confirm = "Leave",
            onCancel = { confirmLeave = false },
            onConfirm = {
                confirmLeave = false
                a.leave()
            },
        )
    }
}

private fun panelStatus(p: WatchParty, resumeIn: Int?): String = when {
    resumeIn != null -> "Resuming for everyone in $resumeIn…"
    p.peeBreak != null -> "${p.peeBreak?.profile?.name ?: "Someone"} is on a break. The video waits for them."
    p.status == "paused" -> "Paused for everyone at ${WatchPartyText.clock(p.livePosition)}"
    else -> "Watching together · ${WatchingNowText.viewers(p.memberCount)}"
}

@Composable
private fun PanelButtons(
    p: WatchParty,
    muted: Boolean,
    cooling: Boolean,
    a: TvPartyPanelActions,
    first: FocusRequester,
    onLanded: () -> Unit,
) {
    val me = p.members.firstOrNull { it.you }
    val breakActive = p.peeBreak != null
    val onMyBreak = breakActive && me?.profileId == p.peeBreak?.profileId
    val wide = Modifier.fillMaxWidth()
    val (pauseWords, pauseWorks) = WatchPartyText.pauseButton(p.status, p.peeBreak?.profile?.name, onMyBreak, p.isHost, p.canControl)
    PartyTvButton(
        pauseWords,
        onClick = a.pauseResume,
        primary = true,
        enabled = pauseWorks,
        icon = if (p.status == "playing" && !onMyBreak) Icons.Default.Pause else Icons.Default.PlayArrow,
        focusRequester = first,
        modifier = wide.onFocusChanged { if (it.isFocused) onLanded() },
    )
    PartyTvButton(
        WatchPartyText.breakLabel(p.peeCooldownRemaining, breakActive),
        emoji = "🚽",
        onClick = a.takeBreak,
        enabled = WatchPartyText.breakEnabled(p.peeCooldownRemaining, breakActive),
        modifier = wide,
    )
    // two rows of three: the panel is narrower than the room
    WatchPartyText.REACTIONS.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (emoji, word) ->
                PartyTvButton(word, onClick = { a.react(emoji) }, enabled = !cooling, emoji = emoji, modifier = Modifier.weight(1f))
            }
        }
    }
    PartyTvButton("Say something", onClick = a.say, icon = Icons.Default.Chat, modifier = wide)
    PartyTvButton(if (muted) "Show reactions and chat" else "Hide reactions and chat", onClick = a.toggleReactions, modifier = wide)
    PartyTvButton("Leave the party", onClick = a.leave, danger = true, modifier = wide)
}

/** who's here and the last few chat lines: shown, not focus stops */
@Composable
private fun PanelPeople(p: WatchParty) {
    Spacer(Modifier.height(4.dp))
    Text("Who's here · ${p.memberCount}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
    p.members.take(8).forEach { m ->
        val onBreak = p.peeBreak?.profileId == m.profileId
        PartyMemberLine(WatchPartyText.memberName(m.profile?.name, m.you), WatchPartyText.memberState(m.ready, m.status, m.isHost, onBreak), m.ready, onBreak)
    }
    val lines = p.messages.filter { it.kind == "chat" || it.kind == "system" }.takeLast(4)
    if (lines.isNotEmpty()) {
        Text("Chat", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
        lines.forEach { m -> PartyChatLine(m.profile?.name ?: "Someone", m.body, m.kind == "system") }
    }
}

/** a chat line from the video: the typing prompt, then the post */
@Composable
internal fun PartyChatPrompt(
    partyId: String,
    api: net.ssync.player.PlayerApiClient,
    /** the party layer's scope: this prompt's own goes with it the moment Send closes it */
    scope: kotlinx.coroutines.CoroutineScope,
    onDone: () -> Unit,
    onSent: (Int) -> Unit,
) {
    TvPartyTextPrompt(
        title = "Say something to the room",
        initial = "",
        placeholder = "Message",
        done = "Send",
        onDone = { text ->
            onDone()
            if (text.isNotBlank()) scope.launch {
                val r = api.postWatchPartyChat(partyId, "chat", text)
                if (r is net.ssync.player.MusicApiResult.Success) onSent(r.data.id)
            }
        },
        onCancel = onDone,
    )
}

/** the credits card's Leave on a tv: it takes the focus as it shows, or no arrow reached it. Keep watching puts the card away */
@Composable
internal fun CreditsLeaveTv(onLeave: () -> Unit, onStay: () -> Unit) {
    val leave = remember { FocusRequester() }
    var landed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { landFocus(leave) { landed } }
    PartyTvButton(
        "Leave the party",
        onClick = onLeave,
        primary = true,
        focusRequester = leave,
        modifier = Modifier.padding(top = 6.dp).onFocusChanged { if (it.isFocused) landed = true },
    )
    PartyTvButton("Keep watching", onClick = onStay)
}
