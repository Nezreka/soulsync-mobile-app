package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ProgressMeta
import net.ssync.player.VideoCatalog
import net.ssync.player.WatchParty

/**
 * what a party can play, from the catalog: movies, then shows. [showsAsShows]
 * lists a show as itself (the tv resolves it to the episode to watch next);
 * the phone lists its latest episode, as it always has.
 */
internal fun partyCandidates(
    catalog: VideoCatalog,
    query: String,
    movieLimit: Int,
    totalLimit: Int,
    showsAsShows: Boolean,
): List<MobilePartySeed> {
    val q = query.trim().lowercase()
    val out = mutableListOf<MobilePartySeed>()
    for (m in catalog.movies) {
        if (q.isNotEmpty() && !m.title.lowercase().contains(q)) continue
        out += MobilePartySeed(
            itemType = "movie",
            itemId = m.id.toString(),
            title = m.title,
            subtitle = m.year?.toString(),
            artwork = if (m.hasPoster) "/api/video/poster/movie/${m.id}?w=342" else null,
            backdrop = if (m.hasBackdrop) "/api/video/backdrop/movie/${m.id}?w=1280" else null,
        )
        if (out.size >= movieLimit) break
    }
    for (sh in catalog.shows) {
        if (q.isNotEmpty() && !sh.title.lowercase().contains(q)) continue
        val art = if (sh.hasPoster) "/api/video/poster/show/${sh.id}?w=342" else null
        val back = if (sh.hasBackdrop) "/api/video/backdrop/show/${sh.id}?w=1280" else null
        if (showsAsShows) {
            out += MobilePartySeed("show", sh.id.toString(), sh.title, "Show", art, back, showId = sh.id)
        } else {
            val latest = sh.episodes.lastOrNull() ?: continue
            val epId = latest.getOrNull(0)?.jsonPrimitive?.intOrNull ?: continue
            val season = latest.getOrNull(1)?.jsonPrimitive?.intOrNull ?: 1
            val epNum = latest.getOrNull(2)?.jsonPrimitive?.intOrNull ?: 1
            val epTitle = latest.getOrNull(4)?.jsonPrimitive?.content?.takeIf { it.isNotBlank() && it != "null" }
            out += MobilePartySeed(
                itemType = "episode",
                itemId = epId.toString(),
                title = "${sh.title} · S$season E$epNum",
                subtitle = "S$season E$epNum" + (epTitle?.let { " · $it" } ?: ""),
                artwork = art,
                backdrop = back,
                showId = sh.id,
            )
        }
        if (out.size >= totalLimit) break
    }
    return out
}

/** the start screen's choices */
private class PartyChoices(seed: MobilePartySeed?) {
    var picked by mutableStateOf(seed)
    var name by mutableStateOf(seed?.title ?: "")
    var schedule by mutableStateOf<Int?>(null)
    var mode by mutableStateOf("host")
    var lobbyMusic by mutableStateOf(true)
    /** finish together: false starts from the beginning instead */
    var fromHere by mutableStateOf(true)
    var creating by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

/**
 * start a watch party, for the remote: the title on the left, its choices on
 * the right, focus on "Open the lobby". from a page or "finish together" the
 * title is already chosen; from Watching Now's button the picker comes first.
 * Back steps out of a prompt or the picker, then closes.
 */
@Composable
internal fun TvPartyStartScreen(
    api: PlayerApiClient,
    seed: MobilePartySeed?,
    onDismiss: () -> Unit,
    onCreated: (WatchParty, Double?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val c = remember(seed) { PartyChoices(seed?.takeIf { it.itemType in WatchPartyText.PARTY_TYPES }) }
    var picking by remember(seed) { mutableStateOf(seed == null) }
    var resolving by remember(seed) { mutableStateOf(seed != null && seed.itemType !in WatchPartyText.PARTY_TYPES) }
    var naming by remember { mutableStateOf(false) }

    var resolveJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    // the show being looked up came from the picker (Back returns there), not the page's seed
    var resolvingFromPicker by remember { mutableStateOf(false) }

    fun choose(s: MobilePartySeed, fromPicker: Boolean = true) {
        resolvingFromPicker = fromPicker
        picking = false
        c.error = null
        if (s.itemType in WatchPartyText.PARTY_TYPES) {
            c.picked = s
            c.name = s.title
            return
        }
        resolving = true
        resolveJob = scope.launch {
            val r = resolvePartySeed(api, s)
            resolving = false
            if (r == null) {
                c.error = "${s.title} has no episodes to watch yet."
                picking = true
            } else {
                c.picked = r
                c.name = r.title
                c.error = null
            }
        }
    }
    LaunchedEffect(seed) {
        if (seed != null && seed.itemType !in WatchPartyText.PARTY_TYPES) choose(seed, fromPicker = false)
    }

    fun create() {
        val sel = c.picked ?: return
        if (c.creating) return
        c.creating = true
        c.error = null
        scope.launch {
            val r = api.createWatchParty(
                title = c.name.trim().ifBlank { sel.title },
                itemType = sel.itemType,
                itemId = sel.itemId,
                meta = ProgressMeta(title = sel.title, subtitle = sel.subtitle, artwork = sel.artwork, backdrop = sel.backdrop),
                showId = sel.showId,
                scheduledForSec = c.schedule?.let { (System.currentTimeMillis() / 1000L) + it * 60L },
                controlMode = c.mode,
                lobbyMusic = c.lobbyMusic,
                // kept by the server: whoever starts it, on any device, starts here
                startAtSec = sel.startAtSec?.takeIf { c.fromHere },
            )
            c.creating = false
            when (r) {
                is MusicApiResult.Success -> onCreated(r.data, sel.startAtSec?.takeIf { c.fromHere })
                is MusicApiResult.Error -> c.error = r.message.ifBlank { "Couldn't open the party. Try again." }
                MusicApiResult.DeviceRevoked -> c.error = "This device was signed out."
            }
        }
    }

    // Back: out of the picker to the choices; a show being looked up from the picker goes back to it
    PartyTvLayer(
        onBack = {
            when {
                picking && c.picked != null -> picking = false
                resolving && resolvingFromPicker -> {
                    resolveJob?.cancel()
                    resolving = false
                    picking = true
                }
                else -> onDismiss()
            }
        },
    ) {
        val sel = c.picked
        when {
            picking -> TvPartyTitlePicker(api, error = c.error, onPick = ::choose)
            resolving || sel == null -> PartyWaiting("Finding the episode to watch…")
            else -> PartyStartLayout(api, sel, c, onChange = { picking = true }, onName = { naming = true }, onCreate = ::create, onCancel = onDismiss)
        }
    }
    if (naming) {
        TvPartyTextPrompt(
            title = "Name the party",
            initial = c.name,
            placeholder = c.picked?.title ?: "Party name",
            done = "Save",
            onDone = {
                c.name = it.ifBlank { c.picked?.title.orEmpty() }
                naming = false
            },
            onCancel = { naming = false },
        )
    }
}

@Composable
internal fun PartyWaiting(words: String) {
    Box(Modifier.fillMaxSize().background(SoulSyncColors.Ink), contentAlignment = Alignment.Center) {
        Text(words, color = SoulSyncColors.TextSoft, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PartyStartLayout(
    api: PlayerApiClient,
    sel: MobilePartySeed,
    c: PartyChoices,
    onChange: () -> Unit,
    onName: () -> Unit,
    onCreate: () -> Unit,
    onCancel: () -> Unit,
) {
    val open = remember { FocusRequester() }
    var openFocused by remember { mutableStateOf(false) }
    LaunchedEffect(sel.itemType, sel.itemId) { landFocus(open) { openFocused } }
    Box(Modifier.fillMaxSize()) {
        PartyBackdrop(api.artwork.resolve(sel.backdrop ?: sel.artwork))
        Row(
            Modifier.fillMaxSize().padding(start = 56.dp, end = 40.dp, top = 36.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            PartyTitleColumn(api, sel, Modifier.weight(0.28f))
            Column(
                Modifier.weight(0.72f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Start a watch party", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                PartyStartChoices(sel, c, onChange, onName)
                Text(WatchPartyText.createNote(c.schedule), color = SoulSyncColors.TextSoft, fontSize = 13.sp)
                c.error?.let { Text(it, color = Color(0xFFFCA5A5), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PartyTvButton(
                        WatchPartyText.createLabel(c.schedule, c.creating),
                        onClick = onCreate,
                        primary = true,
                        focusRequester = open,
                        modifier = Modifier.onFocusChanged { openFocused = it.isFocused },
                    )
                    PartyTvButton("Cancel", onClick = onCancel)
                }
            }
        }
    }
}

@Composable
private fun PartyTitleColumn(api: PlayerApiClient, sel: MobilePartySeed, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SoulSyncArtwork(
            url = api.artwork.resolve(sel.artwork),
            contentDescription = sel.title,
            modifier = Modifier.fillMaxWidth(0.7f).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)),
        )
        Spacer(Modifier.height(4.dp))
        Text("WATCH PARTY", color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
        Text(sel.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        sel.subtitle?.takeIf { it.isNotBlank() && !sel.title.contains(it) }?.let {
            Text(it, color = SoulSyncColors.TextSoft, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PartyStartChoices(sel: MobilePartySeed, c: PartyChoices, onChange: () -> Unit, onName: () -> Unit) {
    PartySettingRow("Watching") {
        PartyTvButton("Change title", onClick = onChange)
    }
    PartySettingRow("Name") {
        PartyTvButton(c.name.ifBlank { sel.title }, onClick = onName, modifier = Modifier.width(320.dp))
    }
    val at = sel.startAtSec
    if (at != null) {
        PartySettingRow("Start from") {
            PartyTvChoice(WatchPartyText.fromHereLabel(at), c.fromHere, { c.fromHere = true })
            PartyTvChoice("The beginning", !c.fromHere, { c.fromHere = false })
        }
    }
    PartySettingRow("When") {
        WatchPartyText.SCHEDULES.forEach { m -> PartyTvChoice(WatchPartyText.whenLabel(m), c.schedule == m, { c.schedule = m }) }
    }
    PartySettingRow("Playback") {
        listOf("host", "everyone").forEach { m -> PartyTvChoice(WatchPartyText.controlLabel(m), c.mode == m, { c.mode = m }) }
    }
    PartySettingRow("Lobby music") {
        PartyTvChoice("On", c.lobbyMusic, { c.lobbyMusic = true })
        PartyTvChoice("Off", !c.lobbyMusic, { c.lobbyMusic = false })
    }
}

/**
 * what to watch: a search button over a grid of posters (movies, then shows).
 * focus starts on the first poster; Search opens the typing prompt.
 */
@Composable
private fun TvPartyTitlePicker(api: PlayerApiClient, error: String?, onPick: (MobilePartySeed) -> Unit) {
    var catalog by remember { mutableStateOf<VideoCatalog?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(api) {
        val r = api.fetchVideoCatalog()
        loadFailed = r !is MusicApiResult.Success
        catalog = (r as? MusicApiResult.Success)?.data ?: VideoCatalog()
    }
    val items = remember(catalog, query) { catalog?.let { partyCandidates(it, query, 120, 240, showsAsShows = true) } ?: emptyList() }
    val first = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    var landed by remember { mutableStateOf(false) }
    LaunchedEffect(catalog, query) {
        if (catalog == null) return@LaunchedEffect
        landed = false
        landFocus(if (items.isEmpty()) searchFocus else first) { landed }
    }
    Column(
        Modifier.fillMaxSize().background(SoulSyncColors.Ink).padding(start = 56.dp, end = 48.dp, top = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text("What are you watching together?", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    error ?: if (query.isBlank()) "Pick a movie or a show. A show starts at the episode you'd watch next." else "Results for \"$query\"",
                    color = if (error != null) Color(0xFFFCA5A5) else SoulSyncColors.TextSoft,
                    fontSize = 14.sp,
                )
            }
            PartyTvButton(
                if (query.isBlank()) "Search" else "Search again",
                onClick = { searching = true },
                icon = Icons.Default.Search,
                focusRequester = searchFocus,
                modifier = Modifier.onFocusChanged { if (it.isFocused) landed = true },
            )
            if (query.isNotBlank()) PartyTvButton("Show everything", onClick = { query = "" })
        }
        when {
            catalog == null -> Text("Loading your library…", color = SoulSyncColors.TextSoft, fontSize = 15.sp)
            loadFailed -> Text("Couldn't load your library. Check the server and try again.", color = Color(0xFFFCA5A5), fontSize = 15.sp)
            items.isEmpty() && query.isNotBlank() -> Text("Nothing matches. Try another search.", color = SoulSyncColors.TextSoft, fontSize = 15.sp)
            items.isEmpty() -> Text("No movies or shows to watch yet.", color = SoulSyncColors.TextSoft, fontSize = 15.sp)
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(132.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                itemsIndexed(items, key = { _, s -> "${s.itemType}:${s.itemId}" }) { i, s ->
                    PartyPickTile(
                        api, s, onClick = { onPick(s) },
                        modifier = if (i == 0) Modifier.focusRequester(first).onFocusChanged { if (it.hasFocus) landed = true } else Modifier,
                    )
                }
            }
        }
    }
    if (searching) {
        TvPartyTextPrompt(
            title = "Search movies and shows",
            initial = query,
            placeholder = "Title",
            done = "Search",
            onDone = {
                query = it
                searching = false
            },
            onCancel = { searching = false },
        )
    }
}

@Composable
private fun PartyPickTile(api: PlayerApiClient, s: MobilePartySeed, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SoulSyncArtwork(
            url = api.artwork.resolve(s.artwork),
            contentDescription = s.title,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .tvArtFocus(RoundedCornerShape(10.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
                .clip(RoundedCornerShape(10.dp)),
        )
        Text(s.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (s.itemType == "movie") (s.subtitle ?: "Movie") else "Show", color = SoulSyncColors.TextSecondary, fontSize = 11.sp, maxLines = 1)
    }
}
