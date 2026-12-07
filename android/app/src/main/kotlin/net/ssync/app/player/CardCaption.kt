package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** the profile's "Show titles on YouTube cards"; an older server sends none: on */
@Composable
internal fun youtubeTitlesOn(): Boolean = LocalPlayerSettings.current.showYoutubeTitles != false

/**
 * words over the bottom of a card's picture: the show (a youtube channel)
 * above the episode (the video), on a fade. the show is the larger, it's
 * what you look for; a long video title takes two lines and stops. the
 * same on the tv's tiles and the phone's cards (and the web player's)
 */
@Composable
internal fun BoxScope.CardCaption(
    show: String,
    title: String,
    /** a progress bar runs along the bottom: the words sit above it */
    overProgress: Boolean,
    compact: Boolean = false,
) {
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.45f to Color.Black.copy(alpha = 0.6f),
                    1f to Color.Black.copy(alpha = 0.86f),
                ),
            )
            .padding(
                start = 8.dp,
                end = 8.dp,
                top = if (compact) 18.dp else 24.dp,
                bottom = if (overProgress) 15.dp else 7.dp,
            ),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                show,
                color = Color.White,
                fontSize = if (compact) 11.5.sp else 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = if (compact) 14.sp else 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                title,
                color = Color.White.copy(alpha = 0.82f),
                fontSize = if (compact) 10.sp else 10.5.sp,
                lineHeight = if (compact) 12.5.sp else 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
