package net.ssync.app.player.social

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import net.ssync.app.player.ActivePlayable
import net.ssync.app.player.ArtistSeed
import net.ssync.app.player.MissingPlays
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.PlaylistPage
import net.ssync.app.player.PlaylistText
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.app.player.keptCard
import net.ssync.app.player.keptList
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.PlayerApiClient
import net.ssync.player.social.PersonPage
import net.ssync.player.social.PlayedAlbum
import net.ssync.player.social.PlayedArtist
import net.ssync.player.social.PlayedGenre
import net.ssync.player.social.PlayedSong
import net.ssync.player.social.PlayedSpan
import net.ssync.player.social.Presence
import net.ssync.player.social.SharedArtist

/** two panels side by side: their row keeps the page's edge, not each of them */
private val LocalPanelEdge = compositionLocalOf<Dp?> { null }

@Composable
private fun panelEdge(): Dp = profileSide() - if (LocalIsTv.current) 0.dp else 4.dp

/** a piece of the page: its heading in their type, on a card as their look cuts it */
@Composable
internal fun Panel(title: String, modifier: Modifier = Modifier, end: (@Composable () -> Unit)? = null, body: @Composable ColumnScope.() -> Unit) {
    val dress = LocalDress.current
    val shape = RoundedCornerShape(dress.look.corner)
    val bare = dress.look.card == null
    Column(
        modifier
            .padding(horizontal = LocalPanelEdge.current ?: panelEdge(), vertical = 7.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(dress.card)
            .then(if (bare) Modifier else Modifier.border(1.dp, dress.line, shape))
            .padding(vertical = if (bare) 6.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // paper has no cards: a rule over each part, as in print
        if (bare) Box(Modifier.fillMaxWidth().height(1.dp).background(dress.line))
        Row(Modifier.padding(horizontal = panelSide()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                title, color = dress.ink, fontFamily = dress.look.head, fontWeight = dress.look.headWeight, fontSize = 19.sp, lineHeight = 25.sp,
                modifier = Modifier.weight(1f),
            )
            end?.invoke()
        }
        body()
    }
}

@Composable
private fun panelSide(): Dp = if (LocalDress.current.look.card == null) 6.dp else 16.dp

@Composable
internal fun Words(text: String, modifier: Modifier = Modifier) =
    Text(text, color = LocalDress.current.soft, fontSize = 14.sp, lineHeight = 20.sp, modifier = modifier.padding(horizontal = panelSide()))

/** how much of the whole, as a line */
@Composable
private fun Share(part: Float, modifier: Modifier = Modifier, high: Dp = 5.dp) {
    val dress = LocalDress.current
    Box(modifier.fillMaxWidth().height(high).clip(CircleShape).background(dress.ink.copy(alpha = 0.14f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(part.coerceIn(0f, 1f)).clip(CircleShape).background(Brush.horizontalGradient(listOf(dress.accent, dress.accentTo))))
    }
}

/** what they play now, and how close you two are. your own page says who sees it */
@Composable
internal fun YouAndThem(page: PersonPage, wide: Boolean, api: PlayerApiClient, coordinator: PlaybackCoordinator, onNavigate: (PlayerDestination) -> Unit) {
    val now = rememberNow(1_000)
    val on = page.profile.presence?.takeIf { it.isOn(now) }
    val compares = page.own == null && (page.match != null || page.parts != null)
    val playing: @Composable (Modifier) -> Unit = { m -> if (on != null) NowPlaying(on, now, page.own != null, api, coordinator, m) }
    val beside: @Composable (Modifier) -> Unit = { m -> if (page.own != null) WhoSees(page, m) else if (compares) Taste(page, api, onNavigate, m) }
    if (wide && on != null && (compares || page.own != null)) Row(
        Modifier.fillMaxWidth().padding(horizontal = panelEdge()), horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CompositionLocalProvider(LocalPanelEdge provides 0.dp) {
            playing(Modifier.weight(0.42f))
            beside(Modifier.weight(0.58f))
        }
    } else Column {
        playing(Modifier)
        beside(Modifier)
    }
}

private fun runsFor(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

@Composable
private fun NowPlaying(on: Presence, now: Long, own: Boolean, api: PlayerApiClient, coordinator: PlaybackCoordinator, modifier: Modifier) {
    val dress = LocalDress.current
    val missing = MissingPlays.here()
    val song = on.song
    val queue = remember(song, missing) { song?.let { played(listOf(it), "Now playing").queue(api, missing) }.orEmpty().map { it.second } }
    Panel(if (on.paused) "Paused" else "Now playing", modifier, end = { PlayingBars(dress.accent, on.paused, Modifier.size(16.dp)) }) {
        Row(Modifier.padding(horizontal = panelSide()), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            PageCover(song?.let { coverOf(it.albumId, it.imageUrl, api) }, 92.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(on.title, color = dress.ink, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(on.artist, on.album).filter { it.isNotBlank() }.joinToString(" · "), color = dress.soft, fontSize = 13.5.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (on.durationMs > 0) Column(Modifier.padding(horizontal = panelSide()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val at = on.placeAt(now)
            Share(at.toFloat() / on.durationMs, high = 4.dp)
            Row {
                Text(runsFor(at), color = dress.faint, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text(runsFor(on.durationMs), color = dress.faint, fontSize = 12.sp)
            }
        }
        if (own) Words("This is what your friends see.")
        else if (queue.isNotEmpty()) SocialButton("Play it too", Modifier.padding(horizontal = panelSide()), Icons.Default.PlayArrow, dress = dress) { coordinator.playAudio(queue.first(), emptyList()) }
    }
}

private val SEEN = mapOf(
    "public" to "Anybody can find this page.",
    "code_only" to "People with your friend code can see this page.",
    "friends_only" to "Only your friends see this page.",
)

/** "December 2026" of "2026-12" */
internal fun monthName(raw: String?): String? =
    raw?.let { runCatching { YearMonth.parse(it).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())) }.getOrNull() }

@Composable
private fun WhoSees(page: PersonPage, modifier: Modifier) {
    val own = page.own ?: return
    Panel("Who sees this", modifier) {
        Words(listOfNotNull("This is how others see you.", SEEN[own.visibility]).joinToString(" "))
        if (!own.onMetaSync) Words("MetaSync didn't answer just now, so this is what your server would send.")
        else if (own.lookWaits) Words("MetaSync doesn't have the look you picked yet. Other servers show the default one until then.")
        monthName(page.since)?.let { Words("On MetaSync since $it.") }
        Words("You change it in the web player, under Friends.")
    }
}

@Composable
private fun Ring(match: Double) {
    val dress = LocalDress.current
    val part = (match / 100).coerceIn(0.0, 1.0).toFloat()
    val drawn = remember { Animatable(0f) }
    LaunchedEffect(part) { drawn.animateTo(part, tween(900, easing = FastOutSlowInEasing)) }
    Box(Modifier.size(112.dp).clearAndSetSemantics { contentDescription = matchWords(match) }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(5.dp)) {
            val line = 9.dp.toPx()
            drawArc(dress.ink.copy(alpha = 0.14f), 0f, 360f, false, style = Stroke(line))
            if (part > 0f) drawArc(Brush.linearGradient(listOf(dress.accent, dress.accentTo)), -90f, 360f * drawn.value, false, Offset.Zero, Size(size.width, size.height), style = Stroke(line, cap = StrokeCap.Round))
        }
        Text("${match.coerceIn(0.0, 100.0).roundToInt()}%", color = dress.ink, fontFamily = dress.look.head, fontWeight = dress.look.headWeight, fontSize = 26.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Taste(page: PersonPage, api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit, modifier: Modifier) {
    val dress = LocalDress.current
    Panel("You and ${page.profile.name}", modifier) {
        Row(Modifier.padding(horizontal = panelSide()), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            page.match?.let { Ring(it) }
            page.parts?.spans?.let { s ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf(
                        "Artists, 30 days" to s.month.artists, "Genres, 30 days" to s.month.genres,
                        "Artists, 6 months" to s.half.artists, "Genres, 6 months" to s.half.genres,
                    ).forEach { (label, value) ->
                        Row {
                            Text(label, color = dress.soft, fontSize = 12.5.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f))
                            Text("${(value * 100).roundToInt()}%", color = dress.ink, fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Share(value.toFloat(), high = 4.dp)
                    }
                }
            }
        }
        if (page.sharedGenres.isNotEmpty()) FlowRow(
            Modifier.padding(horizontal = panelSide()), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            page.sharedGenres.take(8).forEach {
                Text(
                    it, color = dress.ink, fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).background(dress.accent.copy(alpha = 0.16f)).padding(horizontal = 11.dp, vertical = 5.dp),
                )
            }
        }
        if (page.shared.isNotEmpty()) SharedArtists(page.shared, page.profile.name, api, onNavigate) else Words("No artist in common yet.")
    }
}

/** the artists you both play: you on the left of the line, them on the right */
@Composable
private fun SharedArtists(shared: List<SharedArtist>, name: String, api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit) {
    val dress = LocalDress.current
    var all by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = panelSide() - 6.dp)) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            Text(if (shared.size == 1) "You both play one artist" else "You both play ${shared.size} artists", color = dress.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("you / $name", color = dress.faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        (if (all) shared else shared.take(FEW)).forEach { a ->
            val shape = RoundedCornerShape(minOf(dress.look.corner, 12.dp))
            Row(
                Modifier.fillMaxWidth().keptCard("both ${a.name}").tvArtFocus(shape).clip(shape)
                    .clickable(role = Role.Button) { onNavigate(artistPage(a.artistId, a.name, a.imageUrl, api)) }.padding(6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                PageCover(api.artwork.resolve(a.imageUrl), 38.dp, round = true)
                Text(a.name, color = dress.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("%,d / %,d".format(a.mine, a.theirs), color = dress.soft, fontSize = 13.sp)
            }
        }
        More(shared.size, FEW, all) { all = !all }
    }
}

private const val FEW = 6

@Composable
private fun More(of: Int, first: Int, all: Boolean, onClick: () -> Unit) {
    if (of > first) SocialButton(if (all) "Show less" else "Show all $of", Modifier.padding(horizontal = 6.dp, vertical = 8.dp), dress = LocalDress.current, onClick = onClick)
}

/** the last 30 days or six months */
@Composable
internal fun Spans(spans: List<PlayedSpan>, on: PlayedSpan, onPick: (PlayedSpan) -> Unit) = Row(
    Modifier.padding(horizontal = profileSide(), vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    val dress = LocalDress.current
    spans.forEach { SocialButton(it.label, main = it == on, dress = dress) { onPick(it) } }
}

@Composable
internal fun NoPlays(page: PersonPage) {
    val own = page.own
    Panel(if (own == null) "They keep their plays to themselves" else if (own.showsPlays) "No plays to show yet" else "Your plays are hidden") {
        Words(
            when {
                own == null -> "With both of you sharing what you play, this page shows how close your tastes are."
                own.showsPlays -> "What you play most shows up here after you've listened for a while."
                else -> "You can show them: it's a switch in your profile, in the web player under Friends."
            },
        )
    }
}

private fun plays(n: Int): String = if (n == 1) "1 play" else "%,d plays".format(n)

/** your page of an artist, or a search for one you don't have */
private fun artistPage(id: Int?, name: String, image: String?, api: PlayerApiClient): PlayerDestination =
    if (id != null) PlayerDestination.ArtistDetail(id, ArtistSeed(name, api.artwork.resolve(image))) else PlayerDestination.SearchQuery(name)

private fun coverOf(albumId: Int?, image: String?, api: PlayerApiClient): String? = api.artwork.albumArtwork(albumId) ?: api.artwork.resolve(image)

/** a picture on their page: square by their look's corners, or round */
@Composable
internal fun PageCover(url: String?, size: Dp, modifier: Modifier = Modifier, round: Boolean = false) {
    val dress = LocalDress.current
    val shape = if (round) CircleShape else RoundedCornerShape(minOf(dress.look.corner, 10.dp))
    SoulSyncArtwork(
        url, contentDescription = null, fallbackIcon = if (round) Icons.Default.Person else Icons.Default.MusicNote, maxPx = 320,
        modifier = modifier.size(size).clip(shape), behind = dress.ink.copy(alpha = 0.10f), iconTint = dress.faint, colorFilter = GREY.takeIf { dress.look.grey },
    )
}

/** one row that goes sideways, inside a panel */
@Composable
private fun Rail(name: String, content: LazyListScope.() -> Unit) = LazyRow(
    state = keptList("rail $name"), contentPadding = PaddingValues(horizontal = panelSide() - 6.dp, vertical = if (LocalIsTv.current) 6.dp else 0.dp),
    horizontalArrangement = Arrangement.spacedBy(2.dp), content = content,
)

@Composable
private fun RailCard(title: String, under: String, url: String?, id: String, round: Boolean, onOpen: (() -> Unit)?) {
    val dress = LocalDress.current
    val shape = RoundedCornerShape(14.dp)
    val side = if (LocalIsTv.current) 112.dp else 104.dp
    Column(
        Modifier.width(side + 12.dp).then(if (onOpen != null) Modifier.keptCard(id).tvArtFocus(shape).clip(shape).clickable(role = Role.Button, onClick = onOpen) else Modifier).padding(6.dp),
        horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start, verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        PageCover(url, side, Modifier.padding(bottom = 5.dp), round)
        val align = if (round) TextAlign.Center else TextAlign.Start
        Text(title, color = dress.ink, fontSize = 13.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, textAlign = align, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (under.isNotBlank()) Text(under, color = dress.soft, fontSize = 12.sp, lineHeight = 15.sp, textAlign = align, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun TopArtists(title: String, artists: List<PlayedArtist>, api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit) = Panel(title) {
    Rail(title) {
        itemsIndexed(artists) { _, a ->
            RailCard(a.name, if (a.plays > 0) plays(a.plays) else "", api.artwork.resolve(a.imageUrl), "$title ${a.name}", round = true) { onNavigate(artistPage(a.artistId, a.name, a.imageUrl, api)) }
        }
    }
}

@Composable
internal fun TopAlbums(title: String, albums: List<PlayedAlbum>, api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit) = Panel(title) {
    Rail(title) {
        itemsIndexed(albums) { _, a ->
            RailCard(
                a.title, "${a.artist} · ${plays(a.plays)}", coverOf(a.albumId, a.imageUrl, api), "$title ${a.title}|${a.artist}", round = false,
                onOpen = a.albumId?.let { id -> { onNavigate(PlayerDestination.AlbumDetail(id)) } },
            )
        }
    }
}

/** their songs as a list the player plays like any playlist */
private fun played(songs: List<PlayedSong>, name: String) = PlaylistPage(name, null, songs.map { it.row }, download = null)

@Composable
internal fun TopSongs(title: String, songs: List<PlayedSong>, api: PlayerApiClient, coordinator: PlaybackCoordinator) {
    val dress = LocalDress.current
    val missing = MissingPlays.here()
    val list = remember(songs, title) { played(songs, title) }
    val queue = remember(list, missing) { list.queue(api, missing) }
    var all by remember { mutableStateOf(false) }
    val play: (List<ActivePlayable>) -> Unit = { q -> if (q.isNotEmpty()) coordinator.playAudio(q.first(), q.drop(1)) }
    Panel(title, end = if (queue.size < 2) null else ({ SocialButton("Play", icon = Icons.Default.PlayArrow, main = true, dress = dress) { play(queue.map { it.second }) } })) {
        Column(Modifier.padding(horizontal = panelSide() - 6.dp)) {
            songs.take(if (all) songs.size else MOST_SONGS).forEachIndexed { i, s ->
                val can = queue.any { it.first == i }
                val shape = RoundedCornerShape(minOf(dress.look.corner, 12.dp))
                Row(
                    Modifier.fillMaxWidth().keptCard("song $i").tvArtFocus(shape).clip(shape).clickable(enabled = can, role = Role.Button, onClickLabel = "Play") { play(list.from(i, queue)) }.padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PageCover(coverOf(s.albumId, s.imageUrl, api), 46.dp)
                    Column(Modifier.weight(1f)) {
                        Text(s.title, color = if (can) dress.ink else dress.faint, fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(PlaylistText.line(s.row, clip = false), color = dress.soft, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(plays(s.plays), color = dress.soft, fontSize = 12.sp)
                }
            }
            More(songs.size, MOST_SONGS, all) { all = !all }
        }
    }
}

private const val MOST_SONGS = 8

@Composable
internal fun TopGenres(title: String, genres: List<PlayedGenre>) {
    val dress = LocalDress.current
    val shown = genres.take(8)
    val most = shown.maxOf { it.share }.coerceAtLeast(0.0001)
    Panel(title) {
        Column(Modifier.padding(horizontal = panelSide()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            shown.forEach { g ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row {
                        Text(g.name, color = dress.ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text("${(g.share * 100).roundToInt()}%", color = dress.soft, fontSize = 13.sp)
                    }
                    Share((g.share / most).toFloat())
                }
            }
        }
    }
}

/** what they published: open one to mirror or copy it */
@Composable
internal fun TheirPlaylists(page: PersonPage, api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit) = Panel(if (page.own != null) "Your playlists" else "Their playlists") {
    Rail("playlists") {
        itemsIndexed(page.playlists) { _, e ->
            RailCard(e.name, listOfNotNull(songsOf(e.songCount), e.yours).joinToString(" · "), api.artwork.resolve(e.cover), "list ${e.key}", round = false) { onNavigate(PlayerDestination.CatalogPlaylist(e)) }
        }
    }
}
