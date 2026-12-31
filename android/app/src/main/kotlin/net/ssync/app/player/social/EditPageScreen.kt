package net.ssync.app.player.social

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.app.player.FocusOnOpen
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.TvPageEdge
import net.ssync.app.player.keptList
import net.ssync.app.player.together.Field
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.social.OwnPage
import net.ssync.player.social.Person
import net.ssync.player.social.SavedPage

private val LINE = RoundedCornerShape(14.dp)
private val PANEL = RoundedCornerShape(20.dp)

/** without a picture a face is one of these (soulsync webui social/-profile-editor.tsx) */
private val FACES = listOf("#e5484d", "#f76b15", "#ffc53d", "#46a758", "#12a594", "#0090ff", "#6e56cf", "#d6409f", "#8b8d98", "#5d6b7a")

/** who can find you, as it's sent, and what it means */
private val SEEN_BY = listOf(
    Triple("public", "Everybody", "They can search for you and see your page."),
    Triple("code_only", "People with your friend code", "A search doesn't find you."),
    Triple("friends_only", "Only friends", "Nobody else sees your page."),
)

private fun mostHelp(listening: String): String = when (listening) {
    "shared" -> "What you play is counted together with the rest of the house, so it isn't sent as yours. A Last.fm or ListenBrainz of your own keeps it apart."
    "household" -> "Your artists, albums and songs of the last 30 days and 6 months, with what profiles without an account of their own play."
    else -> "Your artists, albums and songs of the last 30 days and 6 months. It's what a match is worked out from."
}

/** what a save came to, said plainly */
internal fun SavedPage.words(on: Boolean): String = when {
    sent && !on -> "Saved. Nothing is shared any more."
    sent && lookWaits -> "Saved. MetaSync doesn't know page looks yet, so other servers show the default one until it does."
    sent -> "Saved."
    code == "metasync_not_configured" -> "Saved for this house. MetaSync isn't set up on your server, so nobody else sees it."
    else -> "Saved here, but not on MetaSync yet: ${message.ifBlank { "it didn't answer" }.trimEnd('.')}. SoulSync tries again once a day."
}

/**
 * your own page, made or changed: what it says, how it looks, who sees it. it
 * shows at once and is only kept with Save. what isn't saved waits for you.
 */
@Composable
internal fun EditPageScreen(api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit) {
    val tv = LocalIsTv.current
    val people = rememberSocialPeople(api, again = false)
    val data = people.data
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    var held by remember { mutableStateOf(false) }
    var acted by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val list = keptList("edit page")
    if (tv && data != null) FocusOnOpen("edit page", first, holds = { held }, userActed = { acted })
    // somebody who makes a page wants it seen
    val base = data?.profile?.let { if (it.color.isBlank()) it.copy(color = FACES[5]) else it } ?: OwnPage(enabled = true, color = FACES[5])
    val now = people.draft ?: base
    val dirty = now != base || data?.profile == null
    val set: ((OwnPage) -> OwnPage) -> Unit = { change -> people.draft = change(people.draft ?: base) }
    val save = {
        val problem = now.problem
        if (problem != null) context.says(problem)
        else people.change("save page", context, call = { people.save(now).also { r -> if (r is Reply.Ok) context.says(r.data.words(now.enabled)) } })
    }
    Column(
        Modifier.fillMaxSize().then(if (tv) Modifier.padding(start = TvPageEdge - SocialSide) else Modifier.imePadding()).onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown) acted = true
            false
        },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = SocialSide).padding(top = if (tv) 30.dp else 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                if (data != null && data.profile == null) "Make your page" else "Your page", color = Color.White, fontSize = if (tv) 30.sp else 25.sp, lineHeight = 34.sp,
                fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp, maxLines = 1, modifier = if (tv) Modifier else Modifier.weight(1f),
            )
            if (data != null) {
                // never switched off, only quiet: a remote standing on it would fall off the page
                SocialButton(
                    if (people.busy == "save page") "Saving…" else "Save", Modifier.focusRequester(first).onFocusChanged { held = it.hasFocus }, main = dirty,
                ) { if (dirty) save() else context.says("Nothing has changed.") }
                if (people.draft != null && now != base) SocialButton("Discard") {
                    if (tv) first.requestFocus()
                    people.draft = null
                }
            }
        }
        if (data == null) {
            if (people.failed) Box(Modifier.padding(SocialSide)) { SocialNote("Couldn't load your page", "Your server didn't answer. Go back and try again in a moment.") }
            else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = SoulSyncColors.Accent) }
            return@Column
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val wide = maxWidth >= 760.dp
            Row(Modifier.fillMaxSize().padding(horizontal = SocialSide), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                LazyColumn(
                    Modifier.weight(1f).widthIn(max = 640.dp), state = list,
                    contentPadding = PaddingValues(top = 4.dp, bottom = 130.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (!wide) item(key = "preview") { Preview(now) }
                    item(key = "you") { AboutYou(now, set) }
                    item(key = "seen") { WhatTheySee(now, data.listening, set) }
                    item(key = "look") { LookPicker(now, set) }
                    if (now.code.isNotBlank()) item(key = "code") { CodePanel(now.code, people) }
                    if (data.profile != null) item(key = "delete") { DeletePanel { leaving = true } }
                }
                if (wide) Column(Modifier.width(if (tv) 300.dp else 340.dp).padding(top = 4.dp)) { Preview(now) }
            }
        }
    }
    if (leaving) DeletePageSheet(data?.profile?.handle.orEmpty(), people, onGone = {
        // the button that opened this goes with the page
        if (tv) first.requestFocus()
        leaving = false
        scope.launch { list.scrollToItem(0) }
        context.says("Your page is deleted.")
    }) { leaving = false }
}

/** the top of your page as others will see it */
@Composable
private fun Preview(page: OwnPage) {
    val dress = remember(page.template, page.accent) { ProfileDress.of(page.template, page.accent) }
    val look = dress.look
    val who = page.tidy.person.let { if (it.name == "@") it.copy(displayName = "Your name") else it }
    Box(Modifier.fillMaxWidth().clip(PANEL).background(look.scrim).semantics(mergeDescendants = true) { contentDescription = "Preview of your page" }) {
        LookBanner(look, false, Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 74.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RingedFace(who, 82.dp, dress, gap = 0.dp, behind = look.scrim)
            Text(who.name, color = look.bannerInk, fontFamily = look.head, fontWeight = look.headWeight, fontSize = 26.sp, lineHeight = 31.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("@${who.handle.ifBlank { "yourname" }}", color = look.bannerInk.copy(alpha = 0.86f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (who.bio.isNotBlank()) Text(who.bio, color = look.bannerInk, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EditPanel(title: String, content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(PANEL).background(Color.White.copy(alpha = 0.05f)).padding(vertical = 16.dp, horizontal = 10.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Text(title, color = Color.White, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 4.dp))
    content()
}

@Composable
private fun Label(text: String, help: String? = null, modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(text, color = Color.White, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    if (help != null) Text(help, color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
}

/** the whole line is the switch */
@Composable
private fun SwitchLine(label: String, help: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().tvArtFocus(LINE).clip(LINE).toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(horizontal = 8.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    Label(label, help, Modifier.weight(1f))
    Switch(checked = on, onCheckedChange = null, enabled = enabled)
}

@Composable
private fun DeletePanel(onAsk: () -> Unit) = EditPanel("Delete your page") {
    Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("For a while you can also switch \"Show my page\" off. Then nobody finds you, and everything stays as it is.", color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
        SocialButton("Delete my page", onClick = onAsk)
    }
}

/** words of yours: typed right here on a phone, on a panel of their own with a remote */
@Composable
private fun WordsLine(
    label: String, value: String, placeholder: String, most: Int, modifier: Modifier = Modifier, help: String? = null, lines: Int = 1, capitals: Boolean = true, onChange: (String) -> Unit,
) {
    if (!LocalIsTv.current) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label(label)
            Field(value, placeholder, most, Modifier.fillMaxWidth(), lines = lines, capitals = capitals, onChange = onChange)
            if (help != null) Text(help, color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
        return
    }
    var typing by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().tvArtFocus(LINE).clip(LINE).clickable(role = Role.Button, onClickLabel = "Change it") { typing = true }.padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Label(label, help, Modifier.weight(1f))
        Text(
            value.ifBlank { placeholder }, color = if (value.isBlank()) SoulSyncColors.TextSecondary else Color.White,
            fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp),
        )
    }
    if (typing) AdaptiveTvSheet(onDismissRequest = { typing = false }) {
        Column(Modifier.padding(horizontal = SocialSide).padding(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(label, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Field(value, placeholder, most, Modifier.fillMaxWidth(), send = { typing = false }, typing = true, capitals = capitals, onChange = onChange)
            if (help != null) Text(help, color = SoulSyncColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
            SocialButton("Done", main = true) { typing = false }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AboutYou(page: OwnPage, set: ((OwnPage) -> OwnPage) -> Unit) = EditPanel("About you") {
    val tv = LocalIsTv.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val above = remember { FocusRequester() }
    SwitchLine("Show my page", "Off, nobody finds you and nothing is shared. Friends you have keep your name.", page.enabled) { on -> set { it.copy(enabled = on) } }
    WordsLine("Name", page.displayName, "Your name", OwnPage.NAME_MAX) { words -> set { it.copy(displayName = words) } }
    WordsLine(
        "@handle", page.handle, "yourname", OwnPage.HANDLE_MAX, help = "3 to 24 lowercase letters or numbers. A dot, dash or underscore can go in between.", capitals = false,
    ) { words -> set { it.copy(handle = words.lowercase()) } }
    WordsLine("Bio", page.bio, "A line or two about you", OwnPage.BIO_MAX, Modifier.focusRequester(above), "${page.bio.length} of ${OwnPage.BIO_MAX}", lines = if (tv) 1 else 3) { words -> set { it.copy(bio = words) } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { photo ->
        if (photo != null) scope.launch {
            val made = pagePicture(context, photo)
            if (made == null) context.says("That picture can't be read. Try another one.") else set { it.copy(avatar = made) }
        }
    }
    Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // a tv has no photos of yours
        Label("Picture", if (tv) "Pick one on your phone or in the web player." else "It's cut to a square and made small.")
        if (!tv || page.avatar.isNotBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!tv) SocialButton("Choose a picture") { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            if (page.avatar.isNotBlank()) SocialButton("Remove it") {
                // the button goes with the picture
                if (tv) above.requestFocus()
                set { it.copy(avatar = "") }
            }
        }
        if (page.avatar.isBlank()) {
            Text("Colour without a picture", color = SoulSyncColors.TextSoft, fontSize = 13.sp)
            Dots(FACES.map { Dot(it, colourOf(it) ?: Color.Gray, "Colour $it", it.equals(page.color, ignoreCase = true)) }) { hex -> set { it.copy(color = hex) } }
        }
    }
}

private class Dot(val id: String, val color: Color, val label: String, val on: Boolean)

@Composable
private fun Dots(dots: List<Dot>, onPick: (String) -> Unit) = Row(
    Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp, horizontal = 3.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    dots.forEach { dot ->
        Box(
            Modifier.size(38.dp).tvArtFocus(CircleShape).clip(CircleShape).background(dot.color)
                .then(if (dot.on) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
                .selectable(dot.on, role = Role.RadioButton) { onPick(dot.id) }.semantics { contentDescription = dot.label },
            contentAlignment = Alignment.Center,
        ) {
            if (dot.on) Icon(Icons.Default.Check, contentDescription = null, tint = if (ProfileDress.contrast(Color.White, dot.color) >= 2.4f) Color.White else Color.Black, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun WhatTheySee(page: OwnPage, listening: String, set: ((OwnPage) -> OwnPage) -> Unit) = EditPanel("What people see") {
    Label("Who can find you", modifier = Modifier.padding(horizontal = 8.dp))
    SEEN_BY.forEach { (id, label, help) ->
        val on = page.visibility == id
        Row(
            Modifier.fillMaxWidth().tvArtFocus(LINE).clip(LINE).background(if (on) SoulSyncColors.Accent.copy(alpha = 0.14f) else Color.Transparent)
                .selectable(on, role = Role.RadioButton) { set { it.copy(visibility = id) } }.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Label(label, help, Modifier.weight(1f))
            Box(Modifier.size(22.dp)) { if (on) Icon(Icons.Default.Check, contentDescription = null, tint = SoulSyncColors.AccentLight) }
        }
    }
    SwitchLine("What I'm playing", "Live, as you play it. A private session is never shown.", page.showsPlaying) { on -> set { it.copy(showsPlaying = on) } }
    val shared = listening == "shared"
    SwitchLine("What I play most", mostHelp(listening), page.showsMost && !shared, enabled = !shared) { on -> set { it.copy(showsMost = on) } }
    SwitchLine("My playlists", "The ones you published to the catalog. Friends can follow them from your page.", page.showsPlaylists) { on -> set { it.copy(showsPlaylists = on) } }
}

@Composable
private fun LookPicker(page: OwnPage, set: ((OwnPage) -> OwnPage) -> Unit) = EditPanel("How it looks") {
    val picked = ProfileLook.of(page.template)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 5.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ProfileLook.entries.forEach { look ->
            val on = look == picked
            Column(
                Modifier.width(148.dp).tvArtFocus(LINE).clip(LINE).background(if (on) SoulSyncColors.Accent.copy(alpha = 0.14f) else Color.Transparent)
                    .selectable(on, role = Role.RadioButton) { set { it.copy(template = look.id) } }.padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(78.dp).clip(RoundedCornerShape(10.dp))) {
                    Image(painterResource(look.small), contentDescription = null, contentScale = ContentScale.Crop, alignment = BiasAlignment(look.focusX * 2 - 1, 0f), modifier = Modifier.fillMaxSize())
                    if (on) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(SoulSyncColors.Accent), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = SoulSyncColors.OnAccent, modifier = Modifier.size(16.dp))
                    }
                }
                Text(look.title, color = Color.White, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(look.about, color = SoulSyncColors.TextSecondary, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, modifier = Modifier.heightIn(min = 30.dp))
            }
        }
    }
    Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label("Accent colour", if (picked == ProfileLook.MONO) "Mono stays black and white." else "Buttons, bars and small details take it.")
        if (picked != ProfileLook.MONO) {
            val own = ProfileAccent.entries.none { it.id == page.accent }
            Dots(
                listOf(Dot("", picked.accent, "The look's own colour", own)) +
                    ProfileAccent.entries.map { Dot(it.id, if (picked.light) it.light else it.dark, it.title(picked.light), it.id == page.accent) },
            ) { id -> set { it.copy(accent = id.ifEmpty { null }) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodePanel(code: String, people: SocialPeople) = EditPanel("Your friend code") {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var sure by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(code, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp, maxLines = 1)
        Text("Give it to somebody and they can ask to be your friend. A new code makes the old one useless, your friends stay.", color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!LocalIsTv.current) {
                SocialButton("Copy", icon = Icons.Default.ContentCopy) {
                    clipboard.setText(AnnotatedString(code))
                    context.says("Copied.")
                }
                SocialButton("Share", icon = Icons.Default.Share) { context.sendCode(code) }
            }
            SocialButton(if (sure) "Really a new code?" else "New code") {
                if (sure) people.change("new code", context, "New friend code. The old one no longer finds you.", { people.newCode() }) { sure = false } else sure = true
            }
        }
    }
}
