package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Star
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.BookAbout
import net.ssync.player.BookShelf
import net.ssync.player.MusicApiResult
import net.ssync.player.OwnedBook
import net.ssync.player.PlayerApiClient
import net.ssync.player.PodcastEpisode
import net.ssync.player.PodcastShelf
import net.ssync.player.PodcastShow
import net.ssync.player.PodcastSub
import net.ssync.player.ProgressRow
import net.ssync.player.StartIntent
import net.ssync.player.VideoChapter

/*
 * the listening side of the player: audiobooks and podcasts, built to the
 * movies and tv pages' standard but for the ear. a hub opens on what you're
 * in the middle of, then the shelves (a series in reading order, the newest
 * episodes across every show), then everything. a book or a show opens on
 * play, with where you are, what it's about and what comes next.
 */

// ── shared pieces ──────────────────────────────────────────────────────────

private val CardShape = RoundedCornerShape(12.dp)

/** a page's left edge: clear of the sidebar rail on a tv */
@Composable
private fun edge(): Dp = if (LocalIsTv.current) TvPageEdge else 16.dp

/** the hub's title line: "Audiobooks  19 books · 214 hours" */
@Composable
private fun HubTitle(title: String, meta: String?) {
    val isTv = LocalIsTv.current
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .then(if (isTv) Modifier else Modifier.statusBarsPadding())
            .padding(start = edge(), end = 24.dp, top = if (isTv) 24.dp else 64.dp, bottom = 6.dp),
    ) {
        Text(title, color = Color.White, fontSize = if (isTv) 30.sp else 28.sp, fontWeight = FontWeight.ExtraBold)
        if (!meta.isNullOrBlank()) {
            Text(meta, color = Color.White.copy(alpha = 0.56f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 5.dp))
        }
    }
}

/** a titled shelf that scrolls sideways, lined up with the page's edge */
@Composable
private fun Shelf(title: String, note: String? = null, content: LazyListScope.() -> Unit) {
    val isTv = LocalIsTv.current
    Column(Modifier.fillMaxWidth().padding(top = if (isTv) 18.dp else 14.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = edge(), end = 24.dp, bottom = 8.dp),
        ) {
            Text(title, color = Color.White, fontSize = if (isTv) 18.sp else 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!note.isNullOrBlank()) Text(note, color = Color.White.copy(alpha = 0.5f), fontSize = 12.5.sp, maxLines = 1)
        }
        LazyRow(
            state = keptList("shelf-$title"),
            contentPadding = PaddingValues(start = edge(), end = 32.dp, top = if (isTv) 6.dp else 0.dp, bottom = if (isTv) 6.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 12.dp),
            content = content,
        )
    }
}

/** a thin bar for how far in you are */
@Composable
private fun ListenBar(fraction: Float, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    Box(modifier.height(height).clip(CircleShape).background(Color.White.copy(alpha = 0.18f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(SoulSyncColors.Accent))
    }
}

/** square art with a focus ring, a progress bar along the bottom, a check when done, a corner word */
@Composable
private fun ListenArt(
    url: String?,
    title: String,
    size: Dp,
    fallback: androidx.compose.ui.graphics.vector.ImageVector,
    focused: Boolean,
    fraction: Float = 0f,
    done: Boolean = false,
    corner: String? = null,
) {
    Box(
        Modifier
            .size(size)
            .clip(CardShape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.10f), CardShape),
    ) {
        SoulSyncArtwork(url = url, contentDescription = title, fallbackIcon = fallback, modifier = Modifier.fillMaxSize())
        if (fraction > 0f && !done) {
            ListenBar(fraction, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp))
        }
        if (done) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(7.dp).size(22.dp).clip(CircleShape).background(SoulSyncColors.Accent),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Check, contentDescription = "Finished", tint = Color.White, modifier = Modifier.size(14.dp)) }
        }
        if (!corner.isNullOrBlank()) {
            Text(
                corner,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.84f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

/** a card on a shelf: art, title, one line under it */
@Composable
private fun ListenCard(
    /** its own on the page, for Back */
    id: String,
    title: String,
    line: String?,
    artUrl: String?,
    fallback: androidx.compose.ui.graphics.vector.ImageVector,
    width: Dp,
    fraction: Float = 0f,
    done: Boolean = false,
    corner: String? = null,
    here: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .width(width)
            .keptCard(id)
            .dpadFocusable(CardShape, scaleOnFocus = true, drawRim = false)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ListenArt(artUrl, title, width, fallback, focused || here, fraction, done, corner)
        Text(title, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!line.isNullOrBlank()) {
            Text(line, color = if (here) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.56f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * the backdrop every listening page sits on: the art's colour and the art
 * itself, faded right. scrolling only moves as far as focus needs (the album
 * page's rule): the tv's own rule pulled the hero to the middle and pushed
 * the title off the top
 */
@Composable
private fun ListenBackdrop(artUrl: String?, content: @Composable () -> Unit) = CalmScroll { ListenBackdropInner(artUrl, content) }

/** only scrolls as far as focus needs */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun CalmScroll(on: Boolean = true, content: @Composable () -> Unit) {
    if (!on) return content()
    val calm = rememberCinemaViewportSpec()
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides calm, content = content)
}

@Composable
private fun ListenBackdropInner(artUrl: String?, content: @Composable () -> Unit) {
    val isTv = LocalIsTv.current
    val ambient = rememberMusicAmbientColor(artUrl)
    Box(Modifier.fillMaxSize().background(ambient)) {
        if (!artUrl.isNullOrBlank()) {
            AsyncImage(
                model = artUrl,
                imageLoader = LocalSoulSyncImageLoader.current,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = if (isTv) {
                    Modifier.align(Alignment.TopEnd).fillMaxWidth(0.62f).fillMaxHeight(0.7f).alpha(0.30f)
                } else {
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(380.dp).alpha(0.28f)
                },
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to ambient, (if (isTv) 0.38f else 0f) to ambient, (if (isTv) 0.52f else 0.42f) to ambient.copy(alpha = 0.88f), 0.8f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.15f), 0.45f to ambient.copy(alpha = 0.86f), 0.75f to SoulSyncColors.Ink, 1f to SoulSyncColors.Ink)))
        content()
    }
}

/**
 * the top of a hub or a title page: big art, a small accent word over the
 * title, the lines under it, how far in you are, then the buttons
 */
@Composable
private fun ListenHero(
    artUrl: String?,
    title: String,
    eyebrow: String?,
    lines: List<String>,
    fallback: androidx.compose.ui.graphics.vector.ImageVector,
    fraction: Float = 0f,
    progressLabel: String? = null,
    artSize: Dp = 220.dp,
    onArtClick: (() -> Unit)? = null,
    below: (@Composable () -> Unit)? = null,
    buttons: @Composable () -> Unit,
) {
    val isTv = LocalIsTv.current
    val text: @Composable (Modifier) -> Unit = { mod ->
        Column(mod, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = if (isTv) Alignment.Start else Alignment.CenterHorizontally) {
            if (!eyebrow.isNullOrBlank()) {
                Text(eyebrow.uppercase(), color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                title,
                color = Color.White,
                fontSize = if (isTv) 32.sp else 24.sp,
                lineHeight = if (isTv) 36.sp else 28.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (isTv) null else androidx.compose.ui.text.style.TextAlign.Center,
            )
            lines.filter { it.isNotBlank() }.forEachIndexed { i, line ->
                Text(
                    line,
                    color = Color.White.copy(alpha = if (i == 0) 0.88f else 0.6f),
                    fontSize = if (i == 0) 16.sp else 13.5.sp,
                    fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (fraction > 0f) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                    ListenBar(fraction, Modifier.width(if (isTv) 220.dp else 160.dp))
                    if (!progressLabel.isNullOrBlank()) Text(progressLabel, color = Color.White.copy(alpha = 0.78f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(6.dp))
            buttons()
            below?.invoke()
        }
    }
    val art: @Composable () -> Unit = {
        Box(
            Modifier
                .size(artSize)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
                .then(if (onArtClick != null && !isTv) Modifier.clickable(onClick = onArtClick) else Modifier),
        ) {
            SoulSyncArtwork(url = artUrl, contentDescription = title, fallbackIcon = fallback, modifier = Modifier.fillMaxSize())
        }
    }
    if (isTv) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(30.dp),
            modifier = Modifier.fillMaxWidth().padding(start = TvPageEdge, end = 40.dp, top = 8.dp, bottom = 6.dp),
        ) {
            art()
            text(Modifier.weight(1f))
        }
    } else {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            art()
            text(Modifier.fillMaxWidth())
        }
    }
}

/**
 * the buttons under a hero. they wrap: a phone can't take six in a line
 * (the book page's resume, start over, chapters, finished, rate, more)
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun HeroButtons(content: @Composable () -> Unit) {
    val isTv = LocalIsTv.current
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp, if (isTv) Alignment.Start else Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(top = 2.dp),
    ) { content() }
}

/** "Resume", "Play": the one primary button. on a tv the page opens on it */
@Composable
private fun PrimaryListenButton(label: String, focus: FocusRequester?, onFocus: (Boolean) -> Unit = {}, onClick: () -> Unit) {
    TvHeroButton(
        label = label,
        icon = Icons.Default.PlayArrow,
        primary = true,
        modifier = Modifier
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .onFocusChanged { onFocus(it.isFocused || it.hasFocus) },
        onClick = onClick,
    )
}

/** a phone shows the long text inline (3 lines, tap for all); a tv opens the side panel */
@Composable
private fun AboutText(title: String, subtitle: String?, body: String, modifier: Modifier = Modifier) {
    val isTv = LocalIsTv.current
    var open by remember(body) { mutableStateOf(false) }
    if (isTv) {
        TvFocusableSynopsis(text = body, onOpen = { open = true }, modifier = modifier)
        if (open) TvTextPanel(title, subtitle, body) { open = false }
    } else {
        Text(
            body,
            color = Color.White.copy(alpha = 0.84f),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            maxLines = if (open) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier.clickable { open = !open },
        )
    }
}

/** the hero holds the top: focus on its buttons scrolls the page home, title and all */
@Composable
internal fun Modifier.holdsTop(state: androidx.compose.foundation.lazy.LazyListState): Modifier {
    val scope = rememberCoroutineScope()
    return this.onFocusChanged { if (it.hasFocus && (state.firstVisibleItemIndex != 0 || state.firstVisibleItemScrollOffset != 0)) scope.launch { state.animateScrollToItem(0) } }
}

/**
 * asks once and holds the page's start: a tv lands on play, a key press stops
 * the asking. [there]: play is on the page. where it comes later it's asked for
 * again then, or the remote stays on a card that's pushed off the screen by it.
 */
@Composable
private fun rememberOpenOnPlay(key: Any, there: Boolean = true): Triple<FocusRequester, (Boolean) -> Unit, Modifier> {
    val isTv = LocalIsTv.current
    val focus = remember { FocusRequester() }
    var holds by remember(key) { mutableStateOf(false) }
    var acted by remember(key) { mutableStateOf(false) }
    val cards = LocalCardReturn.current
    if (isTv) FocusOnOpen(key to there, focus, holds = { holds }, userActed = { acted || cards?.acted == true })
    val watcher = Modifier.onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) acted = true; false }
    return Triple(focus, { f: Boolean -> holds = f }, watcher)
}

// ── audiobooks ─────────────────────────────────────────────────────────────

private fun bookPlayable(api: PlayerApiClient, book: OwnedBook) = ActivePlayable(
    itemType = "audiobook",
    itemId = book.asin,
    title = book.title,
    subtitle = book.author.orEmpty(),
    artworkUrl = api.artwork.resolve(book.coverUrl),
    streamUrl = api.streamUrl("audiobook", book.asin),
)

private fun bookLine(book: OwnedBook): String? =
    BookShelf.sequenceNumber(book.seriesSequence)?.let { n -> "Book ${if (n % 1.0 == 0.0) n.toLong() else n}" }
        ?: book.author

@Composable
fun AudiobooksScreen(
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onBookClick: (OwnedBook) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val warmHit = HomeWarmCache.baseUrl == api.baseUrl && HomeWarmCache.books.isNotEmpty()
    var books by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.books else emptyList()) }
    var isLoading by remember(api.baseUrl) { mutableStateOf(!warmHit) }
    var failed by remember(api.baseUrl) { mutableStateOf(false) }
    var progress by rememberKept("progress", api.baseUrl) { mutableStateOf<List<ProgressRow>>(emptyList()) }
    var finished by rememberKept("finished", api.baseUrl) { mutableStateOf<Set<String>>(emptySet()) }
    var attempt by remember { mutableStateOf(0) }
    var sort by rememberKept("sort") { mutableStateOf("added") }
    val tick = ProgressTicks.tick

    LaunchedEffect(api, attempt) {
        if (books.isEmpty()) isLoading = true
        failed = false
        when (val r = api.fetchAudiobooks()) {
            is MusicApiResult.Success -> {
                books = r.data
                HomeWarmCache.books = r.data
            }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> failed = books.isEmpty()
        }
        isLoading = false
    }
    // where you are: fresh each time something was played
    LaunchedEffect(api, tick) {
        (api.fetchListening() as? MusicApiResult.Success)?.let { progress = it.data }
        (api.fetchWatchedIds("audiobook") as? MusicApiResult.Success)?.let { finished = it.data }
    }
    // a link to one book (a review, a rating): open it once the list is here
    LaunchedEffect(books) {
        val want = TitleLinks.audiobook ?: return@LaunchedEffect
        books.firstOrNull { it.asin == want }?.let {
            TitleLinks.audiobook = null
            onBookClick(it)
        }
    }

    if (isLoading && books.isEmpty()) {
        LoadingBox()
        return
    }
    if (failed) {
        RetryBox("Couldn't load your audiobooks") { attempt++ }
        return
    }
    if (books.isEmpty()) {
        EmptyPage("Audiobooks", "No audiobooks yet", "Books show up here once SoulSync has them in your library.")
        return
    }

    val listening = remember(books, progress) { BookShelf.listening(books, progress) }
    val series = remember(books) { BookShelf.series(books) }
    val recent = remember(books) { BookShelf.recentlyAdded(books).take(18) }
    val hours = remember(books) { books.sumOf { it.runtimeMinutes ?: 0 } / 60 }
    // the hero: the book you're in the middle of, else the next one of a series you've begun, else the newest
    val heroListening = listening.firstOrNull()
    val heroBook = heroListening?.book
        ?: series.firstOrNull { s -> s.books.any { it.asin in finished } }?.let { BookShelf.upNext(it, finished) }
        ?: recent.firstOrNull()
    val heroResumeMs = ((heroListening?.positionSec ?: 0.0) * 1000).toLong()
    val (playFocus, onPlayFocus, keyWatch) = rememberOpenOnPlay("books")
    val cardW = if (isTv) 158.dp else 124.dp
    val sorted = remember(books, sort) {
        when (sort) {
            "title" -> books.sortedBy { it.title.lowercase().removePrefix("the ") }
            "author" -> books.sortedWith(compareBy<OwnedBook>({ it.author.orEmpty().lowercase() }, { it.title.lowercase() }))
            else -> BookShelf.recentlyAdded(books)
        }
    }

    ListenBackdrop(api.artwork.resolve(heroBook?.coverUrl)) {
        BoxWithConstraints(Modifier.fillMaxSize().then(keyWatch)) {
            val gap = if (isTv) 18.dp else 12.dp
            val room = maxWidth - edge() - 16.dp
            val columns = ((room + gap) / (cardW + gap)).toInt().coerceAtLeast(2)
            val gridW = (room - gap * (columns - 1)) / columns
            val hubState = keptList("hub")
            LazyColumn(state = hubState, contentPadding = PaddingValues(bottom = 48.dp), modifier = Modifier.fillMaxSize()) {
                val bookTitle: @Composable () -> Unit = { HubTitle("Audiobooks", listOfNotNull("${books.size} ${if (books.size == 1) "book" else "books"}", hours.takeIf { it > 0 }?.let { "$it hours" }).joinToString(" · ")) }
                if (heroBook == null) item(key = "title") { bookTitle() }
                if (heroBook != null) item(key = "hero") {
                    Column(Modifier.holdsTop(hubState)) {
                    bookTitle()
                    val resumeLabel = if (heroResumeMs > 0) "Resume" else "Play"
                    ListenHero(
                        artUrl = api.artwork.resolve(heroBook.coverUrl),
                        title = heroBook.title,
                        eyebrow = when {
                            heroListening != null -> "Continue listening"
                            heroBook.asin != recent.firstOrNull()?.asin -> BookShelf.seriesLine(heroBook) ?: "Up next"
                            else -> "Newest on your shelf"
                        },
                        lines = listOfNotNull(heroBook.author?.let { "By $it" }, heroBook.narrator?.let { "Narrated by $it" }),
                        fallback = Icons.Default.Headphones,
                        fraction = heroListening?.fraction ?: 0f,
                        progressLabel = heroListening?.left,
                        artSize = if (isTv) 200.dp else 200.dp,
                    ) {
                        HeroButtons {
                            PrimaryListenButton(resumeLabel, playFocus, onPlayFocus) {
                                coordinator.playAudio(bookPlayable(api, heroBook).resumeAt(heroResumeMs))
                            }
                            TvHeroButton(label = "Details", icon = Icons.AutoMirrored.Filled.FormatListBulleted, onClick = { onBookClick(heroBook) })
                        }
                    }
                    }
                }
                val moreListening = listening.drop(1)
                if (moreListening.isNotEmpty()) item(key = "listening") {
                    Shelf("Continue listening") {
                        items(moreListening, key = { "l-" + it.book.asin }) { l ->
                            ListenCard("l-" + l.book.asin, l.book.title, l.left, api.artwork.resolve(l.book.coverUrl), Icons.Default.Headphones, cardW, fraction = l.fraction) {
                                coordinator.playAudio(bookPlayable(api, l.book).resumeAt((l.positionSec * 1000).toLong()))
                            }
                        }
                    }
                }
                series.take(6).forEach { s ->
                    item(key = "series-" + s.title) {
                        val done = s.books.count { it.asin in finished }
                        Shelf(s.title, listOfNotNull("${s.count} books", done.takeIf { it > 0 }?.let { "$it finished" }).joinToString(" · ")) {
                            items(s.books, key = { "s-" + s.title + it.asin }) { b ->
                                val l = listening.firstOrNull { it.book.asin == b.asin }
                                ListenCard(
                                    "s-" + s.title + b.asin, b.title, l?.left ?: BookShelf.runtime(b.runtimeMinutes) ?: b.author, api.artwork.resolve(b.coverUrl), Icons.Default.Headphones, cardW,
                                    fraction = l?.fraction ?: 0f,
                                    done = b.asin in finished,
                                    corner = BookShelf.sequenceNumber(b.seriesSequence)?.let { n -> "#" + (if (n % 1.0 == 0.0) n.toLong() else n) },
                                ) { onBookClick(b) }
                            }
                        }
                    }
                }
                item(key = "recent") {
                    Shelf("Recently added") {
                        items(recent, key = { "r-" + it.asin }) { b ->
                            ListenCard("r-" + b.asin, b.title, bookLine(b), api.artwork.resolve(b.coverUrl), Icons.Default.Headphones, cardW, done = b.asin in finished) { onBookClick(b) }
                        }
                    }
                }
                item(key = "all-head") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(start = edge(), end = 24.dp, top = 26.dp, bottom = 12.dp),
                    ) {
                        Text("All books", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 8.dp))
                        listOf("added" to "Recently added", "title" to "Title", "author" to "Author").forEach { (k, label) ->
                            SortPill(label, sort == k) { sort = k }
                        }
                    }
                }
                sorted.chunked(columns).forEachIndexed { i, row ->
                    item(key = "grid-$sort-$i") {
                        Row(horizontalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 12.dp), modifier = Modifier.padding(start = edge(), end = 16.dp, bottom = 16.dp)) {
                            row.forEach { b ->
                                val l = listening.firstOrNull { it.book.asin == b.asin }
                                ListenCard("a-" + b.asin, b.title, b.author, api.artwork.resolve(b.coverUrl), Icons.Default.Headphones, gridW, fraction = l?.fraction ?: 0f, done = b.asin in finished) { onBookClick(b) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SortPill(label: String, on: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(
        label,
        color = when {
            focused -> SoulSyncColors.Ink
            on -> Color.White
            else -> Color.White.copy(alpha = 0.7f)
        },
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(CircleShape)
            .background(
                when {
                    focused -> Color.White
                    on -> SoulSyncColors.Accent.copy(alpha = 0.32f)
                    else -> Color.White.copy(alpha = 0.08f)
                },
            )
            .border(1.dp, if (on && !focused) SoulSyncColors.Accent else Color.Transparent, CircleShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .dpadFocusable(CircleShape, drawRim = false)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    )
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

@Composable
fun AudiobookDetailScreen(
    book: OwnedBook,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onBookClick: (OwnedBook) -> Unit = {},
) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    var about by remember(book.asin) { mutableStateOf<BookAbout?>(null) }
    var chapters by remember(book.asin) { mutableStateOf<List<VideoChapter>>(emptyList()) }
    var finished by remember(book.asin) { mutableStateOf(false) }
    var durationSec by remember(book.asin) { mutableStateOf<Double?>(book.runtimeMinutes?.let { it * 60.0 }) }
    LaunchedEffect(book.asin, api) {
        coroutineScope {
            launch { (api.fetchBookAbout(book.asin) as? MusicApiResult.Success)?.let { about = it.data } }
            launch { (api.fetchBookChapters(book.asin) as? MusicApiResult.Success)?.let { chapters = it.data } }
            launch { (api.fetchWatchedIds("audiobook") as? MusicApiResult.Success)?.let { finished = book.asin in it.data } }
            launch {
                (api.fetchListening() as? MusicApiResult.Success)?.data
                    ?.firstOrNull { it.itemType == "audiobook" && it.itemId == book.asin }
                    ?.durationSeconds?.let { durationSec = it }
            }
        }
    }
    val resumeMs = rememberResumePoint(api, "audiobook", book.asin)
    val cover = api.artwork.resolve(book.coverUrl)
    val playable = bookPlayable(api, book)
    val fraction = durationSec?.takeIf { it > 0 && resumeMs > 0 }?.let { (resumeMs / 1000.0 / it).toFloat() } ?: 0f
    val story = about?.about
    val rate = remember(book.asin) {
        RateTarget("audiobook", book.asin, net.ssync.player.RateMeta(title = book.title, subtitle = book.author, artwork = book.coverUrl, href = "/player/audiobooks/${book.asin}"))
    }
    val menu = MediaContextItem(
        itemType = "audiobook",
        itemId = book.asin,
        title = book.title,
        subtitle = book.author.orEmpty(),
        artworkUrl = cover,
        actionsOnly = true,
        groupTitle = book.title,
    )
    val toggleFinished: () -> Unit = {
        val next = !finished
        finished = next
        scope.launch { api.markWatched("audiobook", book.asin, watched = next) }
    }
    val currentChapter = chapters.indexOfLast { it.startMs <= resumeMs }.takeIf { resumeMs > 0 }
    val (playFocus, onPlayFocus, keyWatch) = rememberOpenOnPlay("book:" + book.asin)
    var showChapters by remember(book.asin) { mutableStateOf(false) }
    val listState = keptList("page")
    val openContext = LocalMediaContextMenu.current
    val meta = listOfNotNull(
        BookShelf.runtime(book.runtimeMinutes),
        story?.releaseDate?.take(4),
        story?.genres?.firstOrNull(),
        chapters.size.takeIf { it > 1 }?.let { "$it chapters" },
    ).joinToString("  ·  ")

    ListenBackdrop(cover) {
        LazyColumn(state = listState, contentPadding = PaddingValues(top = if (isTv) 26.dp else 60.dp, bottom = 48.dp), modifier = Modifier.fillMaxSize().then(keyWatch)) {
            item(key = "hero") {
                Box(Modifier.holdsTop(listState)) {
                ListenHero(
                    artUrl = cover,
                    title = book.title,
                    eyebrow = BookShelf.seriesLine(book),
                    lines = listOfNotNull(
                        listOfNotNull(book.author?.let { "By $it" }, book.narrator?.let { "Narrated by $it" }).joinToString("  ·  ").takeIf { it.isNotBlank() },
                        listOfNotNull(meta.takeIf { it.isNotBlank() }, story?.rating?.average?.let { "★ %.1f".format(it) + (story.rating?.count?.takeIf { c -> c > 0 }?.let { c -> " (${compactCount(c)})" } ?: "") }).joinToString("  ·  ").takeIf { it.isNotBlank() },
                    ),
                    fallback = Icons.Default.Headphones,
                    fraction = if (finished) 0f else fraction,
                    progressLabel = when {
                        currentChapter != null && chapters.size > 1 -> "Chapter ${currentChapter + 1} of ${chapters.size} · " + (BookShelf.timeLeft(resumeMs / 1000.0, durationSec) ?: "")
                        else -> BookShelf.timeLeft(resumeMs / 1000.0, durationSec)
                    },
                    artSize = if (isTv) 236.dp else 220.dp,
                    below = story?.summary?.takeIf { it.isNotBlank() }?.let { s ->
                        {
                            Spacer(Modifier.height(10.dp))
                            AboutText(book.title, story.subtitle, s, Modifier.fillMaxWidth(if (isTv) 0.82f else 1f))
                        }
                    },
                ) {
                    HeroButtons {
                        PrimaryListenButton(if (resumeMs > 0 && !finished) "Resume" else "Play", playFocus, onPlayFocus) {
                            coordinator.playAudio(playable.resumeAt(if (finished) 0L else resumeMs))
                        }
                        if (resumeMs > 0) TvStartOverButton(visible = true) { coordinator.playAudio(playable.startOverFrom(resumeMs)) }
                        if (chapters.size > 1) TvHeroButton(label = "Chapters", icon = Icons.AutoMirrored.Filled.FormatListBulleted, onClick = { showChapters = true })
                        TvHeroButton(
                            label = if (finished) "Finished" else "Mark finished",
                            icon = if (finished) Icons.Default.CheckCircle else Icons.Default.Check,
                            active = finished,
                            onClick = toggleFinished,
                        )
                        TvRateButton(api, rate, book.title, book.author, book.coverUrl)
                        TvHeroButton(label = "More", icon = Icons.Default.MoreHoriz, onClick = { openContext(menu) })
                    }
                }
                }
            }
            val series = about?.series.orEmpty()
            if (series.size > 1) item(key = "series") {
                Shelf(book.seriesTitle?.takeIf { it.isNotBlank() } ?: "In this series", "${series.size} on your shelf") {
                    items(series, key = { "s-" + it.asin }) { b ->
                        val here = b.asin == book.asin
                        ListenCard(
                            "series-" + b.asin,
                            b.title,
                            if (here) "You're here" else bookLine(b),
                            api.artwork.resolve(b.coverUrl), Icons.Default.Headphones, if (isTv) 150.dp else 118.dp,
                            corner = BookShelf.sequenceNumber(b.seriesSequence)?.let { n -> "#" + (if (n % 1.0 == 0.0) n.toLong() else n) },
                            here = here,
                        ) { if (!here) onBookClick(b) }
                    }
                }
            }
            val byAuthor = about?.byAuthor.orEmpty()
            if (byAuthor.isNotEmpty()) item(key = "author") {
                Shelf("More by ${book.author ?: "this author"}") {
                    items(byAuthor, key = { "a-" + it.asin }) { b ->
                        ListenCard("more-" + b.asin, b.title, BookShelf.seriesLine(b) ?: BookShelf.runtime(b.runtimeMinutes), api.artwork.resolve(b.coverUrl), Icons.Default.Headphones, if (isTv) 150.dp else 118.dp) { onBookClick(b) }
                    }
                }
            }
            item(key = "reviews") {
                Box(Modifier.padding(start = edge(), end = 24.dp, top = 22.dp)) { ServerReviewsSection(api, rate, book.title) }
            }
        }
    }
    if (showChapters) {
        ChapterSheet(book.title, chapters, currentChapter, onDismiss = { showChapters = false }) { ch ->
            showChapters = false
            coordinator.playAudio(playable.copy(startIntent = StartIntent.RESUME, resumePositionMs = ch.startMs.coerceAtLeast(1L)))
        }
    }
}

private fun compactCount(n: Int): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0).replace(".0M", "M")
    n >= 1_000 -> "${n / 1_000}K"
    else -> n.toString()
}

/** every chapter with its start; the one you're in is marked and focused first */
@Composable
private fun ChapterSheet(title: String, chapters: List<VideoChapter>, current: Int?, onDismiss: () -> Unit, onPick: (VideoChapter) -> Unit) {
    AdaptiveTvSheet(onDismissRequest = onDismiss, containerColor = SoulSyncColors.Panel2, panelWidth = 460.dp) {
        val first = remember { FocusRequester() }
        val state = rememberLazyListState(initialFirstVisibleItemIndex = (current ?: 0).coerceAtLeast(0))
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        Text("Chapters", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 20.dp, top = 6.dp))
        Text(title, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 20.dp, bottom = 8.dp))
        LazyColumn(state = state, modifier = Modifier.fillMaxWidth().height(520.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            items(chapters.size) { i ->
                val ch = chapters[i]
                val isCurrent = i == current
                var focused by remember { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (i == (current ?: 0)) Modifier.focusRequester(first) else Modifier)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (focused) Color.White else if (isCurrent) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.Transparent)
                        .onFocusChanged { focused = it.isFocused || it.hasFocus }
                        .dpadFocusable(RoundedCornerShape(10.dp), drawRim = false)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onPick(ch) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    val fg = if (focused) SoulSyncColors.Ink else Color.White
                    val name = BookShelf.chapterName(ch.title, i)
                    // "1  Chapter 1" says it twice: the number only beside a real name
                    if (!name.startsWith("Chapter ${i + 1}")) Text("${i + 1}", color = fg.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.width(26.dp))
                    Text(name, color = fg, fontSize = 14.5.sp, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (isCurrent) Text("Now", color = if (focused) SoulSyncColors.Ink else SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(clock(ch.startMs), color = fg.copy(alpha = 0.6f), fontSize = 12.5.sp)
                }
            }
        }
    }
}

// ── podcasts ───────────────────────────────────────────────────────────────

/** feeds already read this session: a show opens at once from the hub */
internal object PodcastFeeds {
    val shows = mutableMapOf<String, PodcastShow>()

    /** the hub's: only the newest episodes of each show, and those you're in the middle of */
    val newest = mutableMapOf<String, PodcastShow>()

    /** how many episodes of a show the hub asks for */
    const val NEWEST = 40

    /** what there is of a show already, and whether that's all of it */
    fun have(feedUrl: String): Pair<PodcastShow?, Boolean> {
        shows[feedUrl]?.let { return it to true }
        val some = newest[feedUrl]
        return some to (some != null && some.episodes.size < NEWEST)
    }
}

private fun episodePlayable(api: PlayerApiClient, sub: PodcastSub, ep: PodcastEpisode, resumeMs: Long = 0L) = ActivePlayable(
    itemType = "podcast_episode",
    itemId = PodcastShelf.episodeKey(ep),
    title = ep.title,
    subtitle = sub.title,
    artworkUrl = api.artwork.resolve(ep.artworkUrl ?: sub.artworkUrl),
    streamUrl = ep.enclosureUrl?.let { api.podcastAudioUrl(it) }.orEmpty(),
).resumeAt(resumeMs)

@Composable
fun PodcastsScreen(
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onPodcastClick: (PodcastSub) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val warmHit = HomeWarmCache.baseUrl == api.baseUrl && HomeWarmCache.podcasts.isNotEmpty()
    var subs by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.podcasts else emptyList()) }
    var isLoading by remember(api.baseUrl) { mutableStateOf(!warmHit) }
    var failed by remember(api.baseUrl) { mutableStateOf(false) }
    var shows by rememberKept("shows", api.baseUrl) { mutableStateOf<List<Pair<PodcastSub, PodcastShow>>>(emptyList()) }
    var progress by rememberKept("progress", api.baseUrl) { mutableStateOf<List<ProgressRow>>(emptyList()) }
    var played by rememberKept("played", api.baseUrl) { mutableStateOf<Set<String>>(emptySet()) }
    var attempt by remember { mutableStateOf(0) }
    val tick = ProgressTicks.tick

    LaunchedEffect(api, attempt) {
        if (subs.isEmpty()) isLoading = true
        failed = false
        when (val r = api.fetchPodcastSubs()) {
            is MusicApiResult.Success -> {
                subs = r.data
                HomeWarmCache.podcasts = r.data
            }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> failed = subs.isEmpty()
        }
        isLoading = false
    }
    // the newest episodes need each show's feed: four at a time (the server caches them)
    LaunchedEffect(subs) {
        if (subs.isEmpty()) return@LaunchedEffect
        val gate = Semaphore(4)
        shows = coroutineScope {
            subs.take(24).map { sub ->
                async {
                    gate.withPermit {
                        val show = PodcastFeeds.have(sub.feedUrl).first
                            ?: (api.fetchPodcastShow(sub.feedUrl, newest = PodcastFeeds.NEWEST) as? MusicApiResult.Success)?.data?.also { PodcastFeeds.newest[sub.feedUrl] = it }
                        show?.let { sub to it }
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }
    LaunchedEffect(api, tick) {
        (api.fetchListening() as? MusicApiResult.Success)?.let { progress = it.data.filter { r -> r.itemType == "podcast_episode" } }
        (api.fetchWatchedIds("podcast_episode") as? MusicApiResult.Success)?.let { played = it.data }
    }

    if (isLoading && subs.isEmpty()) {
        LoadingBox()
        return
    }
    if (failed) {
        RetryBox("Couldn't load your podcasts") { attempt++ }
        return
    }
    if (subs.isEmpty()) {
        EmptyPage("Podcasts", "No podcasts yet", "Follow a podcast on SoulSync's Podcasts page and its episodes show up here.")
        return
    }

    val now = System.currentTimeMillis() / 1000
    val latest = remember(shows) { PodcastShelf.latest(shows) }
    val byKey = remember(shows) {
        shows.flatMap { (sub, show) -> show.episodes.map { PodcastShelf.episodeKey(it) to (sub to it) } }.toMap()
    }
    val inProgress = remember(progress) { progress.filter { !it.finished && it.positionSeconds > 0 } }
    val resumeRow = inProgress.firstOrNull { it.itemId in byKey }
    val resume = resumeRow?.let { byKey[it.itemId] }
    val heroEp = resume ?: latest.firstOrNull { PodcastShelf.episodeKey(it.episode) !in played }?.let { it.sub to it.episode }
    val newCount = remember(shows, played) {
        shows.associate { (sub, show) ->
            sub.id to show.episodes.count { PodcastShelf.state(it, played, emptySet(), now) == PodcastShelf.State.NEW }
        }
    }
    val (playFocus, onPlayFocus, keyWatch) = rememberOpenOnPlay("podcasts", there = heroEp != null)
    val cardW = if (isTv) 158.dp else 124.dp

    ListenBackdrop(api.artwork.resolve(heroEp?.let { it.second.artworkUrl ?: it.first.artworkUrl })) {
        BoxWithConstraints(Modifier.fillMaxSize().then(keyWatch)) {
            val gap = if (isTv) 18.dp else 12.dp
            val room = maxWidth - edge() - 16.dp
            val columns = ((room + gap) / (cardW + gap)).toInt().coerceAtLeast(2)
            val gridW = (room - gap * (columns - 1)) / columns
            val hubState = keptList("hub")
            val moreProgress = inProgress.mapNotNull { r -> byKey[r.itemId]?.let { Triple(r, it.first, it.second) } }.drop(1)
            // the episodes come after the shows and go above them: a show the
            // remote went to meanwhile stays where you see it
            val onRow = remember { intArrayOf(-1) }
            val above = 2 + (if (moreProgress.isNotEmpty()) 1 else 0) + (if (latest.isNotEmpty()) 1 else 0)
            val headRoom = with(androidx.compose.ui.platform.LocalDensity.current) { 110.dp.roundToPx() }
            val cards = LocalCardReturn.current
            LaunchedEffect(above, heroEp != null) {
                if (isTv && onRow[0] >= 0 && cards?.acted == true) hubState.scrollToItem(above + onRow[0], -headRoom)
            }
            LazyColumn(state = hubState, contentPadding = PaddingValues(bottom = 48.dp), modifier = Modifier.fillMaxSize()) {
                val podTitle: @Composable () -> Unit = { HubTitle("Podcasts", "${subs.size} ${if (subs.size == 1) "show" else "shows"}") }
                if (heroEp == null) item(key = "title") { podTitle() }
                if (heroEp != null) item(key = "hero") {
                    Column(Modifier.holdsTop(hubState)) {
                    podTitle()
                    val (sub, ep) = heroEp
                    val pos = resumeRow?.takeIf { resume != null }
                    ListenHero(
                        artUrl = api.artwork.resolve(ep.artworkUrl ?: sub.artworkUrl),
                        title = ep.title,
                        eyebrow = if (pos != null) "Continue listening" else "Newest episode",
                        lines = listOfNotNull(
                            sub.title,
                            listOfNotNull(PodcastShelf.age(PodcastShelf.pubEpoch(ep.pubDate), now), PodcastShelf.length(ep.durationSeconds)).joinToString("  ·  "),
                        ),
                        fallback = Icons.Default.Podcasts,
                        fraction = pos?.progressFraction ?: 0f,
                        progressLabel = pos?.let { BookShelf.timeLeft(it.positionSeconds, it.durationSeconds) },
                        artSize = 200.dp,
                    ) {
                        HeroButtons {
                            PrimaryListenButton(if (pos != null) "Resume" else "Play", playFocus, onPlayFocus) {
                                coordinator.playAudio(episodePlayable(api, sub, ep, ((pos?.positionSeconds ?: 0.0) * 1000).toLong()))
                            }
                            TvHeroButton(label = "Show", icon = Icons.Default.Podcasts, onClick = { onPodcastClick(sub) })
                        }
                    }
                    }
                }
                if (moreProgress.isNotEmpty()) item(key = "listening") {
                    Shelf("Continue listening") {
                        items(moreProgress, key = { "p-" + it.first.itemId }) { (row, sub, ep) ->
                            ListenCard("p-" + row.itemId, ep.title, sub.title, api.artwork.resolve(ep.artworkUrl ?: sub.artworkUrl), Icons.Default.Podcasts, cardW, fraction = row.progressFraction) {
                                coordinator.playAudio(episodePlayable(api, sub, ep, (row.positionSeconds * 1000).toLong()))
                            }
                        }
                    }
                }
                if (latest.isNotEmpty()) item(key = "latest") {
                    Shelf("New episodes", "from your shows") {
                        items(latest, key = { "n-" + it.sub.id + PodcastShelf.episodeKey(it.episode) }) { l ->
                            val key = PodcastShelf.episodeKey(l.episode)
                            ListenCard(
                                "n-" + l.sub.id + key,
                                l.episode.title,
                                listOfNotNull(l.sub.title, PodcastShelf.age(l.epochSec, now)).joinToString(" · "),
                                api.artwork.resolve(l.episode.artworkUrl ?: l.sub.artworkUrl), Icons.Default.Podcasts, if (isTv) 190.dp else 150.dp,
                                fraction = inProgress.firstOrNull { it.itemId == key }?.progressFraction ?: 0f,
                                done = key in played,
                            ) {
                                val row = inProgress.firstOrNull { it.itemId == key }
                                coordinator.playAudio(episodePlayable(api, l.sub, l.episode, ((row?.positionSeconds ?: 0.0) * 1000).toLong()))
                            }
                        }
                    }
                }
                item(key = "shows-head") {
                    Text("Your shows", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = edge(), top = 26.dp, bottom = 12.dp))
                }
                subs.chunked(columns).forEachIndexed { i, row ->
                    item(key = "shows-$i") {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 12.dp),
                            modifier = Modifier.padding(start = edge(), end = 16.dp, bottom = 16.dp)
                                .onFocusChanged { if (it.hasFocus) onRow[0] = i else if (onRow[0] == i) onRow[0] = -1 },
                        ) {
                            row.forEach { sub ->
                                val n = newCount[sub.id] ?: 0
                                ListenCard(
                                    "show-" + sub.id, sub.title, sub.author, api.artwork.resolve(sub.artworkUrl), Icons.Default.Podcasts, gridW,
                                    corner = n.takeIf { it > 0 }?.let { "$it new" },
                                ) { onPodcastClick(sub) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PodcastDetailScreen(
    sub: PodcastSub,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onDeviceRevoked: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    var show by remember(sub.feedUrl) { mutableStateOf(PodcastFeeds.have(sub.feedUrl).first) }
    // the hub's newest episodes open the page; counting and marking wait for all of them
    var whole by remember(sub.feedUrl) { mutableStateOf(PodcastFeeds.have(sub.feedUrl).second) }
    var isLoading by remember(sub.feedUrl) { mutableStateOf(show == null) }
    var failed by remember(sub.feedUrl) { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    var played by rememberKept("played", sub.id) { mutableStateOf<Set<String>>(emptySet()) }
    var progress by rememberKept("progress", sub.id) { mutableStateOf<Map<String, ProgressRow>>(emptyMap()) }
    var filter by rememberKept("filter", sub.id) { mutableStateOf("all") }
    val tick = ProgressTicks.tick

    LaunchedEffect(sub.feedUrl, api, attempt) {
        failed = false
        when (val r = api.fetchPodcastShow(sub.feedUrl)) {
            is MusicApiResult.Success -> {
                show = r.data
                whole = true
                PodcastFeeds.shows[sub.feedUrl] = r.data
            }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> failed = show == null
        }
        isLoading = false
    }
    LaunchedEffect(sub.id, api, tick) {
        (api.fetchWatchedIds("podcast_episode") as? MusicApiResult.Success)?.let { played = it.data }
        (api.fetchListening() as? MusicApiResult.Success)?.let { r ->
            progress = r.data.filter { it.itemType == "podcast_episode" }.associateBy { it.itemId }
        }
    }

    if (isLoading && show == null) {
        LoadingBox()
        return
    }
    val s = show
    if (s == null || failed) {
        RetryBox("Couldn't load ${sub.title}") { attempt++ }
        return
    }
    val now = System.currentTimeMillis() / 1000
    val episodes = s.episodes
    val keys = remember(episodes) { episodes.map { PodcastShelf.episodeKey(it) } }
    val allPlayed = keys.isNotEmpty() && keys.all { it in played }
    val art = api.artwork.resolve(s.artworkUrl ?: sub.artworkUrl)
    // play: where you left off, else the newest you haven't heard, else the newest
    val resumeEp = episodes.firstOrNull { ep -> progress[PodcastShelf.episodeKey(ep)]?.let { !it.finished && it.positionSeconds > 0 } == true }
    val nextEp = resumeEp ?: episodes.firstOrNull { it.enclosureUrl != null && PodcastShelf.episodeKey(it) !in played } ?: episodes.firstOrNull { it.enclosureUrl != null }
    val nextPos = resumeEp?.let { progress[PodcastShelf.episodeKey(it)] }
    val shown = remember(episodes, filter, played) {
        if (filter == "unplayed") episodes.filter { PodcastShelf.episodeKey(it) !in played } else episodes
    }
    val unplayedCount = keys.count { it !in played }
    val (playFocus, onPlayFocus, keyWatch) = rememberOpenOnPlay("podcast:" + sub.id)
    val openContext = LocalMediaContextMenu.current
    val menu = MediaContextItem(itemType = "podcast", itemId = sub.id.toString(), title = sub.title, subtitle = sub.author.orEmpty(), artworkUrl = art, actionsOnly = true, groupTitle = sub.title)
    val toggleAll: () -> Unit = {
        val next = !allPlayed
        played = if (next) played + keys else played - keys.toSet()
        scope.launch { api.markWatched("podcast_episode", sub.id.toString(), watched = next, itemIds = keys) }
    }
    var reportFor by remember { mutableStateOf<PodcastEpisode?>(null) }

    val podState = keptList("page")
    ListenBackdrop(art) {
        LazyColumn(state = podState, contentPadding = PaddingValues(top = if (isTv) 26.dp else 60.dp, bottom = 48.dp), modifier = Modifier.fillMaxSize().then(keyWatch)) {
            item(key = "hero") {
                Box(Modifier.holdsTop(podState)) {
                ListenHero(
                    artUrl = art,
                    title = sub.title,
                    eyebrow = "Podcast",
                    lines = listOfNotNull(
                        sub.author ?: s.author,
                        listOfNotNull(
                            "${episodes.size} ${if (episodes.size == 1) "episode" else "episodes"}".takeIf { whole },
                            unplayedCount.takeIf { whole && it in 1 until episodes.size }?.let { "$it unplayed" },
                            PodcastShelf.age(PodcastShelf.pubEpoch(episodes.firstOrNull()?.pubDate), now)?.let { "newest $it" },
                        ).joinToString("  ·  "),
                    ),
                    fallback = Icons.Default.Podcasts,
                    artSize = if (isTv) 220.dp else 200.dp,
                    below = (s.description ?: sub.description)?.let { PodcastText.plain(it) }?.takeIf { it.isNotBlank() }?.let { d ->
                        {
                            Spacer(Modifier.height(10.dp))
                            AboutText(sub.title, sub.author, d, Modifier.fillMaxWidth(if (isTv) 0.82f else 1f))
                        }
                    },
                ) {
                    HeroButtons {
                        if (nextEp != null) {
                            PrimaryListenButton(if (nextPos != null) "Resume" else "Play", playFocus, onPlayFocus) {
                                coordinator.playAudio(episodePlayable(api, sub, nextEp, ((nextPos?.positionSeconds ?: 0.0) * 1000).toLong()))
                            }
                        }
                        if (keys.isNotEmpty() && whole) TvHeroButton(
                            label = if (allPlayed) "All played" else "Mark all played",
                            icon = if (allPlayed) Icons.Default.CheckCircle else Icons.Default.Check,
                            active = allPlayed,
                            onClick = toggleAll,
                        )
                        TvHeroButton(label = "More", icon = Icons.Default.MoreHoriz, onClick = { openContext(menu) })
                    }
                }
                }
            }
            if (nextEp != null) item(key = "next-line") {
                Text(
                    (if (nextPos != null) "Resume: " else "Up next: ") + nextEp.title,
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = if (isTv) TvPageEdge + 250.dp else 20.dp, end = 32.dp, top = 2.dp),
                )
            }
            item(key = "filters") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(start = edge(), end = 24.dp, top = 24.dp, bottom = 8.dp),
                ) {
                    Text("Episodes", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 8.dp))
                    SortPill(if (whole) "All ${episodes.size}" else "All", filter == "all") { filter = "all" }
                    if (unplayedCount in 1 until episodes.size) SortPill(if (whole) "Unplayed $unplayedCount" else "Unplayed", filter == "unplayed") { filter = "unplayed" }
                }
            }
            if (shown.isEmpty()) item(key = "none") {
                Text("You've heard them all.", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp, modifier = Modifier.padding(start = edge(), top = 12.dp))
            }
            items(shown, key = { "e-" + PodcastShelf.episodeKey(it) }) { ep ->
                val key = PodcastShelf.episodeKey(ep)
                val row = progress[key]
                val state = PodcastShelf.state(ep, played, progress.filterValues { !it.finished && it.positionSeconds > 0 }.keys, now)
                EpisodeRow(
                    ep = ep,
                    art = api.artwork.resolve(ep.artworkUrl ?: sub.artworkUrl),
                    whenLabel = PodcastShelf.age(PodcastShelf.pubEpoch(ep.pubDate), now),
                    state = state,
                    row = row,
                    onPlay = {
                        if (ep.enclosureUrl != null) {
                            coordinator.playAudio(episodePlayable(api, sub, ep, if (state == PodcastShelf.State.IN_PROGRESS) ((row?.positionSeconds ?: 0.0) * 1000).toLong() else 0L))
                        }
                    },
                    onTogglePlayed = {
                        val next = key !in played
                        played = if (next) played + key else played - key
                        scope.launch { api.markWatched("podcast_episode", key, watched = next) }
                    },
                    onMore = {
                        openContext(
                            MediaContextItem(
                                itemType = "podcast_episode",
                                itemId = "${sub.id}:$key",
                                title = ep.title,
                                subtitle = sub.title,
                                artworkUrl = api.artwork.resolve(ep.artworkUrl ?: sub.artworkUrl),
                                owned = ep.enclosureUrl != null,
                                actionsOnly = true,
                                parentId = sub.id.toString(),
                                groupType = "podcast",
                                groupId = sub.id.toString(),
                                groupTitle = sub.title,
                                onReport = { reportFor = ep },
                            ),
                        )
                    },
                )
            }
        }
    }
    reportFor?.let { ep ->
        ReportIssueDialog(api = api, itemType = "podcast_episode", itemId = PodcastShelf.episodeKey(ep), title = ep.title, subtitle = sub.title, onDismiss = { reportFor = null })
    }
}

/** one episode: art, when and how long, its title and first lines, where you are; select plays */
@Composable
private fun EpisodeRow(
    ep: PodcastEpisode,
    art: String?,
    whenLabel: String?,
    state: PodcastShelf.State,
    row: ProgressRow?,
    onPlay: () -> Unit,
    onTogglePlayed: () -> Unit,
    onMore: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val playedNow = state == PodcastShelf.State.PLAYED
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(start = edge() - 10.dp, end = if (isTv) 32.dp else 8.dp, top = 2.dp, bottom = 2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .weight(1f)
                // the art rule on a tv: a white ring and a lift, never a fill
                .tvArtFocus(RoundedCornerShape(12.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onPlay)
                .padding(10.dp),
        ) {
            Box(Modifier.size(if (isTv) 76.dp else 64.dp).clip(RoundedCornerShape(10.dp)).alpha(if (playedNow) 0.55f else 1f)) {
                SoulSyncArtwork(url = art, contentDescription = ep.title, fallbackIcon = Icons.Default.Podcasts, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state == PodcastShelf.State.NEW) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(SoulSyncColors.AccentLight))
                    }
                    val meta = listOfNotNull(
                        whenLabel,
                        when {
                            state == PodcastShelf.State.IN_PROGRESS && row != null -> BookShelf.timeLeft(row.positionSeconds, row.durationSeconds ?: ep.durationSeconds?.toDouble())
                            else -> PodcastShelf.length(ep.durationSeconds)
                        },
                        if (playedNow) "Played" else null,
                    ).joinToString("  ·  ")
                    Text(meta, color = if (state == PodcastShelf.State.NEW) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.55f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Text(
                    ep.title,
                    color = Color.White.copy(alpha = if (playedNow) 0.6f else 1f),
                    fontSize = if (isTv) 15.5.sp else 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                ep.description?.let { PodcastText.plain(it) }?.takeIf { it.isNotBlank() }?.let { d ->
                    Text(d, color = Color.White.copy(alpha = 0.5f), fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = if (isTv) 1 else 2, overflow = TextOverflow.Ellipsis)
                }
                if (state == PodcastShelf.State.IN_PROGRESS && row != null) {
                    ListenBar(row.progressFraction, Modifier.width(160.dp).padding(top = 4.dp), height = 3.dp)
                }
            }
        }
        RoundIcon(
            if (playedNow) Icons.Default.CheckCircle else Icons.Default.Check,
            if (playedNow) "Mark unplayed" else "Mark played",
            active = playedNow,
            onClick = onTogglePlayed,
        )
        RoundIcon(Icons.Default.MoreHoriz, "More", onClick = onMore)
    }
}

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.08f))
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .dpadFocusable(CircleShape, drawRim = false)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (focused) SoulSyncColors.Ink else if (active) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.75f), modifier = Modifier.size(20.dp))
    }
}

/** feed text is often html: plain words for a tv */
internal object PodcastText {
    private val tag = Regex("<[^>]+>")
    private val para = Regex("(?i)</p>|<br\\s*/?>")
    private val space = Regex("[ \\t]+")
    fun plain(raw: String): String =
        android.text.Html.fromHtml(raw.replace(para, "\n"), android.text.Html.FROM_HTML_MODE_LEGACY).toString()
            .replace(tag, "")
            .lines().joinToString("\n") { it.replace(space, " ").trim() }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
}
