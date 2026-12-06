package net.ssync.app.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.PlayerApiClient
import net.ssync.player.StarMath

/*
 * "Rate…" from a menu: a song (which has no page of its own), an album, an
 * episode on a tv, anything the server rates. a song's or an album's stars
 * are the ones the music apps show. its reviews are one row further.
 */

@Composable
internal fun RateSheet(
    api: PlayerApiClient,
    t: RateTarget,
    title: String,
    subtitle: String?,
    artwork: String?,
    onDismiss: () -> Unit,
) {
    var reviews by remember { mutableStateOf(false) }
    if (reviews) {
        ReviewsSheet(api, t, title) { reviews = false }
        return
    }
    val state = rememberTitleRating(api, t)
    val isTv = LocalIsTv.current
    // the row takes keys only once the server said this profile rates; until then it says why
    val row = net.ssync.player.StarRowState.of(RatingsHub.availability(t), state, isTv)
    val music = t.kind == "track" || t.kind == "album"
    val first = remember { FocusRequester() }
    val starsFocused = remember { mutableStateOf(false) }
    // the panel opens with its own first focus a beat later (AdaptiveTvSheet), and a slow
    // shield lands the dialog late: keep asking for the stars for a moment until they hold it
    LaunchedEffect(row.enabled) {
        if (!isTv || !row.enabled) return@LaunchedEffect
        repeat(12) {
            // once they hold it, stop: never pull focus back from where you moved it
            if (starsFocused.value) return@LaunchedEffect
            runCatching { first.requestFocus() }
            kotlinx.coroutines.delay(100)
        }
    }
    AdaptiveTvSheet(onDismissRequest = onDismiss, containerColor = SoulSyncColors.Panel2) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RateSheetHeader(api, title, subtitle ?: when (t.kind) {
                "track" -> "This song"
                "album" -> "This album"
                else -> null
            }, artwork)
            RateSheetStars(api, t, title, state?.rating, row, first) { starsFocused.value = it }
            val server = state?.server
            val avg = StarMath.average(server)
            if (avg.isNotEmpty()) {
                Text("$avg on your server (${server!!.count})", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
            }
            if (music && state != null) Text("The same stars your music apps show.", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
            if (state != null && (state.reviews > 0 || state.can.review)) {
                SheetRow(if (state.reviews > 0) "Reviews · ${state.reviews}" else "Write a review") { reviews = true }
            }
        }
    }
}

@Composable
private fun RateSheetStars(
    api: PlayerApiClient,
    t: RateTarget,
    title: String,
    v: Double?,
    row: net.ssync.player.StarRowState,
    first: FocusRequester,
    onFocus: (Boolean) -> Unit,
) {
    // no ratings on this server: say so, no dead stars
    if (RatingsHub.availability(t) == net.ssync.player.RateAvailability.UNAVAILABLE) {
        Text(row.hint, color = SoulSyncColors.TextSecondary, fontSize = 14.sp)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        StarPicker(
            value = v,
            onChange = { RatingsHub.rate(api, t, it) },
            size = 36.dp,
            enabled = row.enabled,
            label = "Rate $title",
            modifier = Modifier.focusRequester(first),
            onFocus = onFocus,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            row.hint,
            color = if (v != null) Color.White else SoulSyncColors.TextSecondary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun RateSheetHeader(api: PlayerApiClient, title: String, subtitle: String?, artwork: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))) {
            SoulSyncArtwork(url = api.artwork.resolve(artwork) ?: artwork, contentDescription = null, fallbackIcon = Icons.Default.Star, modifier = Modifier.matchParentSize())
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Rate $title", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun SheetRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .dpadFocusable(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = SoulSyncColors.TextSecondary)
    }
}

/** a title's reviews in a sheet: a song has no page, an episode on a tv has none either */
@Composable
internal fun ReviewsSheet(api: PlayerApiClient, t: RateTarget, title: String, onDismiss: () -> Unit) {
    AdaptiveTvSheet(onDismissRequest = onDismiss, containerColor = SoulSyncColors.Panel2, panelWidth = 620.dp) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 14.dp),
        ) {
            Text(title, color = SoulSyncColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 4.dp))
            ServerReviewsSection(api, t, title)
        }
    }
}
