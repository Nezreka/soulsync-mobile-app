package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.VideoChapter
import net.ssync.pairing.ui.LocalIsTv

/** the pure bits: which chapter a moment is in, and how its start reads */
internal object Chapters {
    /** the chapter [positionMs] falls in: the last one that started at or before it; -1 before the first */
    fun currentIndex(chapters: List<VideoChapter>, positionMs: Long): Int =
        chapters.indexOfLast { it.startMs <= positionMs }

    /** "4:05", "1:02:09" */
    fun clock(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}

/** one chapter: its picture (or a plain tile), its name and when it starts; the one playing is marked */
@Composable
internal fun ChapterCard(chapter: VideoChapter, index: Int, current: Boolean, width: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .width(width)
            .onFocusChanged { focused = it.isFocused }
            // on a tv the ring shows focus; the default highlight greyed a box behind the name
            .clickable(null, if (LocalIsTv.current) null else androidx.compose.foundation.LocalIndication.current, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(shape)
                .background(Color.White.copy(alpha = 0.06f))
                .border(
                    width = if (focused) 3.dp else if (current) 2.dp else 0.dp,
                    color = when {
                        focused -> Color.White
                        current -> SoulSyncColors.Accent
                        else -> Color.Transparent
                    },
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (chapter.thumbUrl != null) {
                AsyncImage(
                    model = chapter.thumbUrl,
                    imageLoader = LocalSoulSyncImageLoader.current,
                    contentDescription = chapter.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(Icons.Default.Movie, contentDescription = null, tint = Color.White.copy(alpha = 0.35f))
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.66f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(Chapters.clock(chapter.startMs), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text(
            text = "${index + 1}. ${chapter.title}",
            color = if (current) SoulSyncColors.AccentLight else Color.White,
            fontSize = 12.5.sp,
            fontWeight = if (current) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** a row of chapter cards that opens on the one playing */
@Composable
internal fun ChapterRow(
    chapters: List<VideoChapter>,
    positionMs: Long,
    cardWidth: androidx.compose.ui.unit.Dp,
    contentPadding: PaddingValues,
    onSeek: (Long) -> Unit,
) {
    val current = Chapters.currentIndex(chapters, positionMs)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = current.coerceAtLeast(0))
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = contentPadding) {
        itemsIndexed(chapters, key = { i, c -> "${c.startMs}:$i" }) { i, c ->
            ChapterCard(c, i, i == current, cardWidth) { onSeek(c.startMs) }
        }
    }
}

/** the player's Chapters pill opens this: every chapter, the one playing marked; a press jumps there */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChaptersSheet(chapters: List<VideoChapter>, positionMs: Long, onSeek: (Long) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SoulSyncColors.PanelSolid,
        contentColor = SoulSyncColors.TextPrimary,
    ) {
        LightBars()
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Chapters",
                fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            ChapterRow(
                chapters = chapters,
                positionMs = positionMs,
                cardWidth = if (LocalIsTv.current) 260.dp else 200.dp,
                contentPadding = PaddingValues(horizontal = 20.dp),
                onSeek = {
                    onSeek(it)
                    onDismiss()
                },
            )
        }
    }
}

/** the TV More panel's Chapters row */
@Composable
internal fun MorePanelChapters(chapters: List<VideoChapter>, positionMs: Long, onSeek: (Long) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Chapters", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 78.dp),
        )
        ChapterRow(chapters, positionMs, 240.dp, PaddingValues(start = 78.dp, end = 40.dp), onSeek)
    }
}

/** a video's chapters, asked for once when it opens; none (or a title kind without them) is empty */
@Composable
internal fun rememberChapters(api: net.ssync.player.PlayerApiClient, itemType: String, copy: PlayingCopy?): List<VideoChapter> {
    var chapters by remember(itemType, copy) { mutableStateOf<List<VideoChapter>>(emptyList()) }
    LaunchedEffect(itemType, copy) {
        val (itemId, part) = copy ?: return@LaunchedEffect
        if (itemType !in setOf("movie", "episode", "home", "youtube")) return@LaunchedEffect
        (api.fetchChapters(itemType, itemId, part) as? net.ssync.player.MusicApiResult.Success)?.let { res ->
            // one "chapter" covering the whole file isn't a chapter list
            chapters = res.data.takeIf { it.size > 1 }.orEmpty()
        }
    }
    return chapters
}
