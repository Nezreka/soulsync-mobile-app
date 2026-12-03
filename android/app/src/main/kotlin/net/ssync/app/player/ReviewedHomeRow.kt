package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.RecentReview

/*
 * Home's "Reviewed on your server": what people here said lately about
 * things this profile can watch or hear, one card per title, newest first.
 * quiet: no row at all when nobody reviewed anything.
 */

/** kept across Home's recompositions and its tv/phone layouts; read again after any save */
object RecentReviews {
    var list by mutableStateOf<List<RecentReview>>(emptyList())
        private set

    suspend fun refresh(api: PlayerApiClient) {
        (api.ratings.fetchRecent() as? MusicApiResult.Success)?.data?.let { got ->
            list = got.filter { !it.title.href.isNullOrBlank() && NotificationRoutes.destinationFor(it.title.href) != null }
        }
    }

    fun forget() {
        list = emptyList()
    }
}

@Composable
fun ReviewedOnServerRow(
    api: PlayerApiClient,
    onNavigate: (PlayerDestination) -> Unit,
    modifier: Modifier = Modifier,
    startPadding: Dp? = null,
) {
    val version = RatingsHub.version
    LaunchedEffect(version) { RecentReviews.refresh(api) }
    val list = RecentReviews.list
    if (list.isEmpty()) return
    val isTv = LocalIsTv.current
    val start = startPadding ?: if (isTv) 48.dp else 16.dp
    Column(modifier) {
        Text(
            "Reviewed on your server",
            color = Color.White,
            fontSize = if (isTv) 22.sp else 19.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(start = start, end = 16.dp),
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(start = start, end = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 12.dp),
        ) {
            items(list, key = { it.id }) { rv ->
                ReviewedCard(api, rv, isTv) {
                    ReviewJump.request(rv.id)
                    TitleLinks.open(rv.title.href, onNavigate)
                }
            }
        }
    }
}

@Composable
private fun ReviewedCard(api: PlayerApiClient, rv: RecentReview, isTv: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .width(if (isTv) 320.dp else 270.dp)
            .height(if (isTv) 168.dp else 156.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .dpadFocusable(RoundedCornerShape(16.dp), scaleOnFocus = true)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp, 56.dp).clip(RoundedCornerShape(8.dp))) {
                SoulSyncArtwork(
                    url = api.artwork.resolve(rv.title.artwork),
                    contentDescription = null,
                    fallbackIcon = Icons.Default.Star,
                    modifier = Modifier.matchParentSize(),
                    maxPx = 200,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(rv.title.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                rv.rating?.let { StarsDisplay(it, size = 12.dp) }
            }
        }
        Text(
            when {
                rv.spoiler -> "Has spoilers. Open it to read."
                rv.body.isNotBlank() -> "“${rv.body}”"
                else -> ""
            },
            color = SoulSyncColors.TextSoft,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontStyle = if (rv.spoiler) FontStyle.Italic else FontStyle.Normal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = true).fillMaxWidth(),
        )
        Text(
            "${rv.profile.name} · ${ageOf(rv.createdAt)}",
            color = SoulSyncColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
