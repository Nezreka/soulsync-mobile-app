package net.ssync.app.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.ssync.player.PlayerApiClient

/*
 * the tv detail pages' stars and reviews, kept out of their hero and list
 * lambdas (big compose lambdas fail the shield's verifier).
 */

/**
 * under the title: the server's score beside the outside scores, then your
 * stars. the star row sits between the synopsis and the buttons, so up from
 * Play lands on it, left and right rate, up again goes on to the synopsis
 */
@Composable
internal fun TvTitleStars(
    api: PlayerApiClient,
    t: RateTarget,
    imdb: Double?,
    rt: Int?,
    metacritic: Int?,
    tmdb: Double?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ServerScoreBadge(api, t)
            TvScoresRow(imdb = imdb, rt = rt, metacritic = metacritic, tmdb = tmdb)
        }
        YourRatingRow(api, t)
    }
}

/** "Reviews on your server" as one page section; focus inside keeps itself on screen */
@Composable
internal fun TvServerReviewsItem(
    api: PlayerApiClient,
    t: RateTarget,
    title: String,
    listState: LazyListState,
    @Suppress("UNUSED_PARAMETER") index: Int,
) {
    Box(Modifier.padding(start = TvDetailGutter, end = 36.dp)) {
        ServerReviewsSection(
            api = api,
            t = t,
            title = title,
            listState = listState,
            modifier = Modifier.widthIn(max = 760.dp),
        )
    }
}

/** an album page's reviews: lined up with the page's own gutters */
@Composable
internal fun AlbumReviewsItem(api: PlayerApiClient, t: RateTarget, title: String) {
    val isTv = net.ssync.pairing.ui.LocalIsTv.current
    Box(Modifier.padding(start = if (isTv) 78.dp else 0.dp, end = if (isTv) 32.dp else 0.dp, top = 14.dp)) {
        ServerReviewsSection(api = api, t = t, title = title, modifier = Modifier.widthIn(max = 760.dp))
    }
}
