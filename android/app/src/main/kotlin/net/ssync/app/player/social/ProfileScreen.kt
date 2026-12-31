package net.ssync.app.player.social

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import net.ssync.app.player.FocusOnOpen
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.TvPageEdge
import net.ssync.app.player.keptList
import net.ssync.app.player.rememberKept
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.social.Blend
import net.ssync.player.social.Person
import net.ssync.player.social.PersonPage
import net.ssync.player.social.PlayedIn
import net.ssync.player.social.PlayedSpan
import net.ssync.player.social.Tie

/** what the page's rows line up with */
@Composable
internal fun profileSide(): Dp = if (LocalIsTv.current) TvPageEdge else 18.dp

/**
 * somebody's page, in the look its owner picked. [seed]: what the card that
 * opened it knew already, drawn at once
 */
@Composable
internal fun ProfileScreen(
    handle: String,
    seed: Person?,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onScrolledChanged: (Boolean) -> Unit,
) {
    val tv = LocalIsTv.current
    var page by rememberKept("page", handle) { mutableStateOf<PersonPage?>(null) }
    var hidden by remember(handle) { mutableStateOf(false) }
    LaunchedEffect(handle, api) {
        when (val r = api.social.page(handle)) {
            is Reply.Ok -> page = r.data
            else -> hidden = page == null
        }
    }
    val person = page?.profile ?: seed
    val dress = remember(person?.template, person?.accent) { ProfileDress.of(person?.template, person?.accent) }
    val people = rememberSocialPeople(api, again = false)
    val list = keptList("profile")
    val scrolled by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 420 } }
    LaunchedEffect(scrolled) { onScrolledChanged(scrolled) }

    val first = remember { FocusRequester() }
    var held by remember { mutableStateOf(false) }
    var acted by remember { mutableStateOf(false) }
    if (tv && page != null) FocusOnOpen("profile $handle", first, holds = { held }, userActed = { acted })
    val blend = remember(handle) { BlendMaker() }
    var span by rememberKept("span") { mutableStateOf(PlayedSpan.MONTH) }
    CompositionLocalProvider(LocalDress provides dress) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(dress.look.page).onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) acted = true
                false
            },
        ) {
            val wide = maxWidth >= 720.dp
            LazyColumn(state = list, contentPadding = PaddingValues(bottom = 130.dp), modifier = Modifier.fillMaxSize()) {
                item(key = "hero") {
                    ProfileHero(person ?: Person(handle = handle), page, shown(page, span)) {
                        ProfileButtons(handle, page, people, blend, api, onNavigate, Modifier.focusRequester(first).onFocusChanged { held = it.hasFocus })
                    }
                }
                if (dress.look == ProfileLook.SUNSET_VINYL) item(key = "edge") { Stripes() }
                val p = page
                if (p == null) item(key = "waiting") { Waiting(hidden) } else profileBody(p, shown(p, span), span, wide, api, coordinator, onNavigate) { span = it }
            }
        }
    }
}

/** somebody new, or away for a month, only has the longer span */
private fun shown(page: PersonPage?, wanted: PlayedSpan): PlayedIn {
    val most = page?.profile?.stats ?: return PlayedIn()
    return most.of(if (wanted in most.spans) wanted else most.spans.firstOrNull() ?: wanted)
}

private fun LazyListScope.profileBody(
    page: PersonPage,
    most: PlayedIn,
    span: PlayedSpan,
    wide: Boolean,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onSpan: (PlayedSpan) -> Unit,
) {
    val own = page.own != null
    val stats = page.profile.stats
    item(key = "you and them") { YouAndThem(page, wide, api, coordinator, onNavigate) }
    if (stats == null) {
        item(key = "no plays") { NoPlays(page) }
    } else {
        if (stats.spans.size > 1) item(key = "spans") { Spans(stats.spans, if (span in stats.spans) span else stats.spans.first(), onSpan) }
        if (most.artists.isNotEmpty()) item(key = "artists") { TopArtists(if (own) "Artists you play most" else "Artists they play most", most.artists, api, onNavigate) }
        if (most.songs.isNotEmpty()) item(key = "songs") { TopSongs(if (own) "Songs you play most" else "Songs they play most", most.songs, api, coordinator) }
        if (stats.albums.isNotEmpty()) item(key = "albums") { TopAlbums(if (own) "Albums you play most" else "Albums they play most", stats.albums, api, onNavigate) }
    }
    if (page.rotation.isNotEmpty()) item(key = "rotation") { TopArtists("They play these, you don't have them", page.rotation, api, onNavigate) }
    if (page.playlists.isNotEmpty()) item(key = "playlists") { TheirPlaylists(page, api, onNavigate) }
    if (most.genres.isNotEmpty()) item(key = "genres") { TopGenres(if (own) "Your genres" else "Their genres", most.genres) }
}

@Composable
private fun Waiting(hidden: Boolean) {
    val dress = LocalDress.current
    if (!hidden) return Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = dress.accent) }
    Panel("This page isn't visible") {
        Words("They may only show it to friends, or it's gone. If you are friends, MetaSync may not be answering right now.")
    }
}

/** the stripes of the record shop */
@Composable
private fun Stripes() = Column(Modifier.fillMaxWidth()) {
    listOf(Color(120, 34, 6), Color(206, 84, 14), Color(240, 164, 62)).forEach { Box(Modifier.fillMaxWidth().height(3.dp).background(it)) }
}

/** their banner, who they are, and what you can do */
@Composable
private fun ProfileHero(person: Person, page: PersonPage?, most: PlayedIn, buttons: @Composable () -> Unit) {
    val tv = LocalIsTv.current
    val dress = LocalDress.current
    val look = dress.look
    Box(Modifier.fillMaxWidth().heightIn(min = if (tv) 330.dp else 400.dp).background(look.scrim)) {
        LookBanner(look, tv, Modifier.matchParentSize())
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = profileSide()).padding(top = if (tv) 60.dp else 150.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (tv) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Bottom) {
                    RingedFace(person, 132.dp, dress, gap = 0.dp, behind = look.scrim)
                    Who(person, page, most, Modifier.weight(1f))
                }
            } else {
                RingedFace(person, 104.dp, dress, gap = 0.dp, behind = look.scrim)
                Who(person, page, most)
            }
            CompositionLocalProvider(LocalDress provides dress.banner) { buttons() }
        }
    }
}

/** the picture, with their page's colour coming up from below so the words can be read on it */
@Composable
internal fun LookBanner(look: ProfileLook, tv: Boolean, modifier: Modifier) = Box(modifier) {
    val scrim = look.scrim
    // the record shop ends in stripes instead of melting into the page
    val end = if (look == ProfileLook.SUNSET_VINYL) 0.80f else 1f
    Image(
        painterResource(look.banner), contentDescription = null, contentScale = ContentScale.Crop,
        alignment = BiasAlignment(look.focusX * 2 - 1, 0f), modifier = Modifier.fillMaxSize(),
    )
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0.18f to scrim.copy(alpha = 0f), 0.55f to scrim.copy(alpha = if (tv) 0.42f else 0.62f), 0.8f to scrim.copy(alpha = 0.88f * end), 1f to scrim.copy(alpha = end)),
        ),
    )
    if (tv) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to scrim.copy(alpha = 0.9f), 0.34f to scrim.copy(alpha = 0.6f), 0.62f to scrim.copy(alpha = 0f))))
    // the phone's own white buttons sit up here, on a light picture too
    else Box(Modifier.fillMaxWidth().height(120.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Who(person: Person, page: PersonPage?, most: PlayedIn, modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val tv = LocalIsTv.current
    val dress = LocalDress.current
    val look = dress.look
    val now = rememberNow()
    Text(
        person.name, color = look.bannerInk, fontFamily = look.head, fontWeight = look.headWeight,
        fontSize = if (tv) 40.sp else 34.sp, lineHeight = if (tv) 46.sp else 39.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("@${person.handle}", color = look.bannerInk.copy(alpha = 0.86f), fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
        if (page?.own == null) MatchBadge(page?.match ?: person.match, dress)
    }
    PresenceLine(person.presence, now, look.bannerInk, dress.live)
    if (person.bio.isNotBlank()) {
        Text(person.bio, color = look.bannerInk, fontSize = 14.5.sp, lineHeight = 20.sp, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 560.dp))
    }
    val numbers = listOf(most.plays to "play", (most.minutes / 60).roundToInt() to "hour", most.artistCount to "artist", (page?.playlists?.size ?: 0) to "playlist").filter { it.first > 0 }
    if (numbers.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 2.dp)) {
        numbers.forEach { (n, word) ->
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = look.bannerInk, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)) { append(String.format(Locale.getDefault(), "%,d", n)) }
                    append(if (n == 1) " $word" else " ${word}s")
                },
                color = look.bannerInk.copy(alpha = 0.86f), fontSize = 13.5.sp,
            )
        }
    }
}

/** the playlist of both of you: asked for once, open from then on */
internal class BlendMaker {
    var working by mutableStateOf(false)
    var made by mutableStateOf<Blend?>(null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileButtons(
    handle: String,
    page: PersonPage?,
    people: SocialPeople,
    blend: BlendMaker,
    api: PlayerApiClient,
    onNavigate: (PlayerDestination) -> Unit,
    first: Modifier,
) {
    if (page == null) return
    val dress = LocalDress.current
    val says = rememberSays()
    val scope = rememberCoroutineScope()
    val done = blend.made
    var more by remember(handle) { mutableStateOf(false) }
    if (more) PersonSafety(handle, people, api) { more = false }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(first, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (done != null) SocialButton("Open the blend", icon = Icons.AutoMirrored.Filled.QueueMusic, main = true, dress = dress) { onNavigate(PlayerDestination.PlaylistDetail(done.playlistId)) }
            else if (page.profile.stats != null && page.own == null) {
                SocialButton(if (blend.working) "Blending…" else "Make a blend", icon = Icons.Default.AutoAwesome, main = true, enabled = !blend.working, dress = dress) {
                    blend.working = true
                    scope.launch {
                        when (val r = api.social.blend(handle)) {
                            is Reply.Ok -> blend.made = r.data
                            else -> says(r.why())
                        }
                        blend.working = false
                    }
                }
            }
            val friend = people.data?.friends?.firstOrNull { it.handle == handle }
            if (friend != null && canWriteTo(friend)) SocialButton("Message", icon = Icons.AutoMirrored.Filled.Chat, dress = dress) { onNavigate(PlayerDestination.SocialTalk(handle, friend)) }
            if (page.own == null) {
                FriendButton(handle, people)
                // somebody from this house isn't MetaSync's to judge
                if (people.data?.configured == true && people.data?.knows(handle) !in listOf(Tie.HOUSE, Tie.YOU))
                    SocialButton("More", icon = Icons.Default.MoreHoriz, dress = dress) { more = true }
            } else {
                OwnCode(people.data?.profile?.code.orEmpty())
                SocialButton("Edit your page", icon = Icons.Default.Edit, dress = dress) { onNavigate(PlayerDestination.SocialEdit) }
            }
        }
        if (done != null) Text(
            "${done.name}: ${done.songs} songs, ${done.here} of them in your library. It's with your playlists.",
            color = dress.look.bannerInk, fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
}

/** your own page: the code others add you by, sent on from a phone and read off a tv */
@Composable
private fun OwnCode(code: String) {
    if (code.isBlank()) return
    val dress = LocalDress.current
    val context = LocalContext.current
    if (LocalIsTv.current) SocialButton("Friend code: $code", dress = dress) { context.says("Friends type this in under Add friend.") }
    else SocialButton("Share your friend code", icon = Icons.Default.Share, main = true, dress = dress) { context.sendCode(code) }
}

/** ask, take the answer, or end it: whatever fits what they are to you */
@Composable
private fun FriendButton(handle: String, people: SocialPeople) {
    val data = people.data?.takeIf { it.on && it.configured } ?: return
    val dress = LocalDress.current
    val context = LocalContext.current
    var sure by remember(handle) { mutableStateOf(false) }
    val waits = people.busy != null
    when (data.knows(handle)) {
        Tie.YOU, Tie.HOUSE -> Unit
        Tie.BLOCKED -> SocialButton("Blocked", enabled = false, dress = dress) { }
        Tie.ASKED -> SocialButton("Asked", enabled = false, dress = dress) { }
        Tie.ASKS -> SocialButton("Accept as a friend", icon = Icons.Default.PersonAdd, main = true, enabled = !waits, dress = dress) {
            data.incoming.firstOrNull { it.profile.handle == handle }?.let { p ->
                people.change("page", context, "You and ${p.profile.name} are friends now.", { people.answer(p.id, "accept") })
            }
        }
        Tie.FRIEND -> SocialButton(if (sure) "Really remove?" else "Remove friend", enabled = !waits, dress = dress) {
            if (sure) people.change("page", context, "@$handle is no longer a friend.", { people.unfriend(handle) }) { sure = false } else sure = true
        }
        Tie.NONE -> SocialButton("Add friend", icon = Icons.Default.PersonAdd, main = true, enabled = !waits, dress = dress) {
            people.change("page", context, "Asked @$handle.", { people.ask(handle) })
        }
    }
}
