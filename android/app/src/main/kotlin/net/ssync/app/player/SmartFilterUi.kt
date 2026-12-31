package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.app.afterHeldOk
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable

/** the choices a library page offers its filter sheet: only values its titles really have */
data class SmartFilterChoices(
    val genres: List<String>,
    val decades: List<Int>,
    val contentRatings: List<String>,
    val studios: List<String>,
    /** "Studio" on movies, "Network" on shows */
    val studioLabel: String,
    /** movies know what this profile has seen and how long each is; the show catalog doesn't */
    val offersWatch: Boolean,
    val offersLength: Boolean,
)

private val SCORE_STEPS = listOf(6.0, 7.0, 8.0, 9.0)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SmartChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, if (selected) SoulSyncColors.Accent.copy(alpha = 0.65f) else SoulSyncColors.Line, shape)
            .dpadFocusable(shape)
            .combinedClickable(interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = if (net.ssync.pairing.ui.LocalIsTv.current) null else androidx.compose.foundation.LocalIndication.current, onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else SoulSyncColors.TextSoft,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text.uppercase(),
        color = SoulSyncColors.TextSecondary,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.1.sp,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipGroup(options: List<T>, label: (T) -> String, selected: (T) -> Boolean, onTap: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        options.forEach { o -> SmartChip(label(o), selected(o), { onTap(o) }) }
    }
}

private fun <T> Set<T>.toggle(v: T): Set<T> = if (v in this) this - v else this + v

/**
 * the library's filter sheet. every tap applies at once (the count on the
 * button says how many titles are left), so there is no apply step to miss;
 * a filter worth keeping is saved under a name and comes back as a pill
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SmartFilterSheet(
    filter: SmartFilter,
    onChange: (SmartFilter) -> Unit,
    resultCount: Int,
    choices: SmartFilterChoices,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var naming by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SoulSyncColors.PanelSolid,
        contentColor = SoulSyncColors.TextPrimary,
    ) {
        LightBars()
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Filter and sort", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                if (!filter.isDefault) {
                    TextButton(onClick = { onChange(SmartFilter()) }) { Text("Clear all", color = SoulSyncColors.AccentLight) }
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionTitle("Sort by")
                ChipGroup(
                    LibrarySortKey.entries, { it.label }, { it == filter.sort },
                ) { k ->
                    onChange(
                        if (k == filter.sort && k != LibrarySortKey.RANDOM) filter.copy(descending = !filter.descending)
                        else filter.copy(sort = k, descending = k.defaultDescending, seed = if (k == LibrarySortKey.RANDOM) System.nanoTime() else filter.seed),
                    )
                }
                if (filter.sort != LibrarySortKey.RANDOM) {
                    ChipGroup(
                        listOf(true, false),
                        { if (it) filter.sort.newestFirstLabel else filter.sort.oldestFirstLabel },
                        { it == filter.descending },
                    ) { onChange(filter.copy(descending = it)) }
                }
                if (choices.offersWatch) {
                    SectionTitle("Watched")
                    ChipGroup(WatchState.entries, { it.label }, { it == filter.watch }) { onChange(filter.copy(watch = it)) }
                }
                if (choices.genres.isNotEmpty()) {
                    SectionTitle("Genre")
                    ChipGroup(choices.genres, { it }, { it in filter.genres }) { onChange(filter.copy(genres = filter.genres.toggle(it))) }
                }
                if (choices.decades.isNotEmpty()) {
                    SectionTitle("Decade")
                    ChipGroup(choices.decades, { "${it}s" }, { it in filter.decades }) { onChange(filter.copy(decades = filter.decades.toggle(it))) }
                }
                SectionTitle("Rating")
                ChipGroup(listOf<Double?>(null) + SCORE_STEPS, { it?.let { s -> "${s.toInt()}+" } ?: "Any score" }, { it == filter.minRating }) {
                    onChange(filter.copy(minRating = it))
                }
                if (choices.contentRatings.isNotEmpty()) {
                    SectionTitle("Content rating")
                    ChipGroup(choices.contentRatings, { it }, { it in filter.contentRatings }) {
                        onChange(filter.copy(contentRatings = filter.contentRatings.toggle(it)))
                    }
                }
                if (choices.offersLength) {
                    SectionTitle("Length")
                    ChipGroup(LengthBand.entries, { it.label }, { it == filter.length }) { onChange(filter.copy(length = it)) }
                }
                if (choices.studios.isNotEmpty()) {
                    SectionTitle(choices.studioLabel)
                    ChipGroup(choices.studios.take(24), { it }, { it in filter.studios }) {
                        onChange(filter.copy(studios = filter.studios.toggle(it)))
                    }
                }
                Spacer(Modifier.size(8.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (filter.activeCount > 0) {
                    TextButton(onClick = { naming = true }) { Text("Save as smart filter", color = SoulSyncColors.AccentLight) }
                }
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SoulSyncColors.Accent)
                        .dpadFocusable(RoundedCornerShape(50))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 20.dp, vertical = 11.dp),
                ) {
                    Text(
                        text = if (resultCount == 1) "Show 1 title" else "Show $resultCount titles",
                        color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    )
                }
            }
        }
    }
    if (naming) {
        var name by remember { mutableStateOf(filter.summary().take(40)) }
        AlertDialog(
            onDismissRequest = { naming = false },
            containerColor = SoulSyncColors.PanelSolid,
            title = { Text("Save smart filter", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "It stays on this page as a pill, and updates as your library changes.",
                        color = SoulSyncColors.TextSecondary, fontSize = 13.sp,
                    )
                    OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true, label = { Text("Name") })
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    onSave(name.trim())
                    naming = false
                }) { Text("Save", color = SoulSyncColors.AccentLight) }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel", color = SoulSyncColors.TextSecondary) } },
        )
    }
}

/**
 * the strip under a library's title: Filters (with how many are on), the
 * sort in a word with its direction, then saved smart filters and every
 * active filter as a chip that clears itself
 */
@Composable
internal fun SmartFilterStrip(
    filter: SmartFilter,
    onChange: (SmartFilter) -> Unit,
    onOpenSheet: () -> Unit,
    saved: List<SavedSmartFilter>,
    onApplySaved: (SavedSmartFilter) -> Unit,
    onDeleteSaved: (SavedSmartFilter) -> Unit,
) {
    androidx.compose.foundation.lazy.LazyRow(
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "filters") {
            StripButton(
                icon = { Icon(Icons.Default.FilterList, null, tint = Color.White, modifier = Modifier.size(16.dp)) },
                label = if (filter.activeCount > 0) "Filters · ${filter.activeCount}" else "Filters",
                on = filter.activeCount > 0,
                onClick = onOpenSheet,
            )
        }
        item(key = "sort") {
            StripButton(
                icon = {
                    Icon(
                        when {
                            filter.sort == LibrarySortKey.RANDOM -> Icons.Default.Shuffle
                            filter.descending -> Icons.Default.ArrowDownward
                            else -> Icons.Default.ArrowUpward
                        },
                        null, tint = Color.White, modifier = Modifier.size(15.dp),
                    )
                },
                label = filter.sort.label,
                on = !(filter.sort == LibrarySortKey.ADDED && filter.descending),
                // a tap turns it round (random reshuffles); the sheet picks another sort
                onClick = {
                    onChange(
                        if (filter.sort == LibrarySortKey.RANDOM) filter.copy(seed = System.nanoTime())
                        else filter.copy(descending = !filter.descending),
                    )
                },
            )
        }
        saved.forEach { s ->
            item(key = "saved:${s.name}") {
                val on = s.filter.copy(seed = 0) == filter.copy(seed = 0)
                var asking by remember { mutableStateOf(false) }
                SmartChip(
                    label = s.name,
                    selected = on,
                    onClick = { if (on) onChange(SmartFilter()) else onApplySaved(s) },
                    onLongClick = { asking = true },
                )
                if (asking) {
                    AlertDialog(
                        onDismissRequest = { asking = false },
                        modifier = Modifier.afterHeldOk(),
                        containerColor = SoulSyncColors.PanelSolid,
                        title = { Text("Remove “${s.name}”?", color = Color.White) },
                        text = { Text(s.filter.summary(), color = SoulSyncColors.TextSecondary) },
                        confirmButton = {
                            TextButton(onClick = {
                                onDeleteSaved(s)
                                asking = false
                            }) { Text("Remove", color = SoulSyncColors.Danger) }
                        },
                        dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep", color = SoulSyncColors.TextSecondary) } },
                    )
                }
            }
        }
        // what's on, each one clearable on its own
        activeChips(filter).forEach { (label, cleared) ->
            item(key = "on:$label") {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.08f))
                        .dpadFocusable(RoundedCornerShape(50))
                        .clickable { onChange(cleared) }
                        .padding(start = 11.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Default.Close, contentDescription = "Remove $label", tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(13.dp))
                }
            }
        }
    }
}

/** each active filter as (its label, the filter without it) */
internal fun activeChips(f: SmartFilter): List<Pair<String, SmartFilter>> = buildList {
    if (f.watch != WatchState.ALL) add(f.watch.label to f.copy(watch = WatchState.ALL))
    f.genres.sorted().forEach { add(it to f.copy(genres = f.genres - it)) }
    f.decades.sorted().forEach { add("${it}s" to f.copy(decades = f.decades - it)) }
    f.minRating?.let { add("${it.toInt()}+" to f.copy(minRating = null)) }
    f.contentRatings.sorted().forEach { add(it to f.copy(contentRatings = f.contentRatings - it)) }
    if (f.length != LengthBand.ANY) add(f.length.label to f.copy(length = LengthBand.ANY))
    f.studios.sorted().forEach { add(it to f.copy(studios = f.studios - it)) }
}

@Composable
private fun StripButton(icon: @Composable () -> Unit, label: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (on) SoulSyncColors.Accent.copy(alpha = 0.55f) else SoulSyncColors.Line, shape)
            .dpadFocusable(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon()
        Text(label, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** one library page's filter, its saved filters and whether the sheet is open */
@androidx.compose.runtime.Stable
internal class SmartFilterState(private val page: String, private val context: android.content.Context) {
    var filter by mutableStateOf(SmartFilter())
    var saved by mutableStateOf(SmartFilterStore.load(context, page))
        private set
    var sheetOpen by mutableStateOf(false)

    fun save(name: String) {
        saved = SmartFilterStore.upsert(saved, SavedSmartFilter(name, filter.copy(seed = 0)))
        SmartFilterStore.save(context, page, saved)
    }

    fun delete(item: SavedSmartFilter) {
        saved = saved.filterNot { it.name == item.name }
        SmartFilterStore.save(context, page, saved)
    }
}

@Composable
internal fun rememberSmartFilterState(page: String): SmartFilterState {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    return remember(page) { SmartFilterState(page, context) }
}

/** the strip, and the sheet it opens */
@Composable
internal fun SmartFilterBarFor(state: SmartFilterState, resultCount: Int, choices: SmartFilterChoices) {
    SmartFilterStrip(
        filter = state.filter,
        onChange = { state.filter = it },
        onOpenSheet = { state.sheetOpen = true },
        saved = state.saved,
        onApplySaved = { state.filter = it.filter.copy(seed = System.nanoTime()) },
        onDeleteSaved = { state.delete(it) },
    )
    if (state.sheetOpen) {
        SmartFilterSheet(
            filter = state.filter,
            onChange = { state.filter = it },
            resultCount = resultCount,
            choices = choices,
            onSave = { state.save(it) },
            onDismiss = { state.sheetOpen = false },
        )
    }
}

private fun <T> List<T>.after(cur: T): T = this[(indexOf(cur) + 1).mod(size)]

/**
 * the TV library's smart filters: a remote has no sheet to scroll, so each
 * pill says its current choice and a press steps to the next. sort, its
 * direction (or a reshuffle), watched, decade, score and length; Clear
 * when anything is on
 */
@Composable
internal fun TvSmartFilterPills(
    filter: SmartFilter,
    onChange: (SmartFilter) -> Unit,
    decades: List<Int>,
    knowsWatch: Boolean,
) {
    TvCinemaPillTab(
        label = "Sort: ${filter.sort.label}",
        selected = filter.sort != LibrarySortKey.ADDED,
        onClick = {
            val next = LibrarySortKey.entries.after(filter.sort)
            onChange(filter.copy(sort = next, descending = next.defaultDescending, seed = System.nanoTime()))
        },
    )
    TvCinemaPillTab(
        label = when {
            filter.sort == LibrarySortKey.RANDOM -> "Shuffle again"
            filter.descending -> filter.sort.newestFirstLabel
            else -> filter.sort.oldestFirstLabel
        },
        selected = false,
        onClick = {
            onChange(
                if (filter.sort == LibrarySortKey.RANDOM) filter.copy(seed = System.nanoTime())
                else filter.copy(descending = !filter.descending),
            )
        },
    )
    if (knowsWatch) {
        TvCinemaPillTab(
            label = if (filter.watch == WatchState.ALL) "Watched: Any" else filter.watch.label,
            selected = filter.watch != WatchState.ALL,
            onClick = { onChange(filter.copy(watch = WatchState.entries.after(filter.watch))) },
        )
    }
    if (decades.size > 1) {
        val steps = listOf<Int?>(null) + decades
        val cur = filter.decades.singleOrNull()
        TvCinemaPillTab(
            label = cur?.let { "${it}s" } ?: "Any decade",
            selected = cur != null,
            onClick = {
                val next = steps.after(cur)
                onChange(filter.copy(decades = setOfNotNull(next)))
            },
        )
    }
    val scores = listOf<Double?>(null, 6.0, 7.0, 8.0, 9.0)
    TvCinemaPillTab(
        label = filter.minRating?.let { "Rated ${it.toInt()}+" } ?: "Any rating",
        selected = filter.minRating != null,
        onClick = { onChange(filter.copy(minRating = scores.after(filter.minRating))) },
    )
    if (knowsWatch) {
        TvCinemaPillTab(
            label = filter.length.label,
            selected = filter.length != LengthBand.ANY,
            onClick = { onChange(filter.copy(length = LengthBand.entries.after(filter.length))) },
        )
    }
    if (filter.activeCount > 0) {
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        TvCinemaPillTab(
            label = "Clear filters",
            selected = false,
            // the last pill goes with the filters, so the remote steps off it first
            onClick = { focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Left); onChange(filter.copy(watch = WatchState.ALL, decades = emptySet(), minRating = null, length = LengthBand.ANY, contentRatings = emptySet(), studios = emptySet(), genres = emptySet())) },
        )
    }
}
