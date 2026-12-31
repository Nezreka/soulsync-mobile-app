package net.ssync.app.player.social

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.app.player.together.Field
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.social.ChatMessage
import net.ssync.player.social.Complaint
import net.ssync.player.social.SocialRules
import net.ssync.player.social.Tie

/** what a report is about */
internal sealed interface Reported {
    data class Somebody(val handle: String) : Reported
    /** newest first: what somebody just wrote is on top */
    data class Messages(val handle: String, val said: List<ChatMessage>) : Reported
    data class Playlist(val id: String, val name: String) : Reported
}

/** a conversation nobody wrote in yet: then it's about the person */
internal fun reportOf(handle: String, messages: List<ChatMessage>): Reported =
    messages.filter { it.isText && it.text.isNotBlank() }.asReversed().ifEmpty { null }?.let { Reported.Messages(handle, it) } ?: Reported.Somebody(handle)

private val Reported.who: String? get() = when (this) {
    is Reported.Somebody -> handle
    is Reported.Messages -> handle
    is Reported.Playlist -> null
}

/** a sheet that scrolls on a phone and leaves room for its keyboard */
@Composable
internal fun SheetPage(title: String, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = SocialSide).padding(bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Text(title, color = Color.White, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    content()
}

@Composable
internal fun Told(words: String) {
    if (words.isNotBlank()) Text(words, color = SoulSyncColors.TextSoft, fontSize = 14.sp, lineHeight = 20.sp)
}

private val ROW = RoundedCornerShape(14.dp)

/** a line that does one thing, and what happens then */
@Composable
internal fun ChoiceRow(title: String, help: String, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().tvArtFocus(ROW).clip(ROW).background(Color.White.copy(alpha = 0.06f)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(3.dp),
) {
    Text(title, color = Color.White, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
    Text(help, color = SoulSyncColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
}

private const val TELLS = "They can't see your page, ask to be friends or write to you. Nobody tells them."

/** report them, block them, or let them back */
@Composable
internal fun SafetyChoices(handle: String, people: SocialPeople, messages: Boolean, onReport: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    var sure by remember(handle) { mutableStateOf(false) }
    ChoiceRow(if (messages) "Report messages" else "Report @$handle", "Tell the people who run MetaSync that something isn't right.", onReport)
    // it's your page that blocks theirs
    val data = people.data?.takeIf { it.on } ?: return
    if (data.knows(handle) == Tie.BLOCKED) ChoiceRow("Unblock @$handle", "They can find you and ask to be friends again.") {
        data.blocked.firstOrNull { it.profile.handle == handle }?.let { p -> people.change("safety", context, "@$handle isn't blocked any more.", { people.takeBack(p.id) }, after = onDone) }
    } else ChoiceRow(if (sure) "Really block @$handle?" else "Block @$handle", if (sure) "If you're friends, that ends too." else TELLS) {
        if (sure) people.blocks(handle, context, onDone) else sure = true
    }
}

/** somebody's page: the way out of them */
@Composable
internal fun PersonSafety(handle: String, people: SocialPeople, api: PlayerApiClient, onDismiss: () -> Unit) {
    var reporting by remember(handle) { mutableStateOf(false) }
    if (reporting) return ReportSheet(Reported.Somebody(handle), people, api, onDismiss)
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        SheetPage("@$handle") { SafetyChoices(handle, people, messages = false, onReport = { reporting = true }, onDone = onDismiss) }
    }
}

/**
 * tells the people who run metasync. nobody can read a message but the two who
 * wrote, so the ones that go along are ticked first, one by one
 */
@Composable
internal fun ReportSheet(about: Reported, people: SocialPeople, api: PlayerApiClient, onDismiss: () -> Unit) {
    var rules by remember { mutableStateOf<SocialRules?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf(emptyList<String>()) }
    var picking by remember { mutableStateOf(about is Reported.Messages) }
    LaunchedEffect(api) {
        when (val r = api.social.rules()) {
            is Reply.Ok -> rules = r.data
            // a server from before there were reports
            is Reply.Refused -> problem = if (r.code == 404) "This needs a newer SoulSync on your server." else r.why()
            else -> problem = r.why()
        }
    }
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        val r = rules
        if (about is Reported.Messages && picking) PickMessages(about, picked, r?.messagesMost ?: 10, { picked = it }) { picking = false }
        else WhatIsWrong(about, r, problem, picked, people, api, onDismiss)
    }
}

/** the way on stands on top with a remote: under a long list nobody would find it */
@Composable
private fun PickMessages(about: Reported.Messages, picked: List<String>, most: Int, onPick: (List<String>) -> Unit, onNext: () -> Unit) {
    val tv = LocalIsTv.current
    val next: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SocialButton("Next", main = picked.isNotEmpty()) { if (picked.isNotEmpty()) onNext() }
            Text(if (picked.isEmpty()) "Pick up to $most" else "${picked.size} of up to $most", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
        }
    }
    Column(Modifier.padding(horizontal = SocialSide).padding(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Which messages?", color = Color.White, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
        Told("The people who run MetaSync see the ones you tick here and none of the others.")
        if (tv) next()
        LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(about.said, key = { it.id }) { m ->
                val on = m.id in picked
                Row(
                    Modifier.fillMaxWidth().tvArtFocus(ROW).clip(ROW).background(Color.White.copy(alpha = if (on) 0.12f else 0.05f))
                        .toggleable(on, role = Role.Checkbox) { if (it && picked.size < most) onPick(picked + m.id) else if (!it) onPick(picked - m.id) }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Tick(on)
                    Column(Modifier.weight(1f)) {
                        Text(if (m.mine) "You" else "@${about.handle}", color = SoulSyncColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
                        Text(m.text, color = Color.White, fontSize = 14.5.sp, lineHeight = 20.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (!tv) next()
    }
}

/** a dot that fills once it's chosen */
@Composable
private fun Tick(on: Boolean) = Box(
    Modifier.size(22.dp).clip(CircleShape).background(if (on) SoulSyncColors.Accent else Color.Transparent).border(1.5.dp, if (on) SoulSyncColors.Accent else Color.White.copy(alpha = 0.4f), CircleShape),
    contentAlignment = Alignment.Center,
) { if (on) Icon(Icons.Default.Check, contentDescription = null, tint = SoulSyncColors.OnAccent, modifier = Modifier.size(15.dp)) }

@Composable
private fun PickRow(words: String, on: Boolean, touch: Modifier, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().tvArtFocus(ROW).clip(ROW).then(touch).padding(horizontal = 8.dp, vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Tick(on)
    Text(words, color = Color.White, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
}

@Composable
private fun WhatIsWrong(about: Reported, rules: SocialRules?, problem: String?, ids: List<String>, people: SocialPeople, api: PlayerApiClient, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var block by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf<String?>(null) }
    val who = about.who
    // the button that led here is gone, or the reasons came after the panel looked for something to stand on
    val first = remember { FocusRequester() }
    if (LocalIsTv.current) LaunchedEffect(rules != null) {
        if (rules == null) return@LaunchedEffect
        delay(if (about is Reported.Messages) 80 else 300)
        runCatching { first.requestFocus() }
    }
    SheetPage(
        when (about) {
            is Reported.Somebody -> "Report @${about.handle}"
            is Reported.Messages -> if (ids.size == 1) "Report this message" else "Report ${ids.size} messages"
            is Reported.Playlist -> "Report this playlist"
        },
    ) {
        if (about is Reported.Playlist) Text(about.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Told("It goes to the people who run MetaSync. Whoever it's about isn't told.")
        problem?.let { Text(it, color = SoulSyncColors.Warning, fontSize = 13.5.sp, lineHeight = 19.sp) }
        if (rules == null) return@SheetPage
        Column {
            rules.reasons.forEachIndexed { i, it ->
                PickRow(it.words, reason == it.id, Modifier.selectable(reason == it.id, role = Role.RadioButton) { reason = it.id }, if (i == 0) Modifier.focusRequester(first) else Modifier)
            }
        }
        NoteLine(note, rules.noteMost) { note = it }
        if (who != null && people.data?.let { it.on && it.knows(who) != Tie.BLOCKED } == true)
            PickRow("Block @$who too", block, Modifier.toggleable(block, role = Role.Checkbox) { block = it })
        refused?.let { Text(it, color = SoulSyncColors.Warning, fontSize = 13.5.sp, lineHeight = 19.sp) }
        SocialButton(if (sending) "Sending…" else "Send report", main = reason != null) {
            val why = reason ?: return@SocialButton
            if (sending) return@SocialButton
            sending = true
            scope.launch {
                val said = api.social.run {
                    when (about) {
                        is Reported.Somebody -> reportPerson(about.handle, Complaint(why, note.trim()))
                        is Reported.Messages -> reportMessages(about.handle, ids, Complaint(why, note.trim()))
                        is Reported.Playlist -> reportPlaylist(about.id, Complaint(why, note.trim()))
                    }
                }
                sending = false
                if (said !is Reply.Ok) {
                    refused = said.why()
                    return@launch
                }
                context.says("Thanks. The people who run MetaSync will look at it.")
                if (block && who != null) people.blocks(who, context)
                onDismiss()
            }
        }
    }
}

/** typed right here on a phone, on a panel of its own with a remote */
@Composable
private fun NoteLine(note: String, most: Int, onChange: (String) -> Unit) {
    if (!LocalIsTv.current) return Field(note, "Anything to add?", most, Modifier.fillMaxWidth(), lines = 2, onChange = onChange)
    var typing by remember { mutableStateOf(false) }
    ChoiceRow("Anything to add?", note.ifBlank { "Nothing yet" }) { typing = true }
    if (typing) AdaptiveTvSheet(onDismissRequest = { typing = false }) {
        SheetPage("Anything to add?") {
            Field(note, "In your words", most, Modifier.fillMaxWidth(), send = { typing = false }, typing = true, onChange = onChange)
            SocialButton("Done", main = true) { typing = false }
        }
    }
}
