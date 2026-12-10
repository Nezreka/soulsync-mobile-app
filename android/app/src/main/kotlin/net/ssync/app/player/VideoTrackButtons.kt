package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import net.ssync.pairing.ui.dpadFocusable

/**
 * the video player's previous and next. their own functions: the overlay's
 * hud lambda sits at the shield's verifier limit, so nothing new goes inline
 * there (app-release-signing notes).
 */
@Composable
internal fun TvHudTrackButton(next: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .dpadFocusable(CircleShape, scaleOnFocus = true)
            .hudRoundFill(),
    ) {
        Icon(
            imageVector = if (next) Icons.Default.SkipNext else Icons.Default.SkipPrevious,
            contentDescription = if (next) "Next" else "Previous",
            tint = Color.White,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** the phone's centre row: a little smaller than the ten second skips beside it */
@Composable
internal fun PhoneHudTrackButton(next: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .dpadFocusable(CircleShape),
    ) {
        Icon(
            imageVector = if (next) Icons.Default.SkipNext else Icons.Default.SkipPrevious,
            contentDescription = if (next) "Next" else "Previous",
            tint = Color.White,
            modifier = Modifier.size(26.dp),
        )
    }
}
