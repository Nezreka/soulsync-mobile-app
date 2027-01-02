package net.ssync.app.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerSettings
import net.ssync.storage.PairedServerRecord

internal enum class SettingsCategory(
    val label: String,
    val subtitle: String,
    val icon: ImageVector,
) {
    PLAYBACK("Playback & Profile", "Colors, autoplay, video quality", Icons.Default.PlayArrow),
    DISPLAY("Music & Home", "Audio, visualizers, home page", Icons.Default.MusicNote),
    SUBTITLES("Languages & Subtitles", "Your language, size, style", Icons.Default.Subtitles),
    LIVETV("Live TV & Issues", "Commercials, issue reports", Icons.Default.Tv),
    NOTIFICATIONS("Notifications", "What reaches you, quiet hours", Icons.Default.Notifications),
    SERVER("Server & Device", "Pairing and security", Icons.Default.Lock),
}

@Composable
private fun CinemaSettingsCategoryPill(
    category: SettingsCategory,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> Color.White
        selected -> SoulSyncColors.Accent.copy(alpha = 0.28f)
        else -> Color.White.copy(alpha = 0.04f)
    }
    val fg = when {
        focused -> SoulSyncColors.Ink
        selected -> Color.White
        else -> SoulSyncColors.TextSoft
    }
    val subFg = when {
        focused -> Color(0xFF475569)
        else -> SoulSyncColors.TextSecondary
    }
    val borderColor = when {
        focused -> Color.White
        selected -> SoulSyncColors.AccentLight.copy(alpha = 0.72f)
        else -> Color.White.copy(alpha = 0.08f)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    if (focused) SoulSyncColors.Ink.copy(alpha = 0.10f)
                    else if (selected) SoulSyncColors.Accent.copy(alpha = 0.35f)
                    else Color.White.copy(alpha = 0.07f),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = if (focused) SoulSyncColors.Ink else if (selected) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.78f),
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = category.label,
                color = fg,
                fontSize = 14.sp,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = category.subtitle,
                color = subFg,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

/** Settings. a tv has its pages beside a rail, a phone a list and a page each ([PhoneSettingsScreen]) */
@Composable
fun SettingsScreen(
    record: PairedServerRecord,
    api: PlayerApiClient,
    onCustomizeHome: () -> Unit,
    onUnpair: () -> Unit,
    onSettingsChanged: (PlayerSettings) -> Unit = {},
) {
    val desk = rememberSettingsDesk(record, api, onSettingsChanged)
    // the bell's list opens settings straight on Notifications
    val toBell = remember { NotificationsSettingsJump.take() }
    if (LocalIsTv.current) TvSettings(desk, onCustomizeHome, onUnpair, if (toBell) SettingsCategory.NOTIFICATIONS else SettingsCategory.PLAYBACK)
    else PhoneSettingsScreen(desk, onCustomizeHome, onUnpair, PhoneSettings.NOTIFICATIONS.takeIf { toBell })
}

@Composable
private fun TvSettings(desk: SettingsDesk, onCustomizeHome: () -> Unit, onUnpair: () -> Unit, start: SettingsCategory) {
    val rail = remember { FocusRequester() }
    var activeCategory by remember { mutableStateOf(start) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.radialGradient(colors = listOf(SoulSyncColors.Accent.copy(alpha = 0.14f), SoulSyncColors.Ink)))
            .padding(start = 78.dp),
    ) {
        // Left Category Rail on TV (Apple TV+ / PS5 style). it scrolls: six
        // pills and the header are taller than a tv's 540 dp, and a column that
        // can't scroll squeezed the last one (Server & Device) into a slim
        // pill with no words. now each keeps its height and focus scrolls to it
        Column(
            modifier = Modifier
                .width(248.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(top = 24.dp, bottom = 24.dp, end = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            ) {
                Column {
                    Text(
                        text = "Settings",
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                    )
                    Text(
                        text = desk.record.profileName,
                        color = SoulSyncColors.AccentLight,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Version $APP_VERSION",
                        color = SoulSyncColors.TextSecondary,
                        fontSize = 11.5.sp,
                    )
                }
                AnimatedVisibility(visible = desk.savedNow, enter = fadeIn(), exit = fadeOut()) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(SoulSyncColors.Accent.copy(alpha = 0.22f))
                            .border(1.dp, SoulSyncColors.AccentLight.copy(alpha = 0.55f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(13.dp))
                        Text("Saved", color = SoulSyncColors.AccentLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            SettingsCategory.entries.forEach { cat ->
                CinemaSettingsCategoryPill(
                    category = cat,
                    selected = activeCategory == cat,
                    modifier = if (activeCategory == cat) Modifier.focusRequester(rail) else Modifier,
                    onClick = { activeCategory = cat },
                )
            }
        }
        CompositionLocalProvider(LocalSettingsRail provides rail) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                // each page opens at its top, not where the one before was left
                state = key(activeCategory) { rememberLazyListState() },
                contentPadding = PaddingValues(
                    start = 8.dp,
                    end = 32.dp,
                    // under the small player, it hid the end of the first card's head
                    top = if (TvMiniPlayerState.shown) 76.dp else 24.dp,
                    bottom = 48.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                settingsOf(activeCategory, desk, onCustomizeHome, onUnpair)
                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

private fun LazyListScope.settingsOf(page: SettingsCategory, desk: SettingsDesk, onCustomizeHome: () -> Unit, onUnpair: () -> Unit) = when (page) {
    SettingsCategory.PLAYBACK -> {
        item { SignInSettingsCard(record = desk.record, api = desk.api, onSaved = desk::saved) }
        item { PlaybackCard(desk) }
        item { VideoCard(desk) }
    }
    SettingsCategory.DISPLAY -> {
        item { PosterLookCard(desk) }
        item { MusicCard(desk, onCustomizeHome) }
    }
    SettingsCategory.SUBTITLES -> {
        item(key = "languages") { LanguageSettingsCard(desk.profile, desk.loaded, desk.error, desk::language) }
        item { SubtitleLookCard(desk) }
    }
    SettingsCategory.LIVETV -> {
        // one item: the reports are asked for while the page opens. on their own they were empty
        // when the remote came down to them, so nothing took the focus and nobody got there
        item { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { CommercialsCard(desk); IssuesCard(desk) } }
    }
    SettingsCategory.NOTIFICATIONS -> {
        item { NotificationsSettingsSection(record = desk.record, api = desk.api, onSaved = desk::saved) }
        item { SocialSettingsCard(api = desk.api, onSaved = desk::saved) }
    }
    SettingsCategory.SERVER -> item { ServerCard(desk, onUnpair) }
}

@Composable
private fun PlaybackCard(desk: SettingsDesk) = SettingsCard(Icons.Default.PlayArrow, "Playback & profile", "ALL SCREENS", "Synced with your SoulSync profile.") {
    AccentSetting(desk)
    CanvasSetting(desk)
    SettingsDivider()
    ShareActivitySetting(desk)
    SettingsDivider()
    AutoplaySetting(desk)
    SettingsDivider()
    AskResumeSetting(desk)
    MusicSettingRows(desk.profile, enabled = desk.loaded, onChange = desk::save)
    SkipSetting(desk)
    SettingsDivider()
    StillWatchingSetting(desk)
    FilmLevelSetting(desk)
    desk.error?.let {
        SettingsDivider()
        Text(it, color = SoulSyncColors.Danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
    }
}

@Composable
private fun VideoCard(desk: SettingsDesk) = SettingsCard(Icons.Default.Tv, "Video & display", "THIS SCREEN", "Tailored for this phone, tablet, or TV.") {
    VideoQualitySetting(desk)
    SettingsDivider()
    PictureShapeSetting(desk)
    SettingsDivider()
    BrightnessSetting(desk)
    SettingsDivider()
    FilmSoundSetting()
    SettingsDivider()
    TrailersSetting(desk)
    SettingsDivider()
    // the home's hero preview (TvHeroPreview.kt): the phone has no hero clip yet
    HomePreviewsSetting(rememberPrefs().homePreviews) { v -> desk.device { it.copy(homePreviews = v) } }
    SettingsDivider()
    ScreensaverSettings()
}

@Composable
private fun MusicCard(desk: SettingsDesk, onCustomizeHome: () -> Unit) = SettingsCard(
    Icons.Default.MusicNote, "Music & home", "THIS SCREEN", "Crossfade, AutoMix, music quality, visuals, and your home page.",
) {
    CrossfadeSetting(desk)
    SettingsDivider()
    AutoMixSetting(rememberPrefs().autoMix) { mode -> desk.device { it.copy(autoMix = mode) } }
    SettingsDivider()
    SongSizeRows(rememberPrefs(), desk.profile.server.songKbps) { desk.device(it) }
    EqualizerSetting(desk)
    SettingsDivider()
    GaplessSetting(desk)
    SettingsDivider()
    PrefetchSetting(desk)
    SettingsDivider()
    VisualsSetting(desk)
    SettingsDivider()
    HomeLayoutSetting(onCustomizeHome)
}
