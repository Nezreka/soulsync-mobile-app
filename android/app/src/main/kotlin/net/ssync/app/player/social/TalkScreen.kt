package net.ssync.app.player.social

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.app.player.FocusOnOpen
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.ReviewTextField
import net.ssync.app.player.TvPageEdge
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.PlayerApiClient
import net.ssync.player.social.ChatMessage
import net.ssync.player.social.Conversation
import net.ssync.player.social.OutState
import net.ssync.player.social.Person
import net.ssync.player.social.TalkLine
import net.ssync.player.social.daysAgo
import net.ssync.player.social.linesOf
import net.ssync.player.social.onlyEmoji
import net.ssync.player.social.pieces

/**
 * one friend, and what you wrote to each other. it stays readable when the
 * friendship ends or messages are turned off, only writing stops then.
 * [covered]: a film or the big player is over it, so nobody reads this
 */
@Composable
internal fun TalkScreen(handle: String, seed: Person?, api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit, covered: () -> Boolean = { false }) {
    val tv = LocalIsTv.current
    val talk = remember(api, handle) { Talks.of(api).with(handle).also { it.opened() } }
    WhileInFront(talk, every = Talks.TALK_MS) {
        talk.load()
        if (!covered()) talk.read()
        true
    }
    val people = rememberSocialPeople(api)
    val friend = people.data?.friends?.firstOrNull { it.handle == handle }
    val said = talk.said
    val person = said?.person?.person ?: friend ?: seed ?: Person(handle)
    var about by remember { mutableStateOf(false) }
    val buttons = remember { FocusRequester() }
    val page: () -> Unit = { onNavigate(PlayerDestination.SocialProfile(friend ?: person)) }
    if (!tv) KeyboardMakesRoom()
    Column(
        Modifier.fillMaxSize().then(if (tv) Modifier.padding(start = TvPageEdge - SocialSide, end = 12.dp, bottom = 22.dp) else Modifier.statusBarsPadding().overKeyboard()),
    ) {
        Head(person, friend, tv, onPage = page, onAbout = { about = true }.takeIf { said != null })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                said != null -> Lines(talk, said, person) { runCatching { buttons.requestFocus() } }
                talk.problem != null -> Box(Modifier.padding(SocialSide)) { SocialNote("This conversation can't be opened", talk.problem.orEmpty()) }
                else -> CircularProgressIndicator(color = SoulSyncColors.Accent, modifier = Modifier.align(Alignment.Center))
            }
        }
        if (said != null) {
            val why = said.whyNot
            (why ?: said.words)?.let {
                Text(
                    it, color = SoulSyncColors.TextSoft, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = SocialSide, vertical = 8.dp),
                )
            }
            if (tv) TvButtons(talk, said, why == null, buttons, onPage = page, onAbout = { about = true })
            else if (why == null) Composer(talk, said.most)
        }
    }
    var reporting by remember { mutableStateOf<Reported?>(null) }
    if (about && said != null) About(talk, said, person.name, people, onReport = { reporting = reportOf(handle, talk.messages); about = false }) { about = false }
    reporting?.let { ReportSheet(it, people, api) { reporting = null } }
}

// ── who it is ────────────────────────────────────────────────────────────

@Composable
private fun Head(person: Person, friend: Person?, tv: Boolean, onPage: () -> Unit, onAbout: (() -> Unit)?) {
    val back = LocalOnBackPressedDispatcherOwner.current
    val now = rememberNow()
    val live = friend?.presence?.takeIf { it.isOn(now) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (tv) SocialSide else 6.dp).padding(top = if (tv) 26.dp else 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 4.dp),
    ) {
        if (!tv) RoundButton(Icons.AutoMirrored.Filled.ArrowBack, "Back") { back?.onBackPressedDispatcher?.onBackPressed() }
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                .then(if (tv) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Open their page", onClick = onPage).padding(vertical = 4.dp, horizontal = 4.dp)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Face(person, if (tv) 52.dp else 40.dp)
            Column(Modifier.weight(1f)) {
                Text(person.name, color = Color.White, fontSize = if (tv) 24.sp else 16.5.sp, lineHeight = if (tv) 30.sp else 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (live != null) PresenceLine(live, now, SoulSyncColors.TextSoft, SoulSyncColors.AccentLight)
                else Text("@${person.handle}", color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!tv && onAbout != null) RoundButton(Icons.Default.Info, "About this conversation", onAbout)
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(Color.White.copy(alpha = 0.07f)))
}

@Composable
private fun RoundButton(icon: ImageVector, what: String, onClick: () -> Unit) = Box(
    Modifier.size(46.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = what, onClick = onClick), contentAlignment = Alignment.Center,
) { Icon(icon, contentDescription = what, tint = Color.White, modifier = Modifier.size(23.dp)) }

// ── what was written ─────────────────────────────────────────────────────

/** from the bottom up, so the newest one stands there from the first frame */
@Composable
private fun Lines(talk: Talk, said: Conversation, person: Person, toButtons: () -> Unit) {
    val messages = talk.messages
    if (messages.isEmpty()) return NothingYet(person)
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val far by remember { derivedStateOf { list.firstVisibleItemIndex > 5 } }
    val lines = remember(messages, talk.newFrom, said.keyChangedAt) { linesOf(messages, talk.newFrom, said.keyChangedAt).asReversed() }
    val lastMine = messages.lastOrNull { it.mine }?.id
    val now = rememberNow(60_000)
    StaysAtTheEnd(list, messages.last())
    LaunchedEffect(list, talk) {
        snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) to list.layoutInfo.totalItemsCount }
            .collect { (at, of) -> if (of > 0 && at >= of - 6 && !talk.stuck) talk.older() }
    }
    // back from far up is the way down first, then out
    if (LocalIsTv.current) BackHandler(far) { scope.launch { list.scrollToItem(0); toButtons() } }
    LazyColumn(
        state = list, reverseLayout = true, contentPadding = PaddingValues(horizontal = SocialSide - 4.dp, vertical = 12.dp), modifier = Modifier.fillMaxSize(),
    ) {
        items(lines, key = { it.key }, contentType = { it.javaClass }) { line ->
            when (line) {
                is TalkLine.Said -> Bubble(line, shown = line.message.id == lastMine) { talk.again(it, line.message.id) }
                is TalkLine.Day -> Mark(dayName(line.at, now))
                is TalkLine.New -> Mark("New", SoulSyncColors.AccentLight)
                is TalkLine.KeyChanged -> Mark(changedWords(person.name, dayName(line.at, now), small = daysAgo(line.at, now) in 0L..1L))
            }
        }
        if (talk.more) item(key = "earlier") {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                if (talk.stuck) SocialButton("Earlier messages", enabled = !talk.turning) { talk.older() }
                else CircularProgressIndicator(color = SoulSyncColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            }
        }
    }
    if (far && !LocalIsTv.current) Box(Modifier.fillMaxSize().padding(14.dp), contentAlignment = Alignment.BottomEnd) {
        Box(
            Modifier.size(42.dp).clip(CircleShape).background(SoulSyncColors.CardRaised).border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                .clickable(role = Role.Button) { scope.launch { list.scrollToItem(0) } },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "To the newest", tint = Color.White, modifier = Modifier.size(24.dp)) }
    }
}

/** [small]: today and yesterday are written small inside a sentence, a weekday isn't */
internal fun changedWords(name: String, day: String, small: Boolean) =
    "$name's safety code changed ${if (small) day.lowercase() else day}. They made a new one, or moved to a new server."

/** a new one comes into view when the one before it was. reading further up, it leaves you there */
@Composable
private fun StaysAtTheEnd(list: LazyListState, newest: ChatMessage) {
    val before = remember { arrayOf<String?>(null) }
    LaunchedEffect(newest.id) {
        val was = before[0]
        before[0] = newest.id
        if (was == null) return@LaunchedEffect
        if (newest.mine || list.layoutInfo.visibleItemsInfo.any { it.key == was }) list.animateScrollToItem(0)
    }
}

@Composable
private fun NothingYet(person: Person) = Column(
    Modifier.fillMaxSize().padding(horizontal = 36.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
) {
    Face(person, 76.dp)
    Text(person.name, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(
        "Only you two can read what you write here. It's sealed before it leaves your server.",
        color = SoulSyncColors.TextSoft, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 340.dp),
    )
}

@Composable
private fun Mark(words: String, color: Color = SoulSyncColors.TextSecondary) = Text(
    words, color = color, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 4.dp),
)

private const val ROUND = 19
private const val JOINED = 6

/** [shown]: how far it got stands under it. it does under every one that didn't go, too */
@Composable
private fun Bubble(line: TalkLine.Said, shown: Boolean, onAgain: (Context) -> Unit) {
    val m = line.message
    val tv = LocalIsTv.current
    val context = LocalContext.current
    val got = m.got
    val failed = got == OutState.FAILED
    val big = m.isText && remember(m.text) { onlyEmoji(m.text) }
    val shape = RoundedCornerShape(
        topStart = (if (m.mine || line.first) ROUND else JOINED).dp, topEnd = (if (!m.mine || line.first) ROUND else JOINED).dp,
        bottomStart = (if (m.mine || line.last) ROUND else JOINED).dp, bottomEnd = (if (!m.mine || line.last) ROUND else JOINED).dp,
    )
    Column(
        Modifier.fillMaxWidth().padding(top = if (line.first) 10.dp else 2.5.dp),
        horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start,
    ) {
        Box(
            Modifier.padding(start = if (m.mine) 52.dp else 0.dp, end = if (m.mine) 0.dp else 52.dp).widthIn(max = 520.dp)
                .then(
                    when {
                        !tv -> Modifier
                        // a ring, not the buttons' white: it's read, and an emoji keeps its colours
                        failed -> Modifier.tvArtFocus(shape).clickable(role = Role.Button, onClickLabel = "Try again") { onAgain(context) }
                        else -> Modifier.tvArtFocus(shape).focusable()
                    },
                )
                .clip(shape)
                .then(
                    when {
                        big -> Modifier.padding(vertical = 2.dp)
                        failed -> Modifier.background(Color.White.copy(alpha = 0.05f)).border(1.dp, SoulSyncColors.Danger.copy(alpha = 0.7f), shape).padding(horizontal = 14.dp, vertical = 9.dp)
                        m.mine -> Modifier.background(SoulSyncColors.Accent.copy(alpha = if (got == OutState.WAITING) 0.62f else 1f)).padding(horizontal = 14.dp, vertical = 9.dp)
                        else -> Modifier.background(Color.White.copy(alpha = 0.10f)).padding(horizontal = 14.dp, vertical = 9.dp)
                    },
                ),
        ) { Words(m, big, if (m.mine && !failed) SoulSyncColors.OnAccent else Color.White) }
        val says = shown || failed || got == OutState.GONE
        if (line.last || says) Under(m, got.takeIf { says }, tv) { onAgain(context) }
    }
}

/** held, it's copied. an address in it opens, on a phone */
@Composable
private fun Words(m: ChatMessage, big: Boolean, color: Color) {
    if (!m.isText) {
        Text("Something this app can't show yet. A newer one can.", color = color.copy(alpha = 0.85f), fontSize = 14.5.sp, lineHeight = 20.sp, fontStyle = FontStyle.Italic)
        return
    }
    val tv = LocalIsTv.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val buzz = LocalHapticFeedback.current
    val words = remember(m.text, tv) {
        buildAnnotatedString {
            for (p in pieces(m.text)) {
                val link = p.link
                if (link == null || tv) append(p.text)
                else withLink(LinkAnnotation.Url(link, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)))) { append(p.text) }
            }
        }
    }
    val copy = {
        clipboard.setText(AnnotatedString(m.text))
        context.says("Copied.")
    }
    Text(
        words, color = color, fontSize = if (big) 38.sp else 15.5.sp, lineHeight = if (big) 48.sp else 21.5.sp,
        modifier = Modifier
            .then(
                if (tv) Modifier else Modifier.pointerInput(m.text) {
                    detectTapGestures(onLongPress = {
                        buzz.performHapticFeedback(HapticFeedbackType.LongPress)
                        copy()
                    })
                },
            )
            .semantics {
                contentDescription = "${if (m.mine) "You" else "They"} wrote: ${m.text}"
                if (!tv) onLongClick("Copy") { copy(); true }
            },
    )
}

@Composable
private fun Under(m: ChatMessage, got: OutState?, tv: Boolean, onAgain: () -> Unit) {
    val failed = got == OutState.FAILED
    val words = when {
        got == null -> timeOf(m.at)
        failed -> listOfNotNull("${got.words}.", m.whyNot, "Press OK to try again.".takeIf { tv }).joinToString(" ")
        else -> "${got.words} · ${timeOf(m.at)}"
    }
    Row(Modifier.padding(start = 6.dp, end = 6.dp, top = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            words, color = if (failed) SoulSyncColors.Danger else SoulSyncColors.TextSecondary, fontSize = 11.5.sp, lineHeight = 15.sp,
            textAlign = if (m.mine) TextAlign.End else TextAlign.Start, modifier = Modifier.weight(1f, fill = false),
        )
        if (failed && !tv) Text(
            "Try again", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable(role = Role.Button, onClick = onAgain).padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

// ── writing ──────────────────────────────────────────────────────────────

/** from here on it says how many letters are left */
private const val COUNT_FROM = 500

/** counted the way the server counts: an emoji is one, not two */
internal fun lettersLeft(text: String, most: Int): Int = text.trim().let { most - it.codePointCount(0, it.length) }

@Composable
private fun Composer(talk: Talk, most: Int) {
    val context = LocalContext.current
    val left = lettersLeft(talk.draft, most)
    val ready = talk.draft.isNotBlank() && left >= 0
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val shape = RoundedCornerShape(23.dp)
        Column(
            Modifier.weight(1f).heightIn(min = 46.dp).clip(shape).background(Color.White.copy(alpha = 0.08f)).border(1.dp, Color.White.copy(alpha = 0.10f), shape).padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Box {
                if (talk.draft.isEmpty()) Text("Write a message", color = SoulSyncColors.TextSecondary, fontSize = 15.5.sp, lineHeight = 21.sp, maxLines = 1)
                BasicTextField(
                    value = talk.draft, onValueChange = { talk.draft = it }, maxLines = 6,
                    textStyle = TextStyle(color = Color.White, fontSize = 15.5.sp, lineHeight = 21.sp), cursorBrush = SolidColor(SoulSyncColors.AccentLight),
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Your message" },
                )
            }
            Left(left)
        }
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(if (ready) SoulSyncColors.Accent else Color.White.copy(alpha = 0.08f))
                .clickable(enabled = ready, role = Role.Button, onClickLabel = "Send") { talk.send(context) },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = if (ready) SoulSyncColors.OnAccent else SoulSyncColors.TextSecondary, modifier = Modifier.size(21.dp)) }
    }
}

@Composable
private fun Left(left: Int) {
    if (left > COUNT_FROM) return
    Text(
        if (left >= 0) "$left left" else "${-left} too many", color = if (left < 0) SoulSyncColors.Danger else SoulSyncColors.TextSecondary,
        fontSize = 11.5.sp, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
}

/** a remote writes in a panel of its own: moving over a box here would bring the keyboard up every time */
@Composable
private fun TvButtons(talk: Talk, said: Conversation, writes: Boolean, first: FocusRequester, onPage: () -> Unit, onAbout: () -> Unit) {
    val context = LocalContext.current
    var held by remember { mutableStateOf(false) }
    var acted by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    FocusOnOpen("talk ${talk.handle}", first, holds = { held }, userActed = { acted })
    val start = Modifier.focusRequester(first).onFocusChanged { held = it.hasFocus }
    Row(
        Modifier.padding(horizontal = SocialSide).padding(top = 10.dp).onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown) acted = true
            false
        },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (writes) SocialButton("Write a message", start, icon = Icons.Default.Edit, main = true) { writing = true }
        SocialButton("Their page", if (writes) Modifier else start, onClick = onPage)
        SocialButton("About", onClick = onAbout)
    }
    if (writing) AdaptiveTvSheet(onDismissRequest = { writing = false }) {
        Column(Modifier.padding(horizontal = SocialSide), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Write to ${said.person.person.name}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            ReviewTextField(talk.draft, { talk.draft = it }, "Your message", autoFocus = true)
            val left = lettersLeft(talk.draft, said.most)
            Left(left)
            SocialButton("Send", icon = Icons.AutoMirrored.Filled.Send, main = true, enabled = talk.draft.isNotBlank() && left >= 0) {
                talk.send(context)
                writing = false
            }
        }
    }
}

// ── about it ─────────────────────────────────────────────────────────────

@Composable
private fun About(talk: Talk, said: Conversation, name: String, people: SocialPeople, onReport: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var sure by remember { mutableStateOf(false) }
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = SocialSide).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Only you two can read what you write here.", color = SoulSyncColors.TextSoft, fontSize = 14.sp, lineHeight = 20.sp)
            if (said.safetyCode.isNotBlank()) {
                SmallHead("Your safety code with $name")
                Text(
                    codeRows(said.safetyCode), color = Color.White, fontSize = 17.sp, lineHeight = 26.sp, fontFamily = FontFamily.Monospace, letterSpacing = 0.5.sp,
                    // the remote can stand on it, or a tv never gets back up to the start of this
                    modifier = (if (LocalIsTv.current) Modifier.tvArtFocus(RoundedCornerShape(12.dp)).focusable() else Modifier)
                        .clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f)).padding(horizontal = 16.dp, vertical = 12.dp),
                )
                Text(
                    "$name sees the same digits in their SoulSync. If you compare them in person or on the phone and they match, nobody is in between.",
                    color = SoulSyncColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp,
                )
            }
            SmallHead("Clear this conversation")
            Text(
                "It's deleted from your server only. $name keeps their own copy, and nothing here can reach that one.",
                color = SoulSyncColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp,
            )
            SocialButton(if (sure) "Really clear my copy?" else "Clear my copy", Modifier.padding(top = 4.dp)) {
                if (sure) talk.clear(context, after = onDismiss) else sure = true
            }
            SmallHead("Something isn't right")
            SafetyChoices(talk.handle, people, messages = talk.messages.isNotEmpty(), onReport = onReport, onDone = onDismiss)
        }
    }
}

@Composable
private fun SmallHead(text: String) = Text(text, color = Color.White, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))

/** four groups in a row, so two people can read it to each other */
internal fun codeRows(code: String): String = code.split(' ').filter { it.isNotBlank() }.chunked(4).joinToString("\n") { it.joinToString("  ") }

// ── the keyboard ─────────────────────────────────────────────────────────

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** while this is open the keyboard makes the page smaller, instead of pushing its top off the screen */
@Composable
private fun KeyboardMakesRoom() {
    val window = LocalContext.current.activity()?.window ?: return
    DisposableEffect(window) {
        val was = window.attributes.softInputMode
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { window.setSoftInputMode(was) }
    }
}

/**
 * ends where the keyboard begins. what stands under this on the screen (the bar
 * of what's playing) is behind the keyboard too, so it counts
 */
@Composable
private fun Modifier.overKeyboard(): Modifier {
    val keyboard = WindowInsets.ime
    val view = LocalView.current
    var under by remember { mutableIntStateOf(0) }
    return onGloballyPositioned { under = view.rootView.height - (it.positionInWindow().y + it.size.height).toInt() }
        .layout { measurable, constraints ->
            val lift = (keyboard.getBottom(this) - under).coerceIn(0, constraints.maxHeight)
            val placed = measurable.measure(constraints.copy(minHeight = (constraints.minHeight - lift).coerceAtLeast(0), maxHeight = constraints.maxHeight - lift))
            layout(placed.width, constraints.maxHeight) { placed.place(0, 0) }
        }
}
