package net.ssync.app.player.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.app.player.ChoicePill
import net.ssync.app.player.FocusOnOpen
import net.ssync.app.player.LocalIsGuest
import net.ssync.app.player.LocalVisiting
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.PlayerNavPrefs
import net.ssync.app.player.TvPageEdge
import net.ssync.app.player.keptCard
import net.ssync.app.player.keptList
import net.ssync.app.player.musicIsOn
import net.ssync.app.player.rememberKept
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.PlayerApiClient
import net.ssync.player.social.Pending
import net.ssync.player.social.Person
import net.ssync.player.social.SocialOverview

internal const val SOCIAL_PLACE = "/player/social"

/** there's a Social page: MetaSync is connected, this profile may have friends, and you're at home */
@Composable
internal fun showsSocial(): Boolean = PlayerNavPrefs.social.value && musicIsOn() && !LocalIsGuest.current && !LocalVisiting.current

internal enum class SocialTab(val label: String) { FRIENDS("Friends"), MESSAGES("Messages"), CATALOG("Catalog"), FOLLOWING("Following") }

/** the room beside a page's things: a phone's 18, a tv's own edge is on the page already */
internal val SocialSide: Dp = 18.dp

/** friends on this server and on others, the playlists people published, and the ones you keep */
@Composable
internal fun SocialScreen(api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit, start: String? = null) {
    val tv = LocalIsTv.current
    val people = rememberSocialPeople(api)
    var tab by rememberKept("tab") { mutableStateOf(SocialTab.entries.firstOrNull { it.name.equals(start, ignoreCase = true) } ?: SocialTab.FRIENDS) }
    var adding by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    var held by remember { mutableStateOf(false) }
    var acted by remember { mutableStateOf(false) }
    if (tv) FocusOnOpen("social", first, holds = { held }, userActed = { acted })
    Column(
        Modifier.fillMaxSize().padding(start = if (tv) TvPageEdge - SocialSide else 0.dp).onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown) acted = true
            false
        },
    ) {
        // a tv has the small player up there: you and the button stand on the page instead
        if (tv) Text("Social", color = Color.White, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp, modifier = Modifier.padding(horizontal = SocialSide).padding(top = 30.dp, bottom = 12.dp))
        else SocialHead(people.data, onYou = { onNavigate(PlayerDestination.SocialProfile(it)) }, onAdd = { adding = true }.takeIf { people.data?.mayAsk == true })
        // four of them are wider than a small phone
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = SocialSide).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SocialTab.entries.forEach { t ->
                val on = t == tab
                val new = when (t) {
                    SocialTab.FRIENDS -> people.data?.incoming?.size ?: 0
                    SocialTab.MESSAGES -> Talks.unread.intValue
                    else -> 0
                }
                ChoicePill(
                    if (new == 0) t.label else "${t.label} · $new new", on,
                    if (on) Modifier.focusRequester(first).onFocusChanged { held = it.hasFocus } else Modifier,
                ) { tab = t }
            }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                SocialTab.FRIENDS -> FriendsTab(people, onAdd = { adding = true }, onNavigate = onNavigate)
                SocialTab.MESSAGES -> MessagesTab(api, onNavigate)
                SocialTab.CATALOG -> CatalogTab(api, onNavigate)
                SocialTab.FOLLOWING -> FollowingTab(api, onNavigate) { tab = SocialTab.CATALOG }
            }
        }
    }
    val you = people.data?.profile
    if (adding && you != null) AddFriendSheet(api, people, you, onDismiss = { adding = false }) {
        adding = false
        onNavigate(PlayerDestination.SocialProfile(it))
    }
}

/** you have a page, and there's a MetaSync to ask */
private val SocialOverview.mayAsk: Boolean get() = on && configured

@Composable
private fun SocialHead(data: SocialOverview?, onYou: (Person) -> Unit, onAdd: (() -> Unit)?) = Row(
    Modifier.fillMaxWidth().padding(horizontal = SocialSide, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Text("Social", color = Color.White, fontSize = 27.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp, modifier = Modifier.weight(1f))
    if (onAdd != null) SocialButton("Add friend", icon = Icons.Default.PersonAdd, onClick = onAdd)
    data?.profile?.takeIf { it.enabled }?.person?.let { you ->
        val dress = remember(you.template, you.accent) { ProfileDress.of(you.template, you.accent) }
        RingedFace(
            you, 44.dp, dress,
            Modifier.keptCard("you").clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Your page") { onYou(you) }, gap = 2.dp,
        )
    }
}

/** first on a tv: your own page, the code you give away, and the way to somebody new */
@Composable
private fun YouRow(data: SocialOverview, open: (Person) -> Unit, onAdd: () -> Unit) = Row(
    Modifier.padding(horizontal = SocialSide), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    data.profile?.takeIf { it.enabled }?.let { page ->
        val you = page.person
        val dress = remember(you.template, you.accent) { ProfileDress.of(you.template, you.accent) }
        val shape = RoundedCornerShape(18.dp)
        Row(
            Modifier.width(330.dp).keptCard("you").tvArtFocus(shape).clip(shape).background(SoulSyncColors.CardRaised)
                .clickable(role = Role.Button, onClickLabel = "Your page") { open(you) }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RingedFace(you, 52.dp, dress, gap = 2.dp, behind = SoulSyncColors.CardRaised)
            Column(Modifier.weight(1f)) {
                Text("Your page", color = Color.White, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (page.code.isBlank()) "@${you.handle}" else "Friend code ${page.code}",
                    color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    if (data.mayAsk) SocialButton("Find people", icon = Icons.Default.PersonAdd, main = true, onClick = onAdd)
}

/** how many cards stand beside each other */
private fun columns(width: Dp): Int = (width / 290.dp).toInt().coerceIn(1, 4)

@Composable
private fun FriendsTab(people: SocialPeople, onAdd: () -> Unit, onNavigate: (PlayerDestination) -> Unit) {
    val data = people.data
    if (data == null) {
        if (people.failed) Box(Modifier.padding(SocialSide)) { SocialNote("Couldn't load your friends", "Your server didn't answer. This tries again by itself.") }
        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = SoulSyncColors.Accent) }
        return
    }
    val now = rememberNow()
    val open: (Person) -> Unit = { onNavigate(PlayerDestination.SocialProfile(it)) }
    val write: (Person) -> Unit = { onNavigate(PlayerDestination.SocialTalk(it.handle, it)) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val across = columns(maxWidth)
        val tv = LocalIsTv.current
        LazyColumn(
            state = keptList("friends"),
            contentPadding = PaddingValues(top = 4.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (tv && data.on) item(key = "you") { YouRow(data, open, onAdd) }
            requests("Friend requests", data.incoming) { AnswerRow(it, people, open) }
            val listening = data.listening(now)
            if (listening.isNotEmpty()) item(key = "listening") { ListeningNow(listening, now, open) }
            when {
                data.friends.isNotEmpty() -> cards("Friends", "f", data.friends, across, now, open, write)
                !data.on -> item(key = "no page") {
                    SocialNote(
                        if (data.profile == null) "Make a page to have friends here" else "Your page is switched off",
                        if (data.profile == null) "You pick a name and what it shows. Then people on other SoulSync servers can find you, and you them."
                        else "Nobody finds you and nothing is shared. Friends you have keep your name.",
                        Modifier.padding(horizontal = SocialSide),
                    ) { SocialButton(if (data.profile == null) "Make your page" else "Edit your page", main = true) { onNavigate(PlayerDestination.SocialEdit) } }
                }
                data.trouble != null -> item(key = "trouble") {
                    SocialNote("Your friends can't be shown right now", "${data.trouble?.trimEnd('.')}.", Modifier.padding(horizontal = SocialSide))
                }
                else -> item(key = "nobody") {
                    SocialNote(
                        "No friends yet",
                        "Search for somebody, or swap friend codes. You see what they're playing when they share it.",
                        Modifier.padding(horizontal = SocialSide),
                        if (tv) null else ({ SocialButton("Add friend", icon = Icons.Default.PersonAdd, main = true, onClick = onAdd) }),
                    )
                }
            }
            if (data.household.isNotEmpty()) cards("In this house", "h", data.household, across, now, open)
            requests("Asked", data.outgoing) { TakeBackRow(it, "Cancel", people, open) }
            requests("Blocked", data.blocked) { TakeBackRow(it, "Unblock", people, null) }
        }
    }
}

@Composable
internal fun Heading(text: String) = Text(
    text, color = Color.White, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.padding(horizontal = SocialSide).padding(top = 8.dp),
)

private fun LazyListScope.cards(title: String, row: String, list: List<Person>, across: Int, now: Long, open: (Person) -> Unit, write: ((Person) -> Unit)? = null) {
    item(key = "$row head") { Heading(title) }
    items(list.chunked(across), key = { "$row ${it.first().handle}" }) { line ->
        Row(Modifier.padding(horizontal = SocialSide), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            line.forEach { p ->
                PersonCard(p, now, Modifier.weight(1f).keptCard("$row ${p.handle}"), onWrite = write?.takeIf { canWriteTo(p) }?.let { w -> { w(p) } }) { open(p) }
            }
            repeat(across - line.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

private fun LazyListScope.requests(title: String, list: List<Pending>, row: @Composable (Pending) -> Unit) {
    if (list.isEmpty()) return
    item(key = "$title head") { Heading(title) }
    items(list, key = { "$title ${it.id}" }) { row(it) }
}

/** who's listening this minute, across the top: their face, what it is, and one tap to their page */
@Composable
private fun ListeningNow(list: List<Person>, now: Long, open: (Person) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Heading("Listening now")
    LazyRow(contentPadding = PaddingValues(horizontal = SocialSide - 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(list, key = { it.handle }) { p ->
            val dress = remember(p.template, p.accent) { ProfileDress.of(p.template, p.accent) }
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier.width(104.dp).keptCard("now ${p.handle}").tvArtFocus(shape).clip(shape)
                    .clickable(role = Role.Button, onClickLabel = "Open their page") { open(p) }.padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                RingedFace(p, 74.dp, dress, Modifier.padding(bottom = 4.dp))
                Text(p.name, color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                p.presence?.takeIf { it.isOn(now) }?.let {
                    Text(it.title, color = SoulSyncColors.TextSoft, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        PlayingBars(SoulSyncColors.AccentLight, it.paused, Modifier.size(9.dp))
                        Text(if (it.paused) "Paused" else it.artist, color = SoulSyncColors.TextSecondary, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private val NAME = RoundedCornerShape(12.dp)

/** somebody in a line. [words]: for the name, which opens their page */
@Composable
internal fun PersonRow(
    person: Person, onOpen: (() -> Unit)?, modifier: Modifier = Modifier, under: String? = null, words: Modifier = Modifier, side: Dp = SocialSide, buttons: @Composable () -> Unit,
) = Row(
    modifier.fillMaxWidth().padding(start = side - 6.dp, end = side),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Row(
        // a ring, not the white of a button: that one hid the line under the name
        words.weight(1f).then(if (onOpen != null) Modifier.tvArtFocus(NAME).clip(NAME).clickable(role = Role.Button, onClickLabel = "Open their page", onClick = onOpen) else Modifier).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Face(person, 44.dp)
        Column {
            Text(person.name, color = Color.White, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(under ?: "@${person.handle}", color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { buttons() }
}

@Composable
private fun AnswerRow(it: Pending, people: SocialPeople, open: (Person) -> Unit) {
    val context = LocalContext.current
    val name = it.profile.name
    PersonRow(it.profile, onOpen = { open(it.profile) }) {
        val waits = people.busy != null
        SocialButton("Accept", main = true, enabled = !waits) { people.change("in ${it.id}", context, "You and $name are friends now.", { people.answer(it.id, "accept") }) }
        SocialButton("Decline", enabled = !waits) { people.change("in ${it.id}", context, null, { people.answer(it.id, "decline") }) }
    }
}

@Composable
private fun TakeBackRow(it: Pending, label: String, people: SocialPeople, open: ((Person) -> Unit)?) {
    val context = LocalContext.current
    PersonRow(it.profile, onOpen = open?.let { o -> { o(it.profile) } }) {
        SocialButton(label, enabled = people.busy == null, modifier = Modifier.widthIn(min = 84.dp)) { people.change("out ${it.id}", context, null, { people.takeBack(it.id) }) }
    }
}
