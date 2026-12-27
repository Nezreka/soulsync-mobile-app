package net.ssync.app.player

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.MusicApiResult
import net.ssync.player.MyRating
import net.ssync.player.MyRatingsPage
import net.ssync.player.PlayerApiClient

/*
 * Your ratings: everything you rated, here or in a music app (songs and
 * albums share their stars), newest first or by your stars, narrowed to one
 * kind. each row opens its page; a review you wrote shows its first line.
 */

private val KINDS = listOf(
    "" to "Everything",
    "movie" to "Movies",
    "show" to "Shows",
    "season" to "Seasons",
    "episode" to "Episodes",
    "album" to "Albums",
    "track" to "Songs",
    "audiobook" to "Audiobooks",
    "podcast_episode" to "Podcasts",
    "youtube" to "YouTube",
)

private val SORTS = listOf("recent" to "Newest", "rating" to "Highest", "lowest" to "Lowest")

private val SQUARE = setOf("album", "track", "audiobook", "podcast_episode")

internal fun kindLabel(kind: String): String = KINDS.firstOrNull { it.first == kind }?.second.orEmpty()

@Composable
fun YourRatingsScreen(api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit, onDeviceRevoked: () -> Unit) {
    val isTv = LocalIsTv.current
    var kind by rememberKept("kind") { mutableStateOf("") }
    var sort by rememberKept("sort") { mutableStateOf("recent") }
    var page by rememberKept("page") { mutableStateOf<MyRatingsPage?>(null) }
    // the kind pills count from the whole list, so they don't vanish when one is picked
    var counts by rememberKept("counts") { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var failed by remember { mutableStateOf(false) }
    val version = RatingsHub.version
    LaunchedEffect(kind, sort, version) {
        when (val got = api.ratings.fetchMine(kind = kind.ifBlank { null }, sort = sort)) {
            is MusicApiResult.Success -> {
                page = got.data
                if (kind.isBlank()) counts = got.data.counts
                failed = false
            }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> failed = page == null
        }
    }
    val gutter = if (isTv) 48.dp else 16.dp
    LazyColumn(
        // the page's own gutter, moved clear of the sidebar rail on tv
        Modifier.fillMaxSize().padding(start = if (isTv) TvPageEdge - gutter else 0.dp),
        contentPadding = PaddingValues(bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 8.dp else 4.dp),
    ) {
        item(key = "head") {
            Column(Modifier.then(if (isTv) Modifier else Modifier.statusBarsPadding()).padding(start = gutter, end = gutter, top = if (isTv) 32.dp else 76.dp)) {
                Text("Your ratings", color = Color.White, fontSize = if (isTv) 30.sp else 26.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(12.dp))
            }
        }
        item(key = "kinds") {
            PillRow(KINDS.filter { it.first.isEmpty() || (counts[it.first] ?: 0) > 0 }.map { (k, label) ->
                Triple(k, if (k.isNotEmpty()) "$label · ${counts[k]}" else label, kind == k)
            }, gutter) { kind = it }
        }
        item(key = "sorts") {
            PillRow(SORTS.map { (k, label) -> Triple(k, label, sort == k) }, gutter) { sort = it }
        }
        val rows = page?.ratings.orEmpty()
        when {
            page == null && !failed -> item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SoulSyncColors.AccentLight)
                }
            }
            rows.isEmpty() -> item(key = "empty") {
                Column(Modifier.padding(horizontal = gutter, vertical = 30.dp)) {
                    Text(
                        if (failed) "Couldn't load your ratings" else if (kind.isNotEmpty()) "Nothing rated here yet" else "Nothing rated yet",
                        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Rate anything from its page, or when it finishes. Songs and albums you rate in a music app show up here too.",
                        color = SoulSyncColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            else -> items(rows, key = { "${it.itemType}:${it.itemId}" }) { row ->
                MyRatingRow(api, row, gutter) { TitleLinks.open(net.ssync.player.RateLinks.hrefFor(row), onNavigate) }
            }
        }
    }
}

@Composable
private fun PillRow(pills: List<Triple<String, String, Boolean>>, gutter: androidx.compose.ui.unit.Dp, onPick: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = gutter, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(pills, key = { it.first.ifEmpty { "all" } }) { (key, label, on) ->
            MomentChoicePublic(label, on) { onPick(key) }
        }
    }
}

@Composable
private fun MyRatingRow(api: PlayerApiClient, row: MyRating, gutter: androidx.compose.ui.unit.Dp, onOpen: () -> Unit) {
    val square = row.itemType in SQUARE
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = gutter - 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .tvArtFocus(RoundedCornerShape(14.dp))
            .clickable(enabled = net.ssync.player.RateLinks.hrefFor(row) != null, onClick = onOpen)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 52.dp, height = if (square) 52.dp else 76.dp).clip(RoundedCornerShape(8.dp))) {
            SoulSyncArtwork(
                url = api.artwork.resolve(row.artwork),
                contentDescription = null,
                fallbackIcon = Icons.Default.Star,
                modifier = Modifier.matchParentSize(),
                maxPx = 240,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(row.subtitle?.takeIf { it.isNotBlank() }, kindLabel(row.itemType).ifBlank { null }).joinToString(" · "),
                color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            row.review?.takeIf { it.body.isNotBlank() && !it.spoiler }?.let {
                Text("“${it.body}”", color = SoulSyncColors.TextSoft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            StarsDisplay(row.rating, size = 14.dp)
            if (row.ratedAt > 0) Text(ageOf(row.ratedAt), color = SoulSyncColors.TextSecondary, fontSize = 11.5.sp)
        }
    }
}
