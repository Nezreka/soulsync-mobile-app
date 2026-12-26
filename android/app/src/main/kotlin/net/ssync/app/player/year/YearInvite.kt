package net.ssync.app.player.year

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.PlayerApiClient
import net.ssync.player.year.YearClient
import net.ssync.player.year.YearReady

/** what the last visit was told, so the card is there at once on the next */
private var known: Pair<String, YearReady?>? = null

/** is there a year to show. the card comes in at the top of [list]: somebody who is there sees it */
@Composable
internal fun rememberYearReady(api: PlayerApiClient, list: LazyListState): State<YearReady?> {
    val ready = remember(api) { mutableStateOf(known?.takeIf { it.first == api.baseUrl }?.second) }
    LaunchedEffect(api) {
        val now = YearClient(api.baseUrl, api.pinnedAuthenticatedClient).ready()?.takeIf { it.ready }
        known = api.baseUrl to now
        if (now != null && ready.value == null && list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0)
        ready.value = now
    }
    return ready
}

/** the way into the story: on top around new year, at the end of the page for the rest of it */
internal fun LazyListScope.yearInvite(ready: YearReady?, top: Boolean, api: PlayerApiClient, coordinator: PlaybackCoordinator) {
    if (ready == null || ready.season != top) return
    item(key = "year") { YearInvite(ready, api, coordinator) }
}

@Composable
internal fun YearInvite(ready: YearReady, api: PlayerApiClient, coordinator: PlaybackCoordinator) {
    val open = rememberSaveable { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier.padding(horizontal = if (LocalIsTv.current) 24.dp else 16.dp).fillMaxWidth().heightIn(min = 124.dp).dpadFocusable(shape).clip(shape)
            .clickable(role = Role.Button) { open.value = true },
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(Color(0xFF170A2B))
            for ((c, x, y) in listOf(Triple(Color(0xFFE4572E), 0.95f, 0f), Triple(Color(0xFF7C3AED), 0.45f, 1f), Triple(Color(0xFFDB2777), 0.08f, 0.1f))) {
                val at = Offset(size.width * x, size.height * y)
                val r = size.width * 0.5f
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.75f), c.copy(alpha = 0f)), at, r), r, at)
            }
        }
        Column(Modifier.align(Alignment.CenterStart).padding(start = 20.dp, end = 88.dp, top = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (ready.season) "Your ${ready.year}" else "Your year", color = Color.White, fontSize = 34.sp, lineHeight = 1.05.em, letterSpacing = (-0.03).em, fontWeight = FontWeight.Black)
            Text(
                if (ready.season) "Your year in listening is ready." else "The last twelve months in listening.",
                color = Color.White.copy(alpha = 0.86f), fontSize = 14.5.sp, fontWeight = FontWeight.Medium,
            )
        }
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 20.dp).size(52.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color(0xFF170A2B), modifier = Modifier.size(30.dp))
        }
    }
    if (open.value) YearStoryScreen(api, coordinator, onDismiss = { open.value = false })
}
