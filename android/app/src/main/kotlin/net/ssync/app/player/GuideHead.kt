package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.LiveTvMarks

/** how the guide fits this screen */
internal data class GuideLook(
    /** the page's top goes up with the channels. a tv keeps it: a remote walks there */
    val topScrolls: Boolean,
    /** a phone or a handheld held sideways: one line on top and slimmer rows (app #68) */
    val low: Boolean,
) {
    val rowHeight: Dp get() = if (low) 56.dp else 68.dp
}

internal fun guideLook(isTv: Boolean, screenHeightDp: Int) =
    GuideLook(topScrolls = !isTv, low = !isTv && screenHeightDp < LOW_SCREEN_DP)

/** the guide's own top: its name, what's shown, and the ways to look for a channel */
@Composable
internal fun GuideHead(
    look: GuideLook,
    isTv: Boolean,
    narrow: Boolean,
    mayMake: Boolean,
    count: String,
    hint: String,
    edge: Dp,
    filter: GuideFilter,
    onFilter: (GuideFilter) -> Unit,
    viewMode: GuideViewMode,
    onView: (GuideViewMode) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    onAskQuery: () -> Unit,
    onYourChannels: () -> Unit,
    onMakeChannel: () -> Unit,
) {
    if (look.low) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = edge, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "ask") { GuideQueryPill(query, onAskQuery) }
                items(GuideFilter.entries, key = { it.name }) { f -> GuideFilterPill(f, filter == f) { onFilter(f) } }
                if (mayMake) {
                    item(key = "yours") { YourChannelsPill(onYourChannels) }
                    item(key = "make") { MakeChannelPill(onMakeChannel) }
                }
            }
            GuideViewSwitch(viewMode, onView)
        }
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = edge, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("Guide", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                Text(count, color = SoulSyncColors.TextSecondary, fontSize = 11.sp)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isTv) GuideQueryPill(query, onAskQuery)
                if (!narrow && mayMake) YourChannelsPill(onYourChannels)
                if (!narrow && mayMake) MakeChannelPill(onMakeChannel)
                GuideViewSwitch(viewMode, onView)
            }
        }
        // four things in one line squeezed the switch to a letter a line on a phone
        if (narrow && mayMake) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                YourChannelsPill(onYourChannels)
                MakeChannelPill(onMakeChannel)
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(GuideFilter.entries, key = { it.name }) { f -> GuideFilterPill(f, filter == f) { onFilter(f) } }
        }

        // Never place a bare OutlinedTextField in the TV vertical D-pad path (auto-pops soft keyboard and traps navigation)
        if (!isTv) {
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text(hint, fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            )
        }
    }
}

@Composable
private fun GuideQueryPill(query: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (query.isNotBlank()) SoulSyncColors.Accent.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.08f))
            .border(1.dp, if (query.isNotBlank()) SoulSyncColors.AccentLight else SoulSyncColors.Line, CircleShape)
            .dpadFocusable(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        Text(
            text = if (query.isNotBlank()) "Filter: $query" else "Filter",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun GuideFilterPill(f: GuideFilter, on: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, if (on) SoulSyncColors.Accent.copy(alpha = 0.6f) else SoulSyncColors.Line, CircleShape)
            .dpadFocusable(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(f.label, color = if (on) Color.White else SoulSyncColors.TextSoft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MakeChannelPill(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(SoulSyncColors.Accent.copy(alpha = 0.22f))
            .border(1.dp, SoulSyncColors.AccentLight.copy(alpha = 0.65f), CircleShape)
            .dpadFocusable(CircleShape)
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        Text(
            text = "+ Make Channel",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** the grid, or what's on now */
@Composable
private fun GuideViewSwitch(picked: GuideViewMode, onPick: (GuideViewMode) -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.4f))
            .border(1.dp, SoulSyncColors.Line, CircleShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        GuideViewMode.entries.forEach { mode ->
            val on = picked == mode
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.24f) else Color.Transparent)
                    .dpadFocusable(CircleShape)
                    .clickable { onPick(mode) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (mode == GuideViewMode.GRID) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList,
                    contentDescription = mode.label,
                    tint = if (on) Color.White else SoulSyncColors.TextSecondary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = mode.label,
                    color = if (on) Color.White else SoulSyncColors.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** the filter leaves nothing */
@Composable
internal fun GuideNone() {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text("No channels match this filter.", color = SoulSyncColors.TextSoft, fontSize = 14.sp)
    }
}

/** the furthest the guide goes back and ahead, in hours */
private const val GUIDE_REACH = 24

/** a tv's time bar, over the grid: earlier, now, later and the clock */
@Composable
internal fun GuideTimeBar(offsetHours: Int, clock: String, onOffset: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GuideTimeButton("‹ Earlier", on = false, may = offsetHours > -GUIDE_REACH) { onOffset((offsetHours - 2).coerceAtLeast(-GUIDE_REACH)) }
        GuideTimeButton("Now", on = offsetHours == 0, may = true) { onOffset(0) }
        GuideTimeButton("Later ›", on = false, may = offsetHours < GUIDE_REACH) { onOffset((offsetHours + 2).coerceAtMost(GUIDE_REACH)) }
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = clock,
            color = SoulSyncColors.AccentLight,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun GuideTimeButton(label: String, on: Boolean, may: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (on) SoulSyncColors.Accent else SoulSyncColors.Line, CircleShape)
            .dpadFocusable(CircleShape)
            .clickableWhile(may) { onClick() }
            .padding(horizontal = if (label == "Now") 11.dp else 10.dp, vertical = 4.dp),
    ) {
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = if (label == "Now") FontWeight.Bold else FontWeight.SemiBold)
    }
}

/**
 * the same three on a touch screen, in the corner over the channels. it stays
 * with the hours while the page's top scrolls away, so they're always there
 */
@Composable
internal fun GuideTimeCorner(offsetHours: Int, onOffset: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(horizontal = 5.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val earlier = offsetHours > -GUIDE_REACH
        val later = offsetHours < GUIDE_REACH
        GuideCornerButton("‹", "Earlier", false, earlier, Modifier.weight(1f)) { onOffset((offsetHours - 2).coerceAtLeast(-GUIDE_REACH)) }
        GuideCornerButton("Now", "Now", offsetHours == 0, true, Modifier.weight(1.3f)) { onOffset(0) }
        GuideCornerButton("›", "Later", false, later, Modifier.weight(1f)) { onOffset((offsetHours + 2).coerceAtMost(GUIDE_REACH)) }
    }
}

@Composable
private fun GuideCornerButton(label: String, says: String, on: Boolean, may: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(CircleShape)
            .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (on) SoulSyncColors.Accent else SoulSyncColors.Line, CircleShape)
            .dpadFocusable(CircleShape)
            .clickableWhile(may) { onClick() }
            .semantics { contentDescription = says },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (may) Color.White else SoulSyncColors.TextSecondary,
            fontSize = if (label.length == 1) 15.sp else 11.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** the picked show on a low screen, in one line: the whole card took the grid's place */
@Composable
internal fun GuidePickedStrip(
    channel: EpgChannel,
    title: String,
    line: String,
    playLabel: String,
    onPlay: () -> Unit,
    onDetails: (() -> Unit)?,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .height(54.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(SoulSyncColors.CardRaised)
            .border(1.dp, SoulSyncColors.Accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(start = 9.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GuideChannelLogo(channel)
        Column(modifier = Modifier.weight(1f)) {
            Text(line, color = SoulSyncColors.AccentLight, fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, color = Color.White, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TvAwareButton(
            onClick = onPlay,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            modifier = Modifier.height(34.dp).dpadFocusable(CircleShape, onLightSurface = true),
        ) { Text(playLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        if (onDetails != null) {
            TvAwareOutlinedButton(
                onClick = onDetails,
                shape = CircleShape,
                border = BorderStroke(1.dp, SoulSyncColors.LineStrong),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.height(34.dp).dpadFocusable(CircleShape),
            ) { Text("Details", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        }
        IconButton(onClick = onClose, modifier = Modifier.size(40.dp).clip(CircleShape).dpadFocusable(CircleShape)) {
            Icon(Icons.Default.Close, contentDescription = "Close preview", tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

/** a channel's picture: a station's own logo, or posters of what it plays */
@Composable
internal fun GuideChannelLogo(channel: EpgChannel) {
    if (channel.kind == ChannelKind.LIVE_TV) {
        StationLogo(channel.stationLogos, channel.name)
    } else {
        ChannelMosaicLogo(urls = channel.mosaicArt, isMusic = channel.isMusic)
    }
}

/**
 * a live station's logo, whole: they're wide and see-through, a crop cut them
 * to bits. one without a logo that loads has its name in short, as on the web.
 * they all had the same film strip, which told nobody anything (app #68)
 */
@Composable
private fun StationLogo(logos: List<String>, name: String) {
    var gone by remember(logos) { mutableStateOf(logos.isEmpty()) }
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(SoulSyncColors.CardRaised)
            .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (gone) {
            val short = LiveTvMarks.stationText(name)
            Text(
                text = short,
                color = SoulSyncColors.TextSoft,
                // up to six letters, side by side
                fontSize = when (short.length) { in 0..3 -> 11.sp; 4 -> 9.5.sp; 5 -> 8.sp; else -> 7.sp },
                letterSpacing = 0.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
            )
        } else {
            SoulSyncArtwork(
                url = logos.first(),
                fallbackUrl = logos.getOrNull(1),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                behind = Color.Transparent,
                onAllFailed = { gone = true },
                modifier = Modifier.fillMaxSize().padding(3.dp),
            )
        }
    }
}
