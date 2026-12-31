package net.ssync.app.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SOULSYNC_ACCENT_SWATCHES
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerSettings
import net.ssync.storage.PairedServerRecord
import kotlin.math.abs
import kotlin.math.roundToInt

private val ASK_AFTER_OPTIONS = listOf(0, 2, 3, 4, 5, 8)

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
    isTv: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        isTv && focused -> Color.White
        selected -> SoulSyncColors.Accent.copy(alpha = 0.28f)
        else -> Color.White.copy(alpha = 0.04f)
    }
    val fg = when {
        isTv && focused -> SoulSyncColors.Ink
        selected -> Color.White
        else -> SoulSyncColors.TextSoft
    }
    val subFg = when {
        isTv && focused -> Color(0xFF475569)
        else -> SoulSyncColors.TextSecondary
    }
    val borderColor = when {
        isTv && focused -> Color.White
        selected -> SoulSyncColors.AccentLight.copy(alpha = 0.72f)
        else -> Color.White.copy(alpha = 0.08f)
    }

    if (isTv) {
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
    } else {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(bg)
                .border(1.dp, borderColor, CircleShape)
                .dpadFocusable(CircleShape).clickable(onClick = onClick)
                .padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = if (selected) SoulSyncColors.AccentLight else SoulSyncColors.TextSoft,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = category.label,
                color = fg,
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    record: PairedServerRecord,
    api: PlayerApiClient,
    onCustomizeHome: () -> Unit,
    onUnpair: () -> Unit,
    onSettingsChanged: (PlayerSettings) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(context) {
        PlayerDevicePrefs.init(context)
    }

    val devicePrefs by PlayerDevicePrefs.state.collectAsState()
    var profileSettings by remember { mutableStateOf(PlayerSettings()) }
    var loadedProfile by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var showSavedBadge by remember { mutableStateOf(false) }
    var savedPulse by remember { mutableStateOf(0) }
    var confirmUnpair by remember { mutableStateOf(false) }

    LaunchedEffect(api) {
        when (val res = api.fetchSettings()) {
            is MusicApiResult.Success -> {
                profileSettings = res.data
                loadedProfile = true
            }
            else -> loadedProfile = true
        }
    }

    LaunchedEffect(savedPulse) {
        if (savedPulse > 0) {
            showSavedBadge = true
            delay(1800)
            showSavedBadge = false
        }
    }

    fun flashSaved() {
        savedPulse += 1
    }

    fun saveProfile(next: PlayerSettings) {
        profileSettings = next
        onSettingsChanged(next)
        saveError = null
        scope.launch {
            when (val res = api.saveSettings(next)) {
                is MusicApiResult.Success -> {
                    profileSettings = res.data
                    onSettingsChanged(res.data)
                    flashSaved()
                }
                else -> {
                    saveError = "Couldn't save that change. Try again in a moment."
                }
            }
        }
    }

    fun saveLanguage(key: String, value: String) {
        saveError = null
        scope.launch {
            val res = api.saveLanguage(key, value, profileSettings.server)
            if (res is MusicApiResult.Success) {
                profileSettings = res.data
                onSettingsChanged(res.data)
                flashSaved()
            } else {
                saveError = "Couldn't save that change. Try again in a moment."
            }
        }
    }

    fun updateDevice(transform: (DeviceDisplayPrefs) -> DeviceDisplayPrefs) {
        PlayerDevicePrefs.update(transform)
        flashSaved()
    }

    val isTv = net.ssync.pairing.ui.LocalIsTv.current
    val hears = rememberHears()
    val rail = remember { FocusRequester() }
    // the bell's list opens settings straight on Notifications
    var activeCategory by remember {
        mutableStateOf(if (NotificationsSettingsJump.take()) SettingsCategory.NOTIFICATIONS else SettingsCategory.PLAYBACK)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isTv) Modifier.background(
                Brush.radialGradient(
                    colors = listOf(SoulSyncColors.Accent.copy(alpha = 0.14f), SoulSyncColors.Ink),
                ),
            ) else Modifier),
    ) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (isTv) 78.dp else 0.dp),
    ) {
        if (isTv) {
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
                            text = record.profileName,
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
                    AnimatedVisibility(visible = showSavedBadge, enter = fadeIn(), exit = fadeOut()) {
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
                        isTv = true,
                        modifier = if (activeCategory == cat) Modifier.focusRequester(rail) else Modifier,
                        onClick = { activeCategory = cat },
                    )
                }
            }
        }

    CompositionLocalProvider(LocalSettingsRail provides rail.takeIf { isTv }) {
    LazyColumn(
        modifier = Modifier.weight(1f),
        // each page opens at its top, not where the one before was left
        state = key(activeCategory) { rememberLazyListState() },
        contentPadding = PaddingValues(
            start = if (isTv) 8.dp else 16.dp,
            end = if (isTv) 32.dp else 16.dp,
            // under the small player, it hid the end of the first card's head
            top = if (isTv && TvMiniPlayerState.shown) 76.dp else if (isTv) 24.dp else 16.dp,
            bottom = 48.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Mobile Header + Horizontal Category Pill Bar
        if (!isTv) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Player settings",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Profile preferences sync across screens. Display preferences stay on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SoulSyncColors.TextSecondary,
                        lineHeight = 18.sp,
                    )
                    Text(
                        text = "Version $APP_VERSION",
                        style = MaterialTheme.typography.bodySmall,
                        color = SoulSyncColors.TextSecondary,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                AnimatedVisibility(
                    visible = showSavedBadge,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(SoulSyncColors.Accent.copy(alpha = 0.16f))
                            .border(1.dp, SoulSyncColors.Accent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            tint = SoulSyncColors.AccentLight,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Saved",
                            color = SoulSyncColors.AccentLight,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SettingsCategory.entries.forEach { cat ->
                    CinemaSettingsCategoryPill(
                        category = cat,
                        selected = activeCategory == cat,
                        isTv = false,
                        onClick = { activeCategory = cat },
                    )
                }
            }
            }
        }
        }

        // 1b. Poster Cards (Synced across all screens)
        if (activeCategory == SettingsCategory.DISPLAY && !isTv) {
        item(key = "weather-here") {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val ask = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
            ) { granted ->
                WeatherHere.set(ctx, granted)
                if (!granted) {
                    android.widget.Toast.makeText(ctx, "SoulSync can't see this phone's location, so the sky stays home", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            SettingsCard(
                icon = Icons.Default.LocationOn,
                title = "Sidebar weather",
                scopeBadge = "THIS PHONE",
                subtitle = "The sky behind the server's name in the sidebar.",
            ) {
                SettingsToggleRow(
                    label = "Use this phone's location",
                    help = "Show the weather where you are, rounded to your town, instead of home. Nothing is saved on the server, and home stays the same everywhere else.",
                    checked = WeatherHere.on.value,
                    onCheckedChange = { on ->
                        if (on && !WeatherHere.allowed(ctx)) ask.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                        else WeatherHere.set(ctx, on)
                    },
                )
            }
        }
        }
        if (activeCategory == SettingsCategory.DISPLAY) {
        item {
            SettingsCard(
                icon = Icons.Default.Tv,
                title = "Poster cards",
                scopeBadge = "ALL SCREENS",
                subtitle = "Choose which badges and metadata appear on movie and TV cards.",
            ) {
                SettingsToggleRow(
                    label = "Show movie ratings",
                    help = "Display the star rating pill on movie poster cards.",
                    checked = profileSettings.showMovieRatings,
                    enabled = loadedProfile,
                    onCheckedChange = { saveProfile(profileSettings.copy(showMovieRatings = it)) },
                )
                SettingsDivider()
                SettingsToggleRow(
                    label = "Show episode count on TV shows",
                    help = "Display the episode count on TV show poster cards.",
                    checked = profileSettings.showTvEpisodeCount,
                    enabled = loadedProfile,
                    onCheckedChange = { saveProfile(profileSettings.copy(showTvEpisodeCount = it)) },
                )
                SettingsDivider()
                SettingsToggleRow(
                    label = "Show release year on cards",
                    help = "Display the release year beneath movie and TV posters.",
                    checked = profileSettings.showYearOnCards,
                    enabled = loadedProfile,
                    onCheckedChange = { saveProfile(profileSettings.copy(showYearOnCards = it)) },
                )
                SettingsDivider()
                SettingsToggleRow(
                    label = "Show badges on episode cards",
                    help = "Resolution, runtime and rating on episode cards. Off, a card shows only its number.",
                    checked = profileSettings.showEpisodeBadges,
                    enabled = loadedProfile,
                    onCheckedChange = { saveProfile(profileSettings.copy(showEpisodeBadges = it)) },
                )
                // a server that doesn't know the setting sends none: no switch for it
                if (profileSettings.showYoutubeTitles != null) {
                    SettingsDivider()
                    SettingsToggleRow(
                        label = "Show titles on YouTube cards",
                        help = "The channel and the video's title over the bottom of YouTube cards, where the picture alone doesn't say which video it is.",
                        checked = profileSettings.showYoutubeTitles != false,
                        enabled = loadedProfile,
                        onCheckedChange = { saveProfile(profileSettings.copy(showYoutubeTitles = it)) },
                    )
                }
            }
        }
        }

        // 1c. Retro Commercial Breaks (Server-wide shared broadcast setting — 1:1 Desktop parity)
        if (activeCategory == SettingsCategory.LIVETV) {
        item {
            var commConfig by remember { mutableStateOf<net.ssync.player.CommercialsConfig?>(null) }
            var commStatus by remember { mutableStateOf<net.ssync.player.CommercialsStatus?>(null) }
            var savingComm by remember { mutableStateOf(false) }
            var warmingComm by remember { mutableStateOf(false) }
            var clearingComm by remember { mutableStateOf(false) }
            var commNote by remember { mutableStateOf<String?>(null) }
            var isAdminUser by remember { mutableStateOf(false) }
            LaunchedEffect(api) {
                (api.fetchCommercialsConfig() as? MusicApiResult.Success)?.let {
                    commConfig = it.data
                    commStatus = it.data.status
                    isAdminUser = it.data.canEdit
                }
            }
            // the fetch runs on the server for a few minutes: follow it, so
            // the hint counts up and stops saying "fetching" when it's done
            LaunchedEffect(commStatus?.warming == true || warmingComm) {
                while (commStatus?.warming == true || warmingComm) {
                    delay(3000)
                    (api.fetchCommercialsStatus() as? MusicApiResult.Success)?.let {
                        commStatus = it.data
                        if (!it.data.warming) warmingComm = false
                    }
                }
            }
            fun updateServerComm(enabled: Boolean? = null, era: String? = null, mode: String? = null) {
                if (!isAdminUser || savingComm) return
                val before = commConfig
                // flips at once; a refusal puts it back and says so
                commConfig = before?.copy(
                    enabled = enabled ?: before.enabled,
                    era = era ?: before.era,
                    mode = mode ?: before.mode,
                )
                savingComm = true
                saveError = null
                scope.launch {
                    when (val res = api.saveCommercialsConfig(enabled = enabled, era = era, mode = mode)) {
                        is MusicApiResult.Success -> {
                            commConfig = res.data
                            commStatus = res.data.status
                            flashSaved()
                        }
                        else -> {
                            commConfig = before
                            saveError = "Couldn't save the commercial settings. Try again in a moment."
                        }
                    }
                    savingComm = false
                }
            }
            SettingsCard(
                icon = Icons.Default.Tv,
                title = "Retro commercial breaks",
                scopeBadge = "SERVER-WIDE",
                subtitle = "Shared broadcast commercial breaks built directly into the Live Guide clock so every viewer stays 100% in sync.",
            ) {
                val adminSuffix = if (isAdminUser) "" else " Managed by server admin."
                val statusHint = commNote ?: when {
                    commStatus?.warming == true || warmingComm -> {
                        val got = commStatus?.totalCount ?: 0
                        if (got > 0) "Fetching retro spots from Archive.org… $got ready so far."
                        else "Fetching retro spots from Archive.org. This takes a few minutes."
                    }
                    (commStatus?.totalCount ?: 0) > 0 ->
                        "${commStatus!!.totalCount} retro spots ready (${commStatus!!.cacheMb} / ${commStatus!!.maxCacheMb} MB cached).$adminSuffix"
                    else -> "Off by default. Auto-caches vintage 15–60s spots (max 500 MB).$adminSuffix"
                }
                SettingsToggleRow(
                    label = "Include retro commercials in Live Guide",
                    help = statusHint,
                    checked = commConfig?.enabled == true,
                    // not off while it saves: the remote would lose its place (the save itself waits its turn)
                    enabled = isAdminUser,
                    onCheckedChange = { enabled -> updateServerComm(enabled = enabled) },
                )
                if (commConfig?.enabled == true) {
                    SettingsDivider()
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Commercial era",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(
                            modifier = Modifier.choiceRow().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                "auto" to "Auto",
                                "70s" to "70s",
                                "80s" to "80s",
                                "90s" to "90s",
                                "2000s" to "2000s",
                                "kids" to "Kids",
                                "mix" to "Mix",
                            ).forEach { (key, label) ->
                                val active = (commConfig?.era ?: "auto") == key
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (active) SoulSyncColors.Accent else Color.White.copy(alpha = 0.08f))
                                        .dpadFocusable(RoundedCornerShape(999.dp))
                                        .clickable(enabled = isAdminUser) {
                                            updateServerComm(era = key)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) SoulSyncColors.OnAccent else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Break style",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "cable" to "Classic cable",
                                "short" to "Short (1–2 spots)",
                            ).forEach { (key, label) ->
                                val active = (commConfig?.mode ?: "cable") == key
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (active) SoulSyncColors.Accent else Color.White.copy(alpha = 0.08f))
                                        .dpadFocusable(RoundedCornerShape(999.dp))
                                        .clickable(enabled = isAdminUser) {
                                            updateServerComm(mode = key)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) SoulSyncColors.OnAccent else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        if (isAdminUser) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                androidx.compose.material3.OutlinedButton(
                                    onClick = {
                                        if (warmingComm) return@OutlinedButton
                                        warmingComm = true
                                        commNote = null
                                        scope.launch {
                                            when (val res = api.warmCommercials(commConfig?.era ?: "mix")) {
                                                is MusicApiResult.Success -> {
                                                    commStatus = res.data
                                                    if (res.data.started == false && !res.data.warming) {
                                                        commNote = "Your commercial space is full: ${res.data.totalCount} spots. Clear it to fetch a fresh set."
                                                    }
                                                }
                                                else -> commNote = "Couldn't reach the server. Try again in a moment."
                                            }
                                            warmingComm = false
                                        }
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, SoulSyncColors.LineStrong),
                                ) {
                                    Text(
                                        text = if (warmingComm || commStatus?.warming == true) "Fetching spots…" else "Fetch spots now",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                androidx.compose.material3.OutlinedButton(
                                    onClick = {
                                        if (clearingComm || (commStatus?.cachedCount ?: 0) == 0) return@OutlinedButton
                                        clearingComm = true
                                        scope.launch {
                                            (api.clearCommercialsCache() as? MusicApiResult.Success)?.let {
                                                commStatus = it.data
                                            }
                                            clearingComm = false
                                        }
                                    },
                                    enabled = !clearingComm && (commStatus?.cachedCount ?: 0) > 0,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, SoulSyncColors.LineStrong),
                                ) {
                                    Text(
                                        text = if (clearingComm) "Clearing…" else "Clear cache",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 1d. Reported Media Issues (Admin triage queue / Member's own reports — 1:1 Desktop parity)
        item {
            var issuesResp by remember { mutableStateOf<net.ssync.player.PlayerIssuesResponse?>(null) }
            var updatingIssueId by remember { mutableStateOf<Int?>(null) }
            LaunchedEffect(api) {
                (api.fetchIssues() as? MusicApiResult.Success)?.let { issuesResp = it.data }
            }
            fun setStatus(issueId: Int, status: String) {
                if (updatingIssueId != null) return
                updatingIssueId = issueId
                scope.launch {
                    (api.updateIssueStatus(issueId, status) as? MusicApiResult.Success)?.let {
                        (api.fetchIssues() as? MusicApiResult.Success)?.let { refreshed ->
                            issuesResp = refreshed.data
                        }
                        flashSaved()
                    }
                    updatingIssueId = null
                }
            }
            val openCount = issuesResp?.openCount ?: 0
            val badge = when {
                openCount > 0 -> "$openCount OPEN"
                issuesResp?.canManage == true -> "ADMIN QUEUE"
                else -> "MY REPORTS"
            }
            SettingsCard(
                icon = Icons.Default.Tv,
                title = "Reported media issues",
                scopeBadge = badge,
                subtitle = "Broken files, audio/sync issues, or bad metadata flagged from movies, episodes, YouTube, music, podcasts, and audiobooks.",
            ) {
                val list = issuesResp?.issues.orEmpty()
                if (list.isEmpty()) {
                    Text(
                        text = "No reported media issues yet. Tap the flag icon on any movie, episode, YouTube video, track, podcast, or audiobook to report a broken file.",
                        color = SoulSyncColors.TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                } else {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        list.take(20).forEach { iss ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.04f))
                                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = iss.title,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = iss.status.uppercase(),
                                        color = if (iss.status == "open") Color(0xFFFFD180) else Color(0xFF8FF0B3),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(
                                                if (iss.status == "open") Color(0x2EFFA500) else Color(0x282ECC71),
                                            )
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                                Text(
                                    text = "${iss.itemType.uppercase()} · ${iss.category}" +
                                        (if (iss.profileName.isNotBlank()) " · by ${iss.profileName}" else ""),
                                    color = SoulSyncColors.AccentLight,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                if (iss.note.isNotBlank()) {
                                    Text(
                                        text = iss.note,
                                        color = Color(0xFFD0D6E4),
                                        fontSize = 12.5.sp,
                                    )
                                }
                                if (iss.filePath.isNotBlank()) {
                                    Text(
                                        text = iss.filePath,
                                        color = SoulSyncColors.TextSoft,
                                        fontSize = 11.sp,
                                    )
                                }
                                if (issuesResp?.canManage == true && iss.status == "open") {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        androidx.compose.material3.OutlinedButton(
                                            enabled = updatingIssueId == null,
                                            onClick = { setStatus(iss.id, "resolved") },
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(1.dp, SoulSyncColors.LineStrong),
                                        ) {
                                            Text("Resolve", color = Color.White, fontSize = 12.sp)
                                        }
                                        androidx.compose.material3.OutlinedButton(
                                            enabled = updatingIssueId == null,
                                            onClick = { setStatus(iss.id, "dismissed") },
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(1.dp, SoulSyncColors.LineStrong),
                                        ) {
                                            Text("Dismiss", color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 1. Playback & Profile (Synced across all screens)
        }
        if (activeCategory == SettingsCategory.PLAYBACK) {
        item { SignInSettingsCard(record = record, api = api, onSaved = { flashSaved() }) }
        item {
            SettingsCard(
                icon = Icons.Default.PlayArrow,
                title = "Playback & profile",
                scopeBadge = "ALL SCREENS",
                subtitle = "Synced with your SoulSync profile.",
            ) {
                // Per-profile synced Accent Color picker (1:1 parity with Desktop & Manager)
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Accent color",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Personalize your profile's highlight color across all screens.",
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    FlowRow(
                        modifier = Modifier.choiceRow(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val activeAccent = profileSettings.accentColor.lowercase()
                        SOULSYNC_ACCENT_SWATCHES.forEach { swatch ->
                            val selected = activeAccent == swatch.id
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (selected) swatch.accent.copy(alpha = 0.22f)
                                        else Color.White.copy(alpha = 0.05f),
                                    )
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) swatch.light else SoulSyncColors.Line,
                                        shape = RoundedCornerShape(999.dp),
                                    )
                                    .dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                    .clickable(enabled = loadedProfile) {
                                        SoulSyncColors.applyAccent(swatch.id)
                                        saveProfile(profileSettings.copy(accentColor = swatch.id))
                                    }
                                    .padding(horizontal = 11.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(swatch.accent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = swatch.onAccent,
                                            modifier = Modifier.size(11.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = swatch.label,
                                    color = if (selected) Color.White else SoulSyncColors.TextSoft,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                    // the canvas, beside the accent: the manager's dark themes. only
                    // when the server knows the setting (3.7.2 and later)
                    if (profileSettings.canvasTheme != null) {
                        Text(
                            text = "Background",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        FlowRow(
                            modifier = Modifier.choiceRow(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val activeCanvas = (profileSettings.canvasTheme ?: "dark").lowercase()
                            net.ssync.pairing.theme.SOULSYNC_CANVASES.forEach { canvas ->
                                val selected = activeCanvas == canvas.id
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (selected) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.05f))
                                        .border(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) SoulSyncColors.AccentLight else SoulSyncColors.Line,
                                            shape = RoundedCornerShape(999.dp),
                                        )
                                        .dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                        .clickable(enabled = loadedProfile) {
                                            SoulSyncColors.applyCanvas(canvas.id)
                                            saveProfile(profileSettings.copy(canvasTheme = canvas.id))
                                        }
                                        .padding(horizontal = 11.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(canvas.panelSolid)
                                            .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(11.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = canvas.label,
                                        color = if (selected) Color.White else SoulSyncColors.TextSoft,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
                SettingsDivider()
                SettingsToggleRow(
                    label = "Share what I'm playing",
                    help = "Show your live session on Watching now so others can join you.",
                    checked = profileSettings.shareActivity,
                    enabled = loadedProfile,
                    onCheckedChange = { saveProfile(profileSettings.copy(shareActivity = it)) },
                )
                SettingsDivider()
                SettingsToggleRow(
                    label = "Autoplay next episode",
                    help = "Start the next episode, or the channel's next YouTube video, by itself when one finishes. Off, the up next card waits for a press.",
                    checked = profileSettings.autoplayNext,
                    enabled = loadedProfile,
                    onCheckedChange = { saveProfile(profileSettings.copy(autoplayNext = it)) },
                )
                SettingsDivider()
                // an older server doesn't have it (and would refuse it): no row
                if (profileSettings.askResume != null) {
                    SettingsToggleRow(
                        label = "Ask to resume or start over",
                        help = "Each time you start something you're partway through, pick Resume or Start over.",
                        checked = profileSettings.asksToResume,
                        enabled = loadedProfile,
                        onCheckedChange = { saveProfile(profileSettings.copy(askResume = it)) },
                    )
                    SettingsDivider()
                }
                MusicSettingRows(profileSettings, enabled = loadedProfile, onChange = { saveProfile(it) })
                // skip intro, recap and credits: a button, on its own, or never
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Intros, recaps and credits", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Ask shows a Skip button. Skip does it on its own after three seconds, with a way back. The first intro of a sitting always plays.",
                        color = SoulSyncColors.TextSecondary, fontSize = 13.sp,
                    )
                    listOf(
                        Triple("Intro", profileSettings.skipIntro) { v: String -> profileSettings.copy(skipIntro = v) },
                        Triple("Recap", profileSettings.skipRecap) { v: String -> profileSettings.copy(skipRecap = v) },
                        Triple("Credits", profileSettings.skipCredits) { v: String -> profileSettings.copy(skipCredits = v) },
                    ).forEach { (label, current, change) ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(label, color = SoulSyncColors.TextSoft, fontSize = 14.sp, modifier = Modifier.width(64.dp))
                            listOf("ask" to "Ask", "auto" to "Skip", "never" to "Never").forEach { (key, word) ->
                                MomentChoicePublic(word, current == key) { if (loadedProfile) saveProfile(change(key)) }
                            }
                        }
                    }
                }
                SettingsDivider()
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Still watching check",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Pause and ask after consecutive episodes with no activity.",
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    SegmentedPillRow(
                        options = ASK_AFTER_OPTIONS.map { n ->
                            n to if (n == 0) "Never" else "$n eps"
                        },
                        selected = profileSettings.stillWatchingAfter,
                        enabled = loadedProfile,
                        onSelect = { saveProfile(profileSettings.copy(stillWatchingAfter = it)) },
                    )
                }
                if (saveError != null) {
                    SettingsDivider()
                    Text(
                        text = saveError!!,
                        color = SoulSyncColors.Danger,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }

        // 2. Subtitles (This screen) with live cinema preview
        }
        if (activeCategory == SettingsCategory.SUBTITLES) {
        item(key = "languages") { LanguageSettingsCard(profileSettings, loadedProfile, saveError, ::saveLanguage) }
        item {
            SettingsCard(
                icon = Icons.Default.Subtitles,
                title = "Subtitles",
                scopeBadge = "THIS SCREEN",
                subtitle = "Preview updates live as you adjust.",
            ) {
                // Live cinema subtitle preview strip
                val previewSize = when (devicePrefs.subtitleSize) {
                    "small" -> 13.sp
                    "large" -> 19.sp
                    else -> 16.sp
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .height(104.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xFF141B2D).copy(alpha = devicePrefs.brightness.coerceAtLeast(0.35f)),
                                    Color(0xFF0A0D16).copy(alpha = devicePrefs.brightness.coerceAtLeast(0.35f)),
                                    Color(0xFF10211B).copy(alpha = devicePrefs.brightness.coerceAtLeast(0.35f)),
                                ),
                            ),
                        )
                        .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Text(
                        text = "The night is darkest just before the dawn.",
                        color = Color.White,
                        fontSize = previewSize,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (devicePrefs.subtitleBox) Color.Black.copy(alpha = 0.75f)
                                else Color.Transparent,
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Subtitle size",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    SegmentedPillRow(
                        options = PlayerDevicePrefs.SUBTITLE_SIZES,
                        selected = devicePrefs.subtitleSize,
                        onSelect = { size -> updateDevice { it.copy(subtitleSize = size) } },
                    )
                }
                SettingsDivider()
                SettingsToggleRow(
                    label = "Dark backing box",
                    help = "Improves contrast over bright scenes.",
                    checked = devicePrefs.subtitleBox,
                    onCheckedChange = { box -> updateDevice { it.copy(subtitleBox = box) } },
                )
            }
        }

        // 3. Video & Display (This screen)
        }
        if (activeCategory == SettingsCategory.PLAYBACK) {
        item {
            SettingsCard(
                icon = Icons.Default.Tv,
                title = "Video & display",
                scopeBadge = "THIS SCREEN",
                subtitle = "Tailored for this phone, tablet, or TV.",
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Video quality",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Lower plays smoother on slow connections. Original plays directly whenever possible.",
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    FlowRow(
                        modifier = Modifier.choiceRow(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PlayerDevicePrefs.QUALITIES.forEach { (key, info) ->
                            val selected = devicePrefs.videoQuality == key
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) SoulSyncColors.Accent.copy(alpha = 0.16f)
                                        else Color.White.copy(alpha = 0.035f),
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) SoulSyncColors.Accent.copy(alpha = 0.6f)
                                        else SoulSyncColors.Line,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .dpadFocusable(RoundedCornerShape(10.dp))
                                    .clickable { updateDevice { it.copy(videoQuality = key) } }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            ) {
                                Text(
                                    text = info.first,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = info.second,
                                    color = if (selected) SoulSyncColors.TextSoft else SoulSyncColors.TextSecondary,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }

                SettingsDivider()

                val activeFitDetail = PlayerDevicePrefs.FITS
                    .firstOrNull { it.first == devicePrefs.pictureFit }?.third.orEmpty()
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Picture shape",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (activeFitDetail.isNotBlank()) {
                            Text(
                                text = activeFitDetail,
                                color = SoulSyncColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                    }
                    SegmentedPillRow(
                        options = PlayerDevicePrefs.FITS.map { it.first to it.second },
                        selected = devicePrefs.pictureFit,
                        onSelect = { fit -> updateDevice { it.copy(pictureFit = fit) } },
                    )
                }

                SettingsDivider()

                val activeBrightness = PlayerDevicePrefs.BRIGHTNESS_STEPS
                    .minByOrNull { abs(it - devicePrefs.brightness) } ?: 1.0f
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Screen brightness",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Dims the video picture for watching in the dark.",
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    SegmentedPillRow(
                        options = PlayerDevicePrefs.BRIGHTNESS_STEPS.map { step ->
                            step to if (step >= 0.99f) "Full" else "${(step * 100).roundToInt()}%"
                        },
                        selected = activeBrightness,
                        onSelect = { b -> updateDevice { it.copy(brightness = b) } },
                    )
                }

                SettingsDivider()

                SettingsToggleRow(
                    label = "Background trailers",
                    help = "Automatically play muted trailers behind movie and show detail pages.",
                    checked = devicePrefs.backgroundTrailers,
                    onCheckedChange = { on -> updateDevice { it.copy(backgroundTrailers = on) } },
                )

                SettingsDivider()

                // the tv home's hero preview (TvHeroPreview.kt): the phone has no hero clip yet
                if (isTv) {
                    HomePreviewsSetting(
                        selected = devicePrefs.homePreviews,
                        onSelect = { v -> updateDevice { it.copy(homePreviews = v) } },
                    )
                    SettingsDivider()
                }

                // the server's screensaver (Soul City, Toybox '98...), started after a quiet while
                val saverContext = androidx.compose.ui.platform.LocalContext.current
                val saverIsTv = net.ssync.pairing.ui.LocalIsTv.current
                var saverMinutes by remember { mutableStateOf(Screensaver.idleMinutes(saverContext, saverIsTv)) }
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(text = "Screensaver", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "The server's animated scenes after a quiet while. Never over a video or a game; any key wakes the app.",
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    SegmentedPillRow(
                        options = Screensaver.IDLE_CHOICES.map { m -> m to if (m == 0) "Off" else "$m min" },
                        selected = saverMinutes,
                        onSelect = { m ->
                            saverMinutes = m
                            Screensaver.setIdleMinutes(saverContext, m)
                        },
                    )
                    // its scene and sound: on a tv any key closes the saver, so
                    // its own controls can't be reached from the remote
                    var saverAudio by remember { mutableStateOf(Screensaver.audio(saverContext)) }
                    var saverScene by remember { mutableStateOf(Screensaver.scene(saverContext)) }
                    var saverScenes by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
                    LaunchedEffect(Unit) { saverScenes = Screensaver.scenes() }
                    if (saverScenes.isNotEmpty()) {
                        SegmentedPillRow(
                            options = listOf<Pair<String?, String>>(null to "Any") + saverScenes.map { (id, name) -> id to name },
                            selected = net.ssync.app.player.city.SaverPath.offered(saverScene, saverScenes.map { it.first }),
                            onSelect = { id ->
                                saverScene = id
                                Screensaver.setScene(saverContext, id)
                            },
                        )
                    }
                    SettingsToggleRow(
                        label = "Screensaver sound",
                        help = "Each scene's own music while it plays.",
                        checked = saverAudio,
                        onCheckedChange = { on ->
                            saverAudio = on
                            Screensaver.setAudio(saverContext, on)
                        },
                    )
                    TvAwareTextButton(
                        onClick = { Screensaver.open = true },
                        modifier = Modifier.dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(999.dp)),
                    ) {
                        Text("Start it now", color = SoulSyncColors.AccentLight, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // 4. Music & Home (This screen)
        }
        if (activeCategory == SettingsCategory.DISPLAY) {
        item {
            SettingsCard(
                icon = Icons.Default.MusicNote,
                title = "Music & home",
                scopeBadge = "THIS SCREEN",
                subtitle = "Crossfade, AutoMix, music quality, lookahead pre-caching, visuals, and your home dashboard.",
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Crossfade",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Equal-power blend between songs on playlists, shuffles, and Artist Mixes.",
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    androidx.compose.foundation.lazy.LazyRow(modifier = Modifier.choiceRow(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(PlayerDevicePrefs.CROSSFADE_OPTIONS.size) { idx ->
                            val sec = PlayerDevicePrefs.CROSSFADE_OPTIONS[idx]
                            val selected = devicePrefs.crossfadeSeconds == sec
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (selected) SoulSyncColors.Accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.04f))
                                    .border(
                                        1.dp,
                                        if (selected) SoulSyncColors.Accent.copy(alpha = 0.6f) else SoulSyncColors.Line,
                                        RoundedCornerShape(999.dp),
                                    )
                                    .dpadFocusable(RoundedCornerShape(999.dp))
                                    .clickable { updateDevice { it.copy(crossfadeSeconds = sec) } }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = if (sec == 0) "Off" else "${sec}s",
                                    color = if (selected) Color.White else SoulSyncColors.TextSoft,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }

                SettingsDivider()

                AutoMixSetting(devicePrefs.autoMix) { mode -> updateDevice { it.copy(autoMix = mode) } }

                SettingsDivider()

                SongSizeRows(devicePrefs, profileSettings.server.songKbps) { updateDevice(it) }

                // the equalizer: presets or a curve of your own, on every song this device plays
                var eqOpen by remember { mutableStateOf(false) }
                val eqNow = net.ssync.app.player.eq.equalizerNow()
                Row(
                    modifier = Modifier
                        .choiceRow()
                        .fillMaxWidth()
                        .dpadFocusable(RoundedCornerShape(12.dp))
                        .clickable { eqOpen = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(text = "Volume and equalizer", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = eqNow.takeIf { it != "Off" }?.let { "$it is on" } ?: "The right sound for your headphones, presets like Bass boost and Late night, or a curve of your own. And the music's volume, 0 to 150%.",
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    Text(text = "\u203A", color = SoulSyncColors.TextSecondary, fontSize = 22.sp)
                }
                if (eqOpen) net.ssync.app.player.eq.EqualizerSheet(api, onDismiss = { eqOpen = false })

                SettingsDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Smart album gapless",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Automatically disable crossfade when consecutive tracks come from the same album.",
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = devicePrefs.smartAlbumGapless,
                        onCheckedChange = { on -> updateDevice { it.copy(smartAlbumGapless = on) } },
                    )
                }

                SettingsDivider()

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Pre-cache upcoming songs",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Caches up to the next 10 queued songs on disk for instant skips and seamless crossfades.",
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    androidx.compose.foundation.lazy.LazyRow(modifier = Modifier.choiceRow(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(PlayerDevicePrefs.PREFETCH_OPTIONS.size) { idx ->
                            val cnt = PlayerDevicePrefs.PREFETCH_OPTIONS[idx]
                            val selected = devicePrefs.prefetchCount == cnt
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (selected) SoulSyncColors.Accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.04f))
                                    .border(
                                        1.dp,
                                        if (selected) SoulSyncColors.Accent.copy(alpha = 0.6f) else SoulSyncColors.Line,
                                        RoundedCornerShape(999.dp),
                                    )
                                    .dpadFocusable(RoundedCornerShape(999.dp))
                                    .clickable { updateDevice { it.copy(prefetchCount = cnt) } }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = if (cnt == 0) "Off" else "Next $cnt",
                                    color = if (selected) Color.White else SoulSyncColors.TextSoft,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }

                SettingsDivider()

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Music visuals",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "What Now Playing shows: the cover, or a visualizer that moves with the music.",
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    FlowRow(
                        modifier = Modifier.choiceRow(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MusicVisual.CHOICES.forEach { (id, label) ->
                            val selected = devicePrefs.musicVisual == id
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (selected) SoulSyncColors.Accent.copy(alpha = 0.18f)
                                        else Color.White.copy(alpha = 0.04f),
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) SoulSyncColors.Accent.copy(alpha = 0.6f)
                                        else SoulSyncColors.Line,
                                        RoundedCornerShape(999.dp),
                                    )
                                    .dpadFocusable(RoundedCornerShape(999.dp))
                                    .clickable { updateDevice { MusicVisual.pick(it, id) } }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) Color.White else SoulSyncColors.TextSoft,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }

                SettingsDivider()

                // a tv's player has its own row
                if (!isTv) {
                    PlayerBarSetting()
                    SettingsDivider()
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Home dashboard layout",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Show, hide, reorder, and restyle your home rails.",
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Row(
                        modifier = Modifier
                            .choiceRow()
                            .clip(RoundedCornerShape(999.dp))
                            .background(SoulSyncColors.Accent.copy(alpha = 0.16f))
                            .border(1.dp, SoulSyncColors.Accent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            .dpadFocusable(RoundedCornerShape(999.dp))
                            .clickable(onClick = onCustomizeHome)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Default.Home,
                            contentDescription = null,
                            tint = SoulSyncColors.AccentLight,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Customize",
                            color = SoulSyncColors.AccentLight,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = SoulSyncColors.AccentLight,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        // 5. Connected Server & Device Security
        }
        if (activeCategory == SettingsCategory.NOTIFICATIONS) {
        item {
            NotificationsSettingsSection(record = record, api = api, onSaved = { flashSaved() })
        }
        if (!isTv && hears) item {
            SettingsCard(
                icon = Icons.Default.Mic,
                title = "Hear without opening the app",
                scopeBadge = "DEVICE",
                subtitle = "Ways to ask what song is playing. Hear listens only when you tap one of them.",
            ) { HearOutsideRows() }
        }
        item {
            SocialSettingsCard(api = api, onSaved = { flashSaved() })
        }
        }

        if (activeCategory == SettingsCategory.SERVER) {
        item {
            val demo = net.ssync.player.demo.DemoPlace.isDemo(record)
            SettingsCard(
                icon = Icons.Default.Lock,
                title = if (demo) "The demo" else "Connected server",
                scopeBadge = if (demo) "DEMO" else "CERT-PINNED",
                subtitle = if (demo) "It runs inside this app, with films and music anybody may play. Leave it to connect your own server."
                else "Direct HTTPS · zero cloud media relay.",
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ServerMetaRow("Server", record.serverName ?: "SoulSync")
                    ServerMetaRow("Profile", record.profileName)
                    if (!demo) ServerMetaRow("Fingerprint", record.formattedFingerprint, accent = true)
                    ServerMetaRow("App version", APP_VERSION)
                }
                SettingsDivider()
                Box(modifier = Modifier.padding(16.dp)) {
                    TvAwareButton(
                        onClick = { if (demo) onUnpair() else confirmUnpair = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SoulSyncColors.Danger.copy(alpha = 0.18f),
                            contentColor = Color(0xFFFCA5A5),
                        ),
                        border = BorderStroke(1.dp, SoulSyncColors.Danger.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .dpadFocusable(RoundedCornerShape(10.dp)),
                    ) {
                        Text(if (demo) "Leave the demo" else "Unpair This Device", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
    }
    }
    }

    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            containerColor = SoulSyncColors.Surface,
            title = { Text("Unpair this device?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This clears your pinned certificate and device token from Android Keystore. You'll need a new pairing code to reconnect.",
                    color = SoulSyncColors.TextSoft,
                )
            },
            confirmButton = {
                TvAwareTextButton(
                    onClick = {
                        confirmUnpair = false
                        onUnpair()
                    },
    modifier = Modifier.dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(999.dp)),
                ) {
                    Text("Unpair", color = SoulSyncColors.Danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TvAwareTextButton(onClick = { confirmUnpair = false }, modifier = Modifier.dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(999.dp)),) {
                    Text("Cancel", color = SoulSyncColors.TextSoft)
                }
            },
        )
    }
}

@Composable
internal fun SettingsCard(
    icon: ImageVector,
    title: String,
    scopeBadge: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.055f),
                        Color.White.copy(alpha = 0.02f),
                    ),
                ),
            )
            .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(16.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SoulSyncColors.Accent.copy(alpha = 0.14f))
                    .border(1.dp, SoulSyncColors.Accent.copy(alpha = 0.3f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = SoulSyncColors.AccentLight,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = scopeBadge,
                        color = SoulSyncColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, SoulSyncColors.Line, CircleShape)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = SoulSyncColors.TextSecondary,
                    fontSize = 12.sp,
                )
            }
        }
        HorizontalDivider(color = SoulSyncColors.Line)
        content()
    }
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
}

@Composable
internal fun SettingsToggleRow(
    label: String,
    help: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .choiceRow()
            .fillMaxWidth()
            .dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = help,
                color = SoulSyncColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = SoulSyncColors.Accent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                uncheckedBorderColor = Color.White.copy(alpha = 0.18f),
            ),
    modifier = Modifier.dpadFocusable(androidx.compose.foundation.shape.CircleShape),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> SegmentedPillRow(
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    FlowRow(
        modifier = Modifier
            .choiceRow()
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.3f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.Transparent)
                    .border(
                        1.dp,
                        if (on) SoulSyncColors.Accent.copy(alpha = 0.55f) else Color.Transparent,
                        RoundedCornerShape(7.dp),
                    )
                    .dpadFocusable(RoundedCornerShape(7.dp))
                    .clickable(enabled = enabled) { onSelect(value) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (on) Color.White else SoulSyncColors.TextSoft,
                    fontSize = 12.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun ServerMetaRow(label: String, value: String, accent: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
        Text(
            text = value,
            color = if (accent) SoulSyncColors.AccentLight else Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
