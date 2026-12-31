package net.ssync.app.player.social

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.app.player.together.Field
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.social.OwnPage
import net.ssync.player.social.Person
import net.ssync.player.social.Tie

/** one box takes a name or a code: a code is always SS-XXXX-XXXX. however it was typed, this is how it's written */
internal fun friendCode(typed: String): String? =
    CODE.matchEntire(typed.trim())?.destructured?.let { (a, b) -> "SS-$a-$b".uppercase() }

private val CODE = Regex("(?i)ss[- ]?([a-z0-9]{4})[- ]?([a-z0-9]{4})")

/** find somebody by name, or by the code they gave you. yours to give is right there too */
@Composable
internal fun AddFriendSheet(api: PlayerApiClient, people: SocialPeople, you: OwnPage, onDismiss: () -> Unit, onOpen: (Person) -> Unit) {
    val context = LocalContext.current
    var typed by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Person>?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val code = friendCode(typed)
    // on a tv the keyboard covers half the panel. done with it, the remote stands on what was found
    val tv = LocalIsTv.current
    val keyboard = LocalSoftwareKeyboardController.current
    val first = remember { FocusRequester() }
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(done, found, code) {
        if (!done || (code == null && found.isNullOrEmpty())) return@LaunchedEffect
        delay(80)
        runCatching { first.requestFocus() }
        done = false
    }
    LaunchedEffect(typed) {
        val words = typed.trim().removePrefix("@")
        note = null
        found = null
        if (words.length < 2 || friendCode(typed) != null) return@LaunchedEffect
        delay(400)
        when (val r = api.social.search(words)) {
            is Reply.Ok -> found = r.data.distinctBy { it.handle }
            else -> note = r.why()
        }
    }
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 2.dp).padding(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(if (tv) "Find people" else "Add a friend", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = SocialSide))
            Field(typed, "A name, @handle or friend code", 60, Modifier.fillMaxWidth().padding(horizontal = SocialSide), send = if (tv) ({ keyboard?.hide(); done = true }) else null, typing = true) {
                typed = it
                done = false
            }
            if (code != null) SocialButton("Send a request to this code", Modifier.padding(horizontal = SocialSide).focusRequester(first), main = true, enabled = people.busy == null) {
                people.change("code", context, "Request sent.", { people.askByCode(code) }, after = onDismiss)
            }
            note?.let { Text(it, color = SoulSyncColors.Warning, fontSize = 13.5.sp, modifier = Modifier.padding(horizontal = SocialSide)) }
            found?.let { list ->
                if (list.isEmpty()) Text("Nobody by that name. People who only go by their code don't show up here.", color = SoulSyncColors.TextSoft, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = SocialSide))
                LazyColumn(Modifier.heightIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(list, key = { _, p -> p.handle }) { i, p -> FoundRow(p, people, if (i == 0) Modifier.focusRequester(first) else Modifier, onOpen) }
                }
            }
            if (typed.isBlank()) YourCode(you)
        }
    }
}

@Composable
private fun FoundRow(p: Person, people: SocialPeople, name: Modifier, onOpen: (Person) -> Unit) {
    val context = LocalContext.current
    val tie = if (p.you) Tie.YOU else people.data?.knows(p.handle) ?: Tie.NONE
    PersonRow(p, onOpen = { onOpen(p) }, under = listOf("@${p.handle}", p.bio).filter { it.isNotBlank() }.joinToString(" · "), words = name) {
        when (tie) {
            Tie.NONE -> SocialButton("Add", main = true, enabled = people.busy == null) { people.change("add ${p.handle}", context, "Asked @${p.handle}.", { people.ask(p.handle) }) }
            Tie.YOU -> Said("You")
            Tie.HOUSE -> Said("Lives here")
            Tie.FRIEND -> Said("Friends")
            Tie.BLOCKED -> Said("Blocked")
            Tie.ASKED -> Said("Asked")
            Tie.ASKS -> Said("Wants to be friends")
        }
    }
}

@Composable
private fun Said(word: String) = Text(word, color = SoulSyncColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun YourCode(you: OwnPage) {
    if (you.code.isBlank()) return
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = SocialSide).clip(shape).background(Color.White.copy(alpha = 0.05f)).border(1.dp, Color.White.copy(alpha = 0.08f), shape).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Or give them your code", color = SoulSyncColors.TextSoft, fontSize = 13.5.sp)
        Text(you.code, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp, maxLines = 1)
        // read off a tv, sent on from a phone
        if (!LocalIsTv.current) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SocialButton("Copy", icon = Icons.Default.ContentCopy) {
                clipboard.setText(AnnotatedString(you.code))
                context.says("Copied.")
            }
            SocialButton("Share", icon = Icons.Default.Share) { context.sendCode(you.code) }
        }
    }
}
