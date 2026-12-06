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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.DetailPresentation
import net.ssync.player.TitleReview
import net.ssync.player.TitleVideo

/* the phone movie and show pages: the same scores, file chips, extras and
   reviews the tv page shows (TvDetailParts.kt), sized for a phone. */

/** the scores and the file chips under the hero, wrapping on a narrow screen */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhoneDetailFacts(
    imdb: Double?,
    rt: Int?,
    metacritic: Int?,
    tmdb: Double?,
    chips: List<String>,
    api: net.ssync.player.PlayerApiClient? = null,
    rate: RateTarget? = null,
) {
    val hasScores = DetailPresentation.scores(imdb, rt, metacritic, tmdb).isNotEmpty()
    if (!hasScores && chips.isEmpty() && rate == null) return
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // the server's own score sits first; yours is the Rate button with the others
        if (api != null && rate != null) {
            ScoresWithServer(api, rate, imdb = imdb, rt = rt, metacritic = metacritic, tmdb = tmdb)
        } else if (hasScores) {
            TvScoresRow(imdb = imdb, rt = rt, metacritic = metacritic, tmdb = tmdb)
        }
        if (chips.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                chips.forEach { TvMediaChips(listOf(it)) }
            }
        }
    }
}

/** Trailers & Extras as a phone rail */
internal fun LazyListScope.phoneExtrasRail(videos: List<TitleVideo>, onPlay: (TitleVideo) -> Unit) {
    if (videos.isEmpty()) return
    item(key = "phone-extras") {
        MediaRail(title = "Trailers & Extras") {
            items(videos, key = { it.key }) { v ->
                Column(
                    modifier = Modifier
                        .width(220.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .tvArtFocus(RoundedCornerShape(10.dp))
                        .clickable { onPlay(v) },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(124.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SoulSyncColors.Panel2),
                    ) {
                        SoulSyncArtwork(
                            url = "https://i.ytimg.com/vi/${v.key}/hqdefault.jpg",
                            contentDescription = v.name,
                            fallbackIcon = Icons.Default.Theaters,
                            maxPx = 480,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Text(
                        v.name?.takeIf { it.isNotBlank() } ?: (v.type ?: "Video"),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(v.type ?: "Video", color = SoulSyncColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1)
                }
            }
        }
    }
}

/** Ratings & Reviews as a phone rail; a tap reads the whole review */
internal fun LazyListScope.phoneReviewsRail(reviews: List<TitleReview>, onOpen: (TitleReview) -> Unit) {
    if (reviews.isEmpty()) return
    item(key = "phone-reviews") {
        MediaRail(title = "Ratings & Reviews") {
            items(reviews.size) { i ->
                val r = reviews[i]
                Column(
                    modifier = Modifier
                        .width(270.dp)
                        .height(150.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .dpadFocusable(RoundedCornerShape(12.dp))
                        .clickable { onOpen(r) }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReviewHeader(r)
                    Text(
                        text = r.content.replace(Regex("\\s+"), " ").trim(),
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ReviewHeader(r: TitleReview) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(SoulSyncColors.Accent.copy(alpha = 0.4f)),
            contentAlignment = Alignment.Center,
        ) {
            if (r.avatar != null) {
                SoulSyncArtwork(url = r.avatar, contentDescription = r.author, fallbackIcon = Icons.Default.Person, maxPx = 90, modifier = Modifier.fillMaxSize())
            } else {
                Text(r.author.take(1).uppercase(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(r.author, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            DetailPresentation.prettyDate(r.created)?.let { Text(it, color = SoulSyncColors.TextSecondary, fontSize = 11.sp) }
        }
        DetailPresentation.reviewStars(r.rating)?.let { stars ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(Icons.Default.Star, contentDescription = null, tint = Color(0xFFFBBF24), modifier = Modifier.size(13.dp))
                Text(stars, color = Color(0xFFFBBF24), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

/** a whole review in a bottom sheet (a side panel on a tv) */
@Composable
internal fun ReviewSheet(review: TitleReview, onDismiss: () -> Unit) {
    AdaptiveTvSheet(onDismissRequest = onDismiss, containerColor = SoulSyncColors.Panel2) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ReviewHeader(review)
            Text(review.content.trim(), color = Color.White.copy(alpha = 0.9f), fontSize = 14.5.sp, lineHeight = 22.sp)
        }
    }
}
