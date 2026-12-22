package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import net.ssync.pairing.ui.LocalIsTv
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.ChannelMakerLogic.Flow
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.ChannelPick
import net.ssync.player.ChannelPreview
import net.ssync.player.GuideChannelSpec
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.SavedGuideChannel
import net.ssync.player.VideoCatalog
import java.text.DateFormat
import java.util.Date

/**
 * make or change a channel: start from a starter or pick exactly what's on
 * it (shows, films and youtube channels, any mix), tune how often each comes
 * up and which seasons, add rules, choose how it airs, and see what's coming
 * up before saving. every control is a plain focusable row or chip, so the
 * remote walks it top to bottom (the web player's guide form, on a tv)
 */
@Composable
internal fun ChannelMakerDialog(
    catalog: VideoCatalog,
    api: PlayerApiClient,
    mine: List<SavedGuideChannel>,
    onDismiss: () -> Unit,
    onSaved: (saved: SavedGuideChannel, replaced: String?) -> Unit,
    onDeleted: (id: String) -> Unit = {},
    /** opened to change this one (from Your channels) */
    startWith: SavedGuideChannel? = null,
) {
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<SavedGuideChannel?>(null) }
    var spec by remember { mutableStateOf(GuideChannelSpec(kinds = emptyList(), air = ChannelMakerLogic.PICKS_AIR)) }
    var marathon by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var rulesOpen by remember { mutableStateOf(false) }
    var seasonsFor by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    // delete asks twice: the button says so before it does anything
    var confirmDelete by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<ChannelPreview?>(null) }
    var previewNote by remember { mutableStateOf<String?>(null) }
    val seasonsByShow = remember { mutableStateMapOf<Int, List<Int>>() }

    val all = remember(catalog) {
        ChannelMakerLogic.pickables(
            catalog,
            showArt = { api.artwork.showPoster(it) },
            movieArt = { api.artwork.moviePoster(it) },
            youtubeArt = { api.artwork.resolve(it) },
        )
    }
    val byKey = remember(all) { all.associateBy { it.key } }
    val genres = remember(catalog) {
        (catalog.movies.flatMap { it.genres } + catalog.shows.flatMap { it.genres })
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(18)
    }
    val youtubeChannels = remember(catalog) {
        catalog.youtube.mapNotNull { it.channelTitle?.takeIf { s -> s.isNotBlank() } }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(20)
    }
    val picks = spec.picks.orEmpty()
    val excludes = spec.exclude.orEmpty()
    val flow = ChannelMakerLogic.flowOf(spec)
    val hits = remember(query, all, marathon) {
        ChannelMakerLogic.search(all, query, onlyType = if (marathon) "show" else null)
    }

    // opening one of yours takes away the row of yours, focused chip and all:
    // focus goes to the top of the form instead of nowhere (the remote would do nothing)
    val listState = rememberLazyListState()
    val topFocus = remember { FocusRequester() }
    LaunchedEffect(editing) {
        if (editing == null) return@LaunchedEffect
        listState.scrollToItem(0)
        delay(60)
        runCatching { topFocus.requestFocus() }
    }

    fun open(ch: SavedGuideChannel?) {
        editing = ch
        spec = if (ch == null) GuideChannelSpec(kinds = emptyList(), air = ChannelMakerLogic.PICKS_AIR)
        else ChannelMakerLogic.forEdit(ch.spec)
        marathon = ch?.spec?.show != null
        rulesOpen = ch != null && ch.spec.kinds.isNotEmpty()
        query = ""
        problem = null
    }

    LaunchedEffect(startWith) { if (startWith != null) open(startWith) }

    // what it would air, asked of the server a moment after the last change
    LaunchedEffect(spec, editing) {
        val forPreview = ChannelMakerLogic.forSave(spec).let { if (it.name.isBlank()) it.copy(name = "preview") else it }
        if (ChannelMakerLogic.problem(forPreview) != null) {
            preview = null
            previewNote = null
            return@LaunchedEffect
        }
        delay(600)
        when (val r = api.previewGuideChannel(forPreview, editing?.id)) {
            is MusicApiResult.Success -> { preview = r.data; previewNote = null }
            is MusicApiResult.Error -> { preview = null; previewNote = "No preview from this server." }
            MusicApiResult.DeviceRevoked -> Unit
        }
    }

    // a picked show's seasons, read when its seasons are opened
    LaunchedEffect(seasonsFor) {
        val sid = seasonsFor?.removePrefix("show:")?.toIntOrNull() ?: return@LaunchedEffect
        if (seasonsByShow.containsKey(sid)) return@LaunchedEffect
        val r = api.fetchShowDetail(sid)
        if (r is MusicApiResult.Success) {
            seasonsByShow[sid] = r.data.seasons.map { it.seasonNumber }.filter { it > 0 }.sorted()
        }
    }

    fun delete() {
        val ch = editing ?: return
        if (!confirmDelete) {
            confirmDelete = true
            return
        }
        saving = true
        scope.launch {
            val r = api.deleteSavedGuideChannel(ch.id)
            saving = false
            confirmDelete = false
            when (r) {
                is MusicApiResult.Success -> onDeleted(ch.id)
                is MusicApiResult.Error -> problem = r.message
                MusicApiResult.DeviceRevoked -> Unit
            }
        }
    }

    fun save(asCopy: Boolean) {
        confirmDelete = false
        val out = ChannelMakerLogic.forSave(spec)
        problem = ChannelMakerLogic.problem(out)
        if (problem != null) return
        saving = true
        scope.launch {
            val ch = editing
            val r = if (ch != null && !asCopy) api.updateSavedGuideChannel(ch.id, out)
            else api.createSavedGuideChannel(ch?.scope ?: "mine", out)
            saving = false
            when (r) {
                is MusicApiResult.Success -> onSaved(r.data, if (ch != null && !asCopy) ch.id else null)
                is MusicApiResult.Error -> problem = r.message
                MusicApiResult.DeviceRevoked -> Unit
            }
        }
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = SoulSyncColors.BgPrimary),
            border = BorderStroke(1.dp, SoulSyncColors.Line),
            modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 14.dp, vertical = 20.dp),
        ) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("head") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (editing != null) "Change ${editing?.spec?.name}" else "Make a channel",
                            color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(onClick = onDismiss, modifier = Modifier.focusRequester(topFocus).dpadFocusable(CircleShape)) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }
                }

                if (editing == null && startWith == null && mine.isNotEmpty()) {
                    item("mine") {
                        Section("Change one of yours") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(mine, key = { "m-${it.id}" }) { ch ->
                                    Chip(ch.spec.name.ifBlank { "Channel" }, false) { open(ch) }
                                }
                            }
                        }
                    }
                }

                if (editing == null && startWith == null) {
                    item("starters") {
                        Section("Start from") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(ChannelMakerLogic.STARTERS, key = { "s-${it.id}" }) { st ->
                                    StarterCard(st.label, st.hint) {
                                        val make = st.make
                                        if (make == null) {
                                            marathon = true
                                            spec = GuideChannelSpec(kinds = emptyList(), order = "in_order")
                                        } else {
                                            marathon = false
                                            spec = make(genres)
                                            rulesOpen = spec.kinds.isNotEmpty()
                                        }
                                        query = ""
                                        problem = null
                                    }
                                }
                            }
                        }
                    }
                }

                item("name") {
                    MakerField(
                        value = spec.name,
                        placeholder = "Channel name",
                        title = "Name the channel",
                        onChange = { spec = spec.copy(name = it.take(60)) },
                    )
                }

                if (marathon) {
                    item("marathon") {
                        val sid = spec.show
                        val title = sid?.let { byKey["show:$it"]?.title }
                        Section(if (sid == null) "Pick the show" else "Every episode of $title, in order") {
                            if (sid != null) Chip("Pick another show", false) { spec = spec.copy(show = null) }
                        }
                    }
                }

                item("search") {
                    Section(if (marathon) "Find the show" else "What's on it") {
                        MakerField(
                            value = query,
                            placeholder = if (marathon) "Search your shows" else "Search shows, films and YouTube",
                            title = if (marathon) "Find the show" else "Find shows, films or YouTube channels",
                            onChange = { query = it },
                            search = true,
                        )
                    }
                }

                items(hits, key = { "hit-${it.key}" }) { hit ->
                    val added = picks.any { it.key == hit.key } || (marathon && spec.show?.let { "show:$it" } == hit.key)
                    val kept = excludes.any { it.key == hit.key }
                    PickableRow(hit.title, hit.detail, hit.art) {
                        if (marathon) {
                            Chip(if (added) "Picked" else "Pick", added) {
                                spec = spec.copy(show = hit.pick.id.content.toIntOrNull(), name = spec.name.ifBlank { hit.title })
                                query = ""
                            }
                        } else {
                            Chip(if (added) "Added" else "Add", added) {
                                spec = spec.copy(
                                    picks = if (added) ChannelMakerLogic.removePick(picks, hit.key)
                                    else ChannelMakerLogic.addPick(picks, hit.pick),
                                )
                            }
                            if (spec.kinds.isNotEmpty()) {
                                Chip(if (kept) "Kept off" else "Keep off", kept) {
                                    spec = spec.copy(
                                        exclude = if (kept) excludes.filterNot { it.key == hit.key }
                                        else excludes + ChannelPick(hit.pick.type, hit.pick.id),
                                    )
                                }
                            }
                        }
                    }
                }

                if (!marathon && picks.isNotEmpty()) {
                    item("picks-head") { Label("On this channel (${picks.size})") }
                    items(picks, key = { "pick-${it.key}" }) { p ->
                        val info = byKey[p.key]
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PickableRow(info?.title ?: p.id.content, info?.detail ?: p.type, info?.art) {
                                Chip("✕", false) { spec = spec.copy(picks = ChannelMakerLogic.removePick(picks, p.key)) }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                listOf(1 to "Less", 2 to "Normal", 3 to "More").forEach { (w, label) ->
                                    Chip(label, (p.weight ?: 2) == w) {
                                        spec = spec.copy(picks = ChannelMakerLogic.setWeight(picks, p.key, w))
                                    }
                                }
                                if (p.type == "show") {
                                    val n = p.seasons?.size
                                    Chip(if (n == null) "All seasons" else "$n season${if (n == 1) "" else "s"}", seasonsFor == p.key) {
                                        seasonsFor = if (seasonsFor == p.key) null else p.key
                                    }
                                }
                                if (flow == Flow.IN_ORDER) {
                                    Chip("↑", false) { spec = spec.copy(picks = ChannelMakerLogic.move(picks, p.key, -1)) }
                                    Chip("↓", false) { spec = spec.copy(picks = ChannelMakerLogic.move(picks, p.key, 1)) }
                                }
                            }
                            if (seasonsFor == p.key) {
                                val sid = p.id.content.toIntOrNull()
                                val seasons = sid?.let { seasonsByShow[it] }
                                if (seasons == null) {
                                    Text("Reading the seasons…", color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
                                } else {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(seasons, key = { "se-${p.key}-$it" }) { s ->
                                            val picked = p.seasons
                                            val on = picked == null || s in picked
                                            Chip("Season $s", on) {
                                                val cur = p.seasons ?: seasons
                                                val next = if (s in cur) cur - s else cur + s
                                                spec = spec.copy(picks = ChannelMakerLogic.setSeasons(picks, p.key, next, seasons))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (!marathon) {
                    item("rules") {
                        Section("Also add everything that matches") {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Chip(if (rulesOpen) "Rules on" else "Add rules", rulesOpen) {
                                    rulesOpen = !rulesOpen
                                    if (!rulesOpen) spec = spec.copy(kinds = emptyList(), exclude = null)
                                }
                            }
                            if (rulesOpen) {
                                Label("From")
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("movies" to "Films", "tv" to "TV", "youtube" to "YouTube").forEach { (k, label) ->
                                        val on = k in spec.kinds
                                        Chip(label, on) { spec = spec.copy(kinds = if (on) spec.kinds - k else spec.kinds + k) }
                                    }
                                }
                                if (("movies" in spec.kinds || "tv" in spec.kinds) && genres.isNotEmpty()) {
                                    Label("Genres")
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(genres, key = { "g-$it" }) { g ->
                                            val on = spec.genres.any { it.equals(g, true) }
                                            Chip(g, on) { spec = spec.copy(genres = if (on) spec.genres.filterNot { it.equals(g, true) } else spec.genres + g) }
                                        }
                                    }
                                    Label("Decades")
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(listOf(1960, 1970, 1980, 1990, 2000, 2010, 2020), key = { "d-$it" }) { d ->
                                            val on = d in spec.decades
                                            Chip("${d}s", on) { spec = spec.copy(decades = if (on) spec.decades - d else spec.decades + d) }
                                        }
                                    }
                                }
                                if ("youtube" in spec.kinds && youtubeChannels.isNotEmpty()) {
                                    Label("YouTube channels")
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(youtubeChannels, key = { "y-$it" }) { y ->
                                            val on = y in spec.youtubeChannels
                                            Chip(y, on) { spec = spec.copy(youtubeChannels = if (on) spec.youtubeChannels - y else spec.youtubeChannels + y) }
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Chip("Kids only", spec.kids) { spec = spec.copy(kids = !spec.kids) }
                                    spec.minScore?.let { s -> Chip("★ $s+", true) { spec = spec.copy(minScore = null) } }
                                    spec.addedDays?.let { d -> Chip("Added in $d days", true) { spec = spec.copy(addedDays = null) } }
                                }
                                if (excludes.isNotEmpty()) {
                                    Label("Kept off")
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(excludes, key = { "x-${it.key}" }) { x ->
                                            Chip("${byKey[x.key]?.title ?: x.id.content} ✕", true) {
                                                spec = spec.copy(exclude = excludes.filterNot { it.key == x.key })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item("air") {
                        Section("How it airs") {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(Flow.TURNS to "Everything takes turns", Flow.SHUFFLE to "Shuffled", Flow.IN_ORDER to "In order")
                                    .forEach { (f, label) -> Chip(label, flow == f) { spec = ChannelMakerLogic.withFlow(spec, f) } }
                            }
                            val air = spec.air ?: ChannelMakerLogic.PICKS_AIR
                            Label("Episodes back to back")
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                (1..4).forEach { n -> Chip("$n", air.blocks == n) { spec = spec.copy(air = air.copy(blocks = n)) } }
                            }
                            Label("Films")
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Chip("Any time", !air.daypart) { spec = spec.copy(air = air.copy(daypart = false)) }
                                Chip("Evenings only", air.daypart) { spec = spec.copy(air = air.copy(daypart = true)) }
                            }
                        }
                    }
                }

                item("preview") {
                    val pv = preview
                    Section("Coming up") {
                        when {
                            pv != null && pv.programs.isNotEmpty() -> {
                                Text(
                                    "${pv.count} things · ${pv.hours} hours" + if (pv.blurb.isNotBlank()) " · ${pv.blurb}" else "",
                                    color = SoulSyncColors.TextSecondary, fontSize = 12.sp,
                                )
                                val fmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
                                pv.programs.take(8).forEach { prog ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(fmt.format(Date(prog.startSec * 1000)), color = SoulSyncColors.AccentLight,
                                            fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 64.dp))
                                        Text(
                                            prog.title + (prog.subtitle?.let { " · $it" } ?: ""),
                                            color = Color.White, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            pv != null -> Text("Nothing matches yet.", color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
                            previewNote != null -> Text(previewNote.orEmpty(), color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
                            else -> Text("Add something to see what it would air.", color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }

                item("save") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        problem?.let { Text(it, color = Color(0xFFFBBF24), fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        TvAwareButton(
                            onClick = { save(asCopy = false) },
                            enabled = !saving,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Accent, contentColor = SoulSyncColors.OnAccent),
                            modifier = Modifier.fillMaxWidth().height(44.dp).dpadFocusable(RoundedCornerShape(999.dp)),
                        ) { Text(if (saving) "Saving…" else if (editing != null) "Save changes" else "Make channel", fontWeight = FontWeight.Bold) }
                        if (editing != null) {
                            TvAwareButton(
                                onClick = { save(asCopy = true) },
                                enabled = !saving,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Card, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth().height(44.dp).dpadFocusable(RoundedCornerShape(999.dp)),
                            ) { Text("Save a copy", fontWeight = FontWeight.Bold) }
                            TvAwareButton(
                                onClick = { delete() },
                                enabled = !saving,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (confirmDelete) Color(0xFFB91C1C) else SoulSyncColors.Card,
                                    contentColor = if (confirmDelete) Color.White else Color(0xFFF87171),
                                ),
                                modifier = Modifier.fillMaxWidth().height(44.dp).dpadFocusable(RoundedCornerShape(999.dp)),
                            ) {
                                Text(
                                    if (confirmDelete) "Press again to delete ${editing?.spec?.name.orEmpty()}" else "Delete channel",
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text.uppercase(), color = SoulSyncColors.TextSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(title)
        content()
    }
}

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, if (on) SoulSyncColors.AccentLight else SoulSyncColors.Line, CircleShape)
            .dpadFocusable(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun StarterCard(label: String, hint: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .widthIn(min = 150.dp, max = 190.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(SoulSyncColors.Card)
            .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(12.dp))
            .dpadFocusable(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        Text(hint, color = SoulSyncColors.TextSecondary, fontSize = 11.sp, maxLines = 2)
    }
}

@Composable
private fun PickableRow(title: String, detail: String, art: String?, actions: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 36.dp, height = 52.dp).clip(RoundedCornerShape(6.dp)).background(SoulSyncColors.CardRaised),
        ) {
            if (art != null) SoulSyncArtwork(url = art, contentDescription = null, modifier = Modifier.size(width = 36.dp, height = 52.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = SoulSyncColors.TextSecondary, fontSize = 11.sp, maxLines = 1)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { actions() }
    }
}

/**
 * a text box. on a tv the keyboard takes the d-pad the moment a field is focused, so
 * the box is a pill there: ok opens the keyboard in its own dialog, done comes back
 */
@Composable
private fun MakerField(
    value: String,
    placeholder: String,
    title: String,
    onChange: (String) -> Unit,
    search: Boolean = false,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    if (!LocalIsTv.current) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            placeholder = { Text(placeholder, fontSize = 13.sp) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    var open by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, SoulSyncColors.LineStrong, RoundedCornerShape(12.dp))
            .dpadFocusable(RoundedCornerShape(12.dp))
            .clickable { open = true }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = value.ifBlank { placeholder },
            color = if (value.isBlank()) SoulSyncColors.TextSecondary else Color.White,
            fontSize = 14.sp,
            fontWeight = if (value.isBlank()) FontWeight.Normal else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (open) {
        var draft by remember { mutableStateOf(value) }
        val input = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(80L)
            runCatching { input.requestFocus() }
        }
        val done = {
            onChange(draft)
            keyboard?.hide()
            open = false
        }
        AlertDialog(
            onDismissRequest = { open = false },
            containerColor = SoulSyncColors.Surface,
            title = { Text(title, color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    placeholder = { Text(placeholder) },
                    keyboardOptions = KeyboardOptions(imeAction = if (search) ImeAction.Search else ImeAction.Done),
                    keyboardActions = KeyboardActions(onSearch = { done() }, onDone = { done() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(input),
                )
            },
            confirmButton = {
                TvAwareTextButton(onClick = { done() }, modifier = Modifier.dpadFocusable(CircleShape)) {
                    Text(if (search) "Search" else "Done", color = SoulSyncColors.AccentLight, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TvAwareTextButton(onClick = { open = false }, modifier = Modifier.dpadFocusable(CircleShape)) {
                    Text("Cancel", color = SoulSyncColors.TextSecondary)
                }
            },
        )
    }
}
