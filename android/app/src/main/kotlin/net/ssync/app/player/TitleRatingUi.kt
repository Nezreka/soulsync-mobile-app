package net.ssync.app.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import net.ssync.player.StarMath

/*
 * a title page's stars: "On your server" beside the outside scores (everyone
 * here who rated it), and yours under them, set with a tap or, on a tv, left
 * and right on the focused row. the guest sees the server's score only.
 */

/** reads the title's numbers once per page (and again after any save elsewhere) */
@Composable
internal fun rememberTitleRating(api: PlayerApiClient, t: RateTarget) =
    run {
        RatingsHub.bind(LocalContext.current)
        LaunchedEffect(t.key, api) { RatingsHub.load(api, t) }
        RatingsHub.get(t)
    }

/** ★ 4.3  On your server · 4: drawn like the outside scores beside it. nothing when nobody rated it */
@Composable
internal fun ServerScoreBadge(api: PlayerApiClient, t: RateTarget, onClick: (() -> Unit)? = null) {
    val server = rememberTitleRating(api, t)?.server ?: return
    val avg = StarMath.average(server)
    if (avg.isEmpty()) return
    val who = StarMath.whoRated(server.count)
    Row(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .then(if (onClick != null && !LocalIsTv.current) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { contentDescription = "$avg on your server. $who" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("★", color = StarGold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(avg, color = Color.White.copy(alpha = 0.92f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(
            "On your server · ${server.count}",
            color = SoulSyncColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** the outside scores with the server's own score first, wrapping on a phone */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScoresWithServer(
    api: PlayerApiClient,
    t: RateTarget,
    imdb: Double?,
    rt: Int?,
    metacritic: Int?,
    tmdb: Double?,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ServerScoreBadge(api, t)
        TvScoresRow(imdb = imdb, rt = rt, metacritic = metacritic, tmdb = tmdb)
    }
}

/** YOUR RATING ☆☆☆☆☆ Rate it. nothing for a profile the server says can't rate */
@Composable
internal fun YourRatingRow(
    api: PlayerApiClient,
    t: RateTarget,
    label: String = "Your rating",
    size: androidx.compose.ui.unit.Dp = if (LocalIsTv.current) 22.dp else 24.dp,
    modifier: Modifier = Modifier,
) {
    val state = rememberTitleRating(api, t) ?: return
    if (!state.can.rate) return
    val isTv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    val v = state.rating
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            label.uppercase(),
            color = SoulSyncColors.TextSecondary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.1.sp,
        )
        Spacer(Modifier.width(6.dp))
        StarPicker(
            value = v,
            onChange = { RatingsHub.rate(api, t, it) },
            size = size,
            gap = if (isTv) 5.dp else 6.dp,
            label = label,
            onFocus = { focused = it },
        )
        Spacer(Modifier.width(4.dp))
        Text(
            when {
                isTv && focused -> if (v == null) "◀ ▶ to rate" else "${StarMath.text(v)}  ◀ ▶"
                v != null -> StarMath.text(v)
                else -> "Rate it"
            },
            color = if (v != null) Color.White else SoulSyncColors.TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * both, for a page with no outside scores (an album, an episode, a book):
 * the server's score, then yours
 */
@Composable
internal fun HeroRating(api: PlayerApiClient, t: RateTarget, modifier: Modifier = Modifier, label: String = "Your rating") {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ServerScoreBadge(api, t)
        YourRatingRow(api, t, label = label)
    }
}
