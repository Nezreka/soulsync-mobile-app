package net.ssync.app.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.MusicApiResult
import net.ssync.player.PersonCollaborator
import net.ssync.player.PersonCredit
import net.ssync.player.PersonDetail
import net.ssync.player.PersonImage
import net.ssync.player.PersonLibrary
import net.ssync.player.PersonPage
import net.ssync.player.PersonTitle
import net.ssync.player.PlayerApiClient
import java.util.Calendar

/**
 * a person's page, phone and tv: up next for you, known for, their photos
 * and the scenes they're in (a full screen viewer that pages left and
 * right), the filmography by department with sorts and filters, who they
 * work with most, career at a glance and links out. the web's twin is
 * webui person.$personId.tsx; the rules both follow are PersonPage.
 *
 * the local half (/library) draws first, tmdb's half fills in after.
 * every section is its own small composable: the shield's older ART
 * refuses one huge lambda (app-release-signing-and-shield-verify).
 */
@Composable
fun PersonDetailScreen(
    tmdbId: Int,
    fallbackName: String,
    api: PlayerApiClient,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    var person by rememberKept("person") { mutableStateOf<PersonDetail?>(null) }
    var library by rememberKept("library") { mutableStateOf<PersonLibrary?>(null) }
    var tmdbDone by rememberKept("tmdbDone") { mutableStateOf(false) }
    var libraryDone by rememberKept("libraryDone") { mutableStateOf(false) }

    LaunchedEffect(tmdbId, api) {
        when (val r = api.fetchPersonLibrary(tmdbId)) {
            is MusicApiResult.Success -> library = r.data
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> Unit
        }
        libraryDone = true
    }
    LaunchedEffect(tmdbId, api) {
        when (val r = api.fetchPerson(tmdbId)) {
            is MusicApiResult.Success -> person = r.data
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> Unit
        }
        tmdbDone = true
    }

    // the local half is enough to start; nothing at all yet is a spinner
    if (person == null && library?.name == null && !(tmdbDone && libraryDone)) {
        LoadingBox()
        return
    }
    PersonBody(
        tmdbId = tmdbId,
        fallbackName = fallbackName,
        person = person,
        library = library,
        tmdbLoading = !tmdbDone,
        api = api,
        onNavigate = onNavigate,
        onDeviceRevoked = onDeviceRevoked,
        onFollowChanged = { now -> library = library?.copy(following = now) },
    )
}

/** one row of the page's list; each knows how to draw itself */
private sealed interface PersonRow {
    val key: String

    data object Header : PersonRow { override val key = "header" }
    data object UpNext : PersonRow { override val key = "upnext" }
    data object KnownFor : PersonRow { override val key = "known" }
    data object Photos : PersonRow { override val key = "photos" }
    data object Stills : PersonRow { override val key = "stills" }
    data object FilmHead : PersonRow { override val key = "filmhead" }
    data class FilmGrid(val cards: List<PersonCredit>) : PersonRow {
        override val key = "grid-" + cards.joinToString("|") { "${it.kind}${it.tmdbId}" }
    }
    data class FilmItem(val c: PersonCredit) : PersonRow { override val key = "item-${c.kind}${c.tmdbId}" }
    data object Collaborators : PersonRow { override val key = "collab" }
    data object Career : PersonRow { override val key = "career" }
}

private class FilmState {
    var department by mutableStateOf<String?>(null)
    var show by mutableStateOf(PersonPage.Show.ALL)
    var sort by mutableStateOf(PersonPage.Sort.NEWEST)
    var grid by mutableStateOf(true)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PersonBody(
    tmdbId: Int,
    fallbackName: String,
    person: PersonDetail?,
    library: PersonLibrary?,
    tmdbLoading: Boolean,
    api: PlayerApiClient,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
    onFollowChanged: (Boolean) -> Unit,
) {
    val isTv = LocalIsTv.current
    val film = remember { FilmState() }
    var pendingRequest by remember { mutableStateOf<UnownedTitleTarget?>(null) }
    var viewer by remember { mutableStateOf<Pair<List<PersonImage>, Int>?>(null) }
    val credits = remember(person) { person?.credits.orEmpty().distinctBy { "${it.kind}:${it.tmdbId}" } }
    val scenes = remember(person, api) { scenesOf(person, credits, api) }
    val shown = PersonPage.sort(PersonPage.filter(credits, film.department, film.show), film.sort)
    val cols = if (isTv) 7 else 3
    val rows = buildRows(person, library, credits, scenes, shown, film.grid, cols)
    val listState = keptList("page")

    fun open(c: PersonCredit) {
        val libId = c.libraryId
        if (libId != null) {
            onNavigate(if (PersonPage.isShow(c)) PlayerDestination.ShowDetail(libId) else PlayerDestination.MovieDetail(libId))
        } else if (c.tmdbId > 0) {
            pendingRequest = UnownedTitleTarget(
                kind = if (PersonPage.isShow(c)) "show" else "movie",
                tmdbId = c.tmdbId,
                title = c.title,
                year = c.yearText,
                subtitle = c.role?.takeIf { it.isNotBlank() } ?: if (PersonPage.isShow(c)) "TV Show" else "Movie",
                posterUrl = api.artwork.resolve(c.poster),
            )
        }
    }

    val page: @Composable () -> Unit = {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = 74.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            itemsIndexed(rows, key = { _, r -> r.key }) { index, row ->
                Box(Modifier.personSnap(isTv, listState, index)) {
                    when (row) {
                        PersonRow.Header -> PersonHeader(tmdbId, fallbackName, person, library, credits, api, onFollowChanged)
                        PersonRow.UpNext -> UpNextRail(library, person, api, onNavigate)
                        PersonRow.KnownFor -> CreditRail("Known for", credits.take(14), api, ::open)
                        PersonRow.Photos -> ImageRail("Photos (${person?.photos.orEmpty().size})", person?.photos.orEmpty(), api, false) { viewer = it }
                        PersonRow.Stills -> ImageRail("In their films", scenes, api, true) { viewer = it }
                        PersonRow.FilmHead -> FilmographyHead(credits, film, tmdbLoading)
                        is PersonRow.FilmGrid -> FilmGridRow(row.cards, cols, film.department, api, ::open)
                        is PersonRow.FilmItem -> FilmListRow(row.c, film.department, api, ::open)
                        PersonRow.Collaborators -> CollaboratorRail(library?.collaborators.orEmpty(), api, onNavigate)
                        PersonRow.Career -> CareerCard(person, credits, library)
                    }
                }
            }
        }
    }
    // tv: the page moves one section per press (tvSnapOnFocus), the list none of its own
    if (isTv) CompositionLocalProvider(LocalBringIntoViewSpec provides TvNoAutoScroll) { page() } else page()

    pendingRequest?.let { target ->
        UnownedTitleRequestSheet(target = target, api = api, onDeviceRevoked = onDeviceRevoked, onDismiss = { pendingRequest = null })
    }
    viewer?.let { (images, start) ->
        PhotoViewer(images = images, start = start, api = api, onClose = { viewer = null })
    }
}

@Composable
private fun Modifier.personSnap(isTv: Boolean, state: LazyListState, index: Int): Modifier =
    if (!isTv) this else this.tvSnapOnFocus(state, index, if (index == 0) TvSnap.PAGE_TOP else TvSnap.SECTION_TOP)

private fun scenesOf(person: PersonDetail?, credits: List<PersonCredit>, api: PlayerApiClient): List<PersonImage> {
    // tmdb's tagged stills, then the backdrops of their best-known titles you own
    val owned = credits.filter { it.libraryId != null }.take(10).map { c ->
        val id = c.libraryId!!
        val (thumb, full) = if (PersonPage.isShow(c)) {
            api.artwork.showBackdrop(id, 780) to api.artwork.showBackdrop(id, 1280)
        } else {
            api.artwork.movieBackdrop(id, 780) to api.artwork.movieBackdrop(id, 1280)
        }
        PersonImage(thumb = thumb, full = full, title = c.title)
    }
    return person?.stills.orEmpty() + owned
}

private fun buildRows(
    person: PersonDetail?,
    library: PersonLibrary?,
    credits: List<PersonCredit>,
    scenes: List<PersonImage>,
    shown: List<PersonCredit>,
    grid: Boolean,
    cols: Int,
): List<PersonRow> = buildList {
    add(PersonRow.Header)
    if (upNextOf(person, library).isNotEmpty()) add(PersonRow.UpNext)
    if (credits.isNotEmpty()) add(PersonRow.KnownFor)
    if (person?.photos.orEmpty().size > 1) add(PersonRow.Photos)
    if (scenes.isNotEmpty()) add(PersonRow.Stills)
    if (credits.isNotEmpty() || person == null) add(PersonRow.FilmHead)
    if (grid) shown.chunked(cols).forEach { add(PersonRow.FilmGrid(it)) } else shown.forEach { add(PersonRow.FilmItem(it)) }
    if (library?.collaborators.orEmpty().isNotEmpty()) add(PersonRow.Collaborators)
    add(PersonRow.Career)
}

private fun upNextOf(person: PersonDetail?, library: PersonLibrary?): List<PersonTitle> =
    person?.upNext?.takeIf { it.isNotEmpty() } ?: library?.upNext.orEmpty()

@Composable
private fun PersonHeader(
    tmdbId: Int,
    fallbackName: String,
    person: PersonDetail?,
    library: PersonLibrary?,
    credits: List<PersonCredit>,
    api: PlayerApiClient,
    onFollowChanged: (Boolean) -> Unit,
) {
    val name = person?.name ?: library?.name ?: fallbackName
    val photo = person?.photo ?: library?.photo
    val career = PersonPage.career(credits)
    val active = PersonPage.yearsActive(career.first, career.last, person?.deathday == null, Calendar.getInstance().get(Calendar.YEAR))
    val owned = credits.count { it.libraryId != null }.takeIf { it > 0 } ?: library?.titles.orEmpty().size
    Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SoulSyncArtwork(
                url = api.artwork.resolve(photo),
                contentDescription = name,
                fallbackIcon = Icons.Default.Person,
                modifier = Modifier.size(96.dp).clip(CircleShape).border(2.dp, SoulSyncColors.LineStrong, CircleShape),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                person?.knownFor?.let { Text(it.uppercase(), color = SoulSyncColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp) }
                Text(name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp)
                val meta = listOfNotNull(
                    active,
                    credits.size.takeIf { it > 0 }?.let { "$it titles" },
                    owned.takeIf { it > 0 }?.let { "$it in your library" },
                ).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, color = SoulSyncColors.TextSoft, fontSize = 13.sp, maxLines = 2)
                if (library?.canFollow == true) FollowButton(tmdbId, name, photo, library.following, api, onFollowChanged)
            }
        }
        person?.biography?.takeIf { it.isNotBlank() }?.let { Bio(it) }
    }
}

@Composable
private fun FollowButton(
    tmdbId: Int,
    name: String,
    photo: String?,
    following: Boolean,
    api: PlayerApiClient,
    onChanged: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier
            .padding(top = 4.dp)
            .clip(shape)
            .background(if (following) SoulSyncColors.Card else SoulSyncColors.Accent)
            .border(1.dp, if (following) SoulSyncColors.LineStrong else Color.Transparent, shape)
            .dpadFocusable(shape).clickable(enabled = !busy) {
                busy = true
                scope.launch {
                    when (val r = api.followPerson(tmdbId, !following, name, photo)) {
                        is MusicApiResult.Success -> onChanged(r.data)
                        is MusicApiResult.Error -> android.widget.Toast.makeText(context, r.message, android.widget.Toast.LENGTH_SHORT).show()
                        MusicApiResult.DeviceRevoked -> Unit
                    }
                    busy = false
                }
            }
            .dpadFocusable(shape)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (following) Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
        Text(
            if (following) "Following" else "Follow",
            color = if (following) Color.White else SoulSyncColors.OnAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun Bio(text: String) {
    var open by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SoulSyncColors.Card)
            .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(12.dp))
            .dpadFocusable(RoundedCornerShape(12.dp))
            .clickable { open = !open }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text,
            color = SoulSyncColors.TextSoft,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            maxLines = if (open) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (text.length > 160) {
            Text(if (open) "Show less" else "Read more", color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun UpNextRail(library: PersonLibrary?, person: PersonDetail?, api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit) {
    val titles = upNextOf(person, library)
    MediaRail(title = "Up next for you", state = keptList("next")) {
        items(titles.size, key = { "next-${titles[it].kind}-${titles[it].libraryId}" }) { i ->
            val t = titles[i]
            val show = t.kind == "show"
            Box(Modifier.keptCard("next-${t.kind}-${t.libraryId}")) { CreditPosterCard(
                title = t.title,
                subtitle = PersonPage.upNextLine(t),
                artworkUrl = if (show) api.artwork.showPoster(t.libraryId) else api.artwork.moviePoster(t.libraryId),
                isOwned = true,
                width = 124.dp,
                progress = t.watch?.takeIf { it.state == "started" }?.progress,
                onClick = { onNavigate(if (show) PlayerDestination.ShowDetail(t.libraryId) else PlayerDestination.MovieDetail(t.libraryId)) },
            ) }
        }
    }
}

@Composable
private fun CreditRail(title: String, credits: List<PersonCredit>, api: PlayerApiClient, onOpen: (PersonCredit) -> Unit) {
    MediaRail(title = title, state = keptList("known")) {
        items(credits.size, key = { "kf-${credits[it].kind}-${credits[it].tmdbId}" }) { i ->
            Box(Modifier.keptCard("kf-${credits[i].kind}-${credits[i].tmdbId}")) { CreditCard(credits[i], null, api, 124, onOpen) }
        }
    }
}

@Composable
private fun CreditCard(c: PersonCredit, department: String?, api: PlayerApiClient, width: Int?, onOpen: (PersonCredit) -> Unit) {
    CreditPosterCard(
        title = c.title,
        subtitle = PersonPage.subtitle(c, department),
        artworkUrl = creditArt(c, api),
        isOwned = c.libraryId != null,
        width = width?.dp,
        progress = c.watch?.takeIf { it.state == "started" }?.progress,
        onClick = { onOpen(c) },
    )
}

private fun creditArt(c: PersonCredit, api: PlayerApiClient): String? {
    val id = c.libraryId ?: return api.artwork.resolve(c.poster)
    return if (PersonPage.isShow(c)) api.artwork.showPoster(id) else api.artwork.moviePoster(id)
}

@Composable
private fun ImageRail(
    title: String,
    images: List<PersonImage>,
    api: PlayerApiClient,
    wide: Boolean,
    onOpen: (Pair<List<PersonImage>, Int>) -> Unit,
) {
    MediaRail(title = title) {
        items(images.size, key = { "img-$wide-$it" }) { i ->
            ImageTile(images[i], api, wide) { onOpen(images to i) }
        }
    }
}

@Composable
private fun ImageTile(image: PersonImage, api: PlayerApiClient, wide: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .width(if (wide) 220.dp else 110.dp)
            .height(if (wide) 124.dp else 165.dp)
            .clip(shape)
            .background(SoulSyncColors.Card)
            .tvArtFocus(shape)
            .clickable(onClick = onClick),
    ) {
        SoulSyncArtwork(url = api.artwork.resolve(image.thumb), contentDescription = image.title, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun FilmographyHead(credits: List<PersonCredit>, film: FilmState, loading: Boolean) {
    Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Filmography", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ViewSwitch(film)
        }
        if (loading && credits.isEmpty()) {
            Text("Loading their filmography…", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
            return@Column
        }
        val tabs = PersonPage.tabs(credits)
        if (tabs.size > 1) {
            ChipRow(
                listOf<Pair<String?, String>>(null to "All ${credits.size}") + tabs.map { it.department to "${it.department} ${it.count}" },
                film.department,
            ) { film.department = it; film.show = PersonPage.Show.ALL }
        }
        val inDept = PersonPage.filter(credits, film.department, PersonPage.Show.ALL)
        val shows = PersonPage.Show.entries.map { it to PersonPage.filter(inDept, null, it).size }
            .filter { (s, n) -> s == PersonPage.Show.ALL || (n in 1 until inDept.size) }
        if (shows.size > 1) ChipRow(shows.map { (s, n) -> s to "${s.label} $n" }, film.show) { film.show = it }
        ChipRow(PersonPage.Sort.entries.map { it to it.label }, film.sort) { film.sort = it }
    }
}

@Composable
private fun <T> ChipRow(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options.size, key = { options[it].second }) { i ->
            val (value, label) = options[i]
            FilterChip(
                selected = selected == value,
                onClick = { onPick(value) },
                label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SoulSyncColors.Accent,
                    selectedLabelColor = if (net.ssync.pairing.ui.LocalIsTv.current) Color.White else SoulSyncColors.OnAccent,
                    containerColor = SoulSyncColors.Card,
                    labelColor = SoulSyncColors.TextSoft,
                ),
                modifier = Modifier.dpadFocusable(),
            )
        }
    }
}

@Composable
private fun ViewSwitch(film: FilmState) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(SoulSyncColors.Card)
            .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(999.dp))
            .padding(2.dp),
    ) {
        ViewSwitchButton(film.grid, true, film) { Icon(Icons.Default.GridView, "Poster grid", tint = it, modifier = Modifier.size(16.dp)) }
        ViewSwitchButton(!film.grid, false, film) { Icon(Icons.AutoMirrored.Filled.ViewList, "List", tint = it, modifier = Modifier.size(16.dp)) }
    }
}

@Composable
private fun ViewSwitchButton(on: Boolean, grid: Boolean, film: FilmState, icon: @Composable (Color) -> Unit) {
    IconButton(
        onClick = { film.grid = grid },
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(if (on) SoulSyncColors.Accent else Color.Transparent)
            .dpadFocusable(CircleShape),
    ) { icon(if (on) Color.Black else SoulSyncColors.TextSoft) }
}

@Composable
private fun FilmGridRow(cards: List<PersonCredit>, cols: Int, department: String?, api: PlayerApiClient, onOpen: (PersonCredit) -> Unit) {
    val isTv = LocalIsTv.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = if (isTv) 24.dp else 18.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 10.dp),
    ) {
        cards.forEach { c -> Box(Modifier.weight(1f).keptCard("film-${c.kind}-${c.tmdbId}")) { CreditCard(c, department, api, null, onOpen) } }
        repeat(cols - cards.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun FilmListRow(c: PersonCredit, department: String?, api: PlayerApiClient, onOpen: (PersonCredit) -> Unit) {
    Box(Modifier.padding(horizontal = 18.dp).keptCard("film-${c.kind}-${c.tmdbId}")) {
        FilmographyListCard(
            title = c.title,
            year = if (c.upcoming) PersonPage.subtitle(c, null).substringBefore(" · ") else c.yearText,
            role = PersonPage.roleIn(c, department),
            kindLabel = if (PersonPage.isShow(c)) "TV" else "Movie",
            artworkUrl = creditArt(c, api),
            isOwned = c.libraryId != null,
            onClick = { onOpen(c) },
        )
    }
}

@Composable
private fun CollaboratorRail(people: List<PersonCollaborator>, api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit) {
    MediaRail(title = "Works often with", state = keptList("with")) {
        items(people.size, key = { "co-${people[it].tmdbId}" }) { i ->
            Box(Modifier.keptCard("co-${people[i].tmdbId}")) {
                CollaboratorCard(people[i], api) { onNavigate(PlayerDestination.PersonDetail(people[i].tmdbId, people[i].name)) }
            }
        }
    }
}

@Composable
private fun CollaboratorCard(p: PersonCollaborator, api: PlayerApiClient, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(104.dp)
            .clip(RoundedCornerShape(12.dp))
            .tvArtFocus(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SoulSyncArtwork(
            url = api.artwork.resolve(p.photo),
            contentDescription = p.name,
            fallbackIcon = Icons.Default.Person,
            modifier = Modifier.size(88.dp).clip(CircleShape).border(1.dp, SoulSyncColors.LineStrong, CircleShape),
        )
        Text(p.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${p.job} · ${p.shared} together", color = SoulSyncColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CareerCard(person: PersonDetail?, credits: List<PersonCredit>, library: PersonLibrary?) {
    val now = Calendar.getInstance()
    val today = Triple(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH))
    val k = PersonPage.career(credits)
    val age = PersonPage.age(person?.birthday, person?.deathday, today)
    val owned = credits.count { it.libraryId != null }.takeIf { it > 0 } ?: library?.titles.orEmpty().size
    val facts = listOfNotNull(
        person?.knownFor?.let { "Known for" to it },
        person?.birthday?.let { "Born" to (it + if (person.deathday == null && age != null) " (age $age)" else "") },
        person?.deathday?.let { "Died" to (it + if (age != null) " (aged $age)" else "") },
        person?.placeOfBirth?.let { "Birthplace" to it },
        PersonPage.yearsActive(k.first, k.last, person?.deathday == null, today.first)?.let { "Years active" to it },
        k.movies.takeIf { it > 0 }?.let { "Movies" to "$it" },
        k.shows.takeIf { it > 0 }?.let { "TV shows" to "$it" },
        k.best?.let { "Best rated" to "${it.title} (${"%.1f".format(it.rating ?: 0.0)})" },
        k.upcoming.takeIf { it > 0 }?.let { "Coming up" to "$it" },
        owned.takeIf { it > 0 }?.let { "In your library" to "$it" },
    )
    if (facts.isEmpty()) return
    Column(
        modifier = Modifier
            .padding(horizontal = 18.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SoulSyncColors.Card)
            .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Career", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        facts.forEach { (label, value) -> FactLine(label, value) }
        // a tv has no browser to open them in
        if (!LocalIsTv.current) person?.links?.takeIf { it.isNotEmpty() }?.let { Links(it) }
    }
}

@Composable
private fun FactLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = SoulSyncColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.width(118.dp))
        Text(value, color = SoulSyncColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Links(links: List<net.ssync.player.PersonLink>) {
    val uri = LocalUriHandler.current
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        items(links.size, key = { links[it].site }) { i ->
            val l = links[i]
            Text(
                l.label,
                color = SoulSyncColors.TextSoft,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .border(1.dp, SoulSyncColors.LineStrong, RoundedCornerShape(999.dp))
                    .clickable { runCatching { uri.openUri(l.url) } }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/**
 * photos full screen: swipe on a phone, left and right on a tv remote,
 * back closes. its own window, so closing never drops focus into the page.
 */
@Composable
private fun PhotoViewer(images: List<PersonImage>, start: Int, api: PlayerApiClient, onClose: () -> Unit) {
    val pager = rememberPagerState(initialPage = start.coerceIn(0, (images.size - 1).coerceAtLeast(0))) { images.size }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(focus)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val step = when (e.key) {
                        Key.DirectionRight -> 1
                        Key.DirectionLeft -> -1
                        else -> return@onPreviewKeyEvent false
                    }
                    val to = (pager.currentPage + step).coerceIn(0, images.size - 1)
                    scope.launch { pager.animateScrollToPage(to) }
                    true
                }
                .focusable(),
        ) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { i ->
                SoulSyncArtwork(
                    url = api.artwork.resolve(images[i].full),
                    contentDescription = images[i].title,
                    contentScale = ContentScale.Fit,
                    maxPx = 1920,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            ViewerCaption(images.getOrNull(pager.currentPage)?.title, pager.currentPage + 1, images.size, Modifier.align(Alignment.BottomCenter))
            if (!LocalIsTv.current) {
                IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

@Composable
private fun ViewerCaption(title: String?, n: Int, of: Int, modifier: Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        title?.let { Text(it, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        Text("$n / $of", color = SoulSyncColors.TextSoft, fontSize = 12.sp, modifier = Modifier.alpha(0.9f))
    }
}
