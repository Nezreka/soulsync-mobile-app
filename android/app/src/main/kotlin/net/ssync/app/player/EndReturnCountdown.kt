package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.player.VideoEndReturn

/**
 * the wait before an ended video goes back to its page (VideoEndReturn):
 * "Back to Lost in 7" and how to stay, over the player. it takes no focus
 * and no touches, so the remote and the screen still reach the player under
 * it, and any key or touch there (lastActivityMs) puts it away. drawn by the
 * shell only while a wait is on; the shell's own timer does the going back.
 */
@Composable
internal fun EndReturnCountdown(coordinator: PlaybackCoordinator, isTv: Boolean) {
    val wait = coordinator.endWait ?: return
    val item = coordinator.activeItem ?: return
    if (!coordinator.showVideoOverlay || PipState.inPip || coordinator.endWaitKey(item) != wait.itemKey) return
    var now by remember(wait) { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(wait) {
        while (true) {
            delay(250L)
            now = android.os.SystemClock.elapsedRealtime()
        }
    }
    val hasPage = VideoEndReturn.page(item.itemType, item.itemId, item.parentId, item.isLiveGuide) != null
    val text = VideoEndReturn.countdownText(
        now, wait.atMs, coordinator.lastActivityMs,
        VideoEndReturn.pageName(item.itemType, item.title, item.subtitle), hasPage,
        hasNext = coordinator.videoQueue.size > 1,
    ) ?: return
    EndReturnPill(text, if (isTv) "Press any button to stay" else "Tap to stay")
}

@Composable
private fun EndReturnPill(text: String, hint: String) {
    Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 28.dp), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(14.dp))
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(hint, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        }
    }
}
