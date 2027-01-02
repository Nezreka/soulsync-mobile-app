package net.ssync.app.player

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import net.ssync.pairing.theme.SOULSYNC_ACCENT_SWATCHES
import net.ssync.pairing.theme.SOULSYNC_CANVASES
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.demo.DemoPlace

// every setting on its own. the tv's six pages (SettingsScreen.kt) and the
// phone's (PhoneSettings.kt) put the same ones together, each in its own order

private val ASK_AFTER = listOf(0, 2, 3, 4, 5, 8)

// ── how it looks ──

/** the profile's highlight colour, the same one the web player and the manager have */
@Composable
internal fun AccentSetting(desk: SettingsDesk) {
    val now = desk.profile.accentColor.lowercase()
    val name = SOULSYNC_ACCENT_SWATCHES.firstOrNull { it.id == now }?.label
    val tv = LocalIsTv.current
    SettingBlock("Accent color", if (tv || name == null) "Buttons and highlights, on every screen of yours." else "$name, on every screen of yours.") {
        Swatches {
            SOULSYNC_ACCENT_SWATCHES.forEach { s ->
                Swatch(s.label, s.accent, s.light, s.onAccent, on = now == s.id, enabled = desk.loaded) {
                    SoulSyncColors.applyAccent(s.id)
                    desk.save(desk.profile.copy(accentColor = s.id))
                }
            }
        }
    }
}

/** the page behind it: the manager's dark themes. a server before 3.7.2 doesn't know it: nothing */
@Composable
internal fun CanvasSetting(desk: SettingsDesk) {
    val now = (desk.profile.canvasTheme ?: return).lowercase()
    SettingBlock("Background", SOULSYNC_CANVASES.firstOrNull { it.id == now }?.label.takeIf { !LocalIsTv.current }) {
        Swatches {
            SOULSYNC_CANVASES.forEach { c ->
                Swatch(c.label, c.panelSolid, SoulSyncColors.AccentLight, Color.White, on = now == c.id, enabled = desk.loaded) {
                    SoulSyncColors.applyCanvas(c.id)
                    desk.save(desk.profile.copy(canvasTheme = c.id))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Swatches(content: @Composable () -> Unit) {
    val gap = if (LocalIsTv.current) 10.dp else 12.dp
    FlowRow(Modifier.choiceRow(), horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) { content() }
}

/** a tv: a pill with its name. a phone: a round the size of a thumb, the chosen one's name stands above */
@Composable
private fun Swatch(name: String, color: Color, rim: Color, tick: Color, on: Boolean, enabled: Boolean, onPick: () -> Unit) {
    if (!LocalIsTv.current) {
        Box(
            Modifier.size(44.dp).clip(CircleShape)
                .border(if (on) 2.5.dp else 1.dp, if (on) Color.White else Color.White.copy(alpha = 0.18f), CircleShape)
                .padding(if (on) 5.dp else 1.dp)
                .clip(CircleShape).background(color)
                .semantics {
                    contentDescription = name
                    selected = on
                }
                .clickable(enabled = enabled, role = Role.RadioButton, onClick = onPick),
            contentAlignment = Alignment.Center,
        ) {
            if (on) Icon(Icons.Default.Check, contentDescription = null, tint = tick, modifier = Modifier.size(20.dp))
        }
        return
    }
    val round = RoundedCornerShape(999.dp)
    Row(
        Modifier.clip(round)
            .background(if (on) color.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f))
            .border(if (on) 1.5.dp else 1.dp, if (on) rim else SoulSyncColors.Line, round)
            .dpadFocusable(round)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onPick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            Modifier.size(16.dp).clip(CircleShape).background(color).border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (on) Icon(Icons.Default.Check, contentDescription = null, tint = tick, modifier = Modifier.size(11.dp))
        }
        Text(name, color = if (on) Color.White else SoulSyncColors.TextSoft, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
internal fun PosterLookCard(desk: SettingsDesk) {
    val now = desk.profile
    SettingsCard(Icons.Default.Tv, "Poster cards", "ALL SCREENS", "What stands on the cards of movies and shows.") {
        SettingsToggleRow("Show movie ratings", "The star rating on movie posters.", now.showMovieRatings, desk.loaded) {
            desk.save(now.copy(showMovieRatings = it))
        }
        SettingsDivider()
        SettingsToggleRow("Show episode count on TV shows", "How many episodes there are, on a show's poster.", now.showTvEpisodeCount, desk.loaded) {
            desk.save(now.copy(showTvEpisodeCount = it))
        }
        SettingsDivider()
        SettingsToggleRow("Show release year on cards", "The year it came out, under the poster.", now.showYearOnCards, desk.loaded) {
            desk.save(now.copy(showYearOnCards = it))
        }
        SettingsDivider()
        SettingsToggleRow("Show badges on episode cards", "Resolution, runtime and rating on episode cards. Off, a card shows only its number.", now.showEpisodeBadges, desk.loaded) {
            desk.save(now.copy(showEpisodeBadges = it))
        }
        // a server that doesn't know the setting sends none: no switch for it
        now.showYoutubeTitles?.let { on ->
            SettingsDivider()
            SettingsToggleRow(
                "Show titles on YouTube cards",
                "The channel and the video's title over the bottom of YouTube cards, where the picture alone doesn't say which video it is.",
                on, desk.loaded,
            ) { desk.save(now.copy(showYoutubeTitles = it)) }
        }
    }
}

/** the sky where the phone is. a phone's only: a tv never asks where it is */
@Composable
internal fun WeatherCard() {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        WeatherHere.set(context, granted)
        if (!granted) {
            android.widget.Toast.makeText(context, "SoulSync can't see this phone's location, so the sky stays home", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    SettingsCard(Icons.Default.LocationOn, "Sidebar weather", "THIS PHONE", "The sky behind the server's name in the sidebar.") {
        SettingsToggleRow(
            label = "Use this phone's location",
            help = "Show the weather where you are, rounded to your town, instead of home. Nothing is saved on the server, and home stays the same everywhere else.",
            checked = WeatherHere.on.value,
            onCheckedChange = { on ->
                if (on && !WeatherHere.allowed(context)) ask.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                else WeatherHere.set(context, on)
            },
        )
    }
}

@Composable
internal fun HomeLayoutSetting(onCustomize: () -> Unit) =
    SettingDoor("Home page layout", "Show, hide, reorder, and restyle your home rails.", "Customize", onClick = onCustomize)

// ── watching ──

@Composable
internal fun ShareActivitySetting(desk: SettingsDesk) =
    SettingsToggleRow("Share what I'm playing", "Show your live session on Watching now so others can join you.", desk.profile.shareActivity, desk.loaded) {
        desk.save(desk.profile.copy(shareActivity = it))
    }

@Composable
internal fun AutoplaySetting(desk: SettingsDesk) =
    SettingsToggleRow(
        "Autoplay next episode",
        "Start the next episode, or the channel's next YouTube video, by itself when one finishes. Off, the up next card waits for a press.",
        desk.profile.autoplayNext, desk.loaded,
    ) { desk.save(desk.profile.copy(autoplayNext = it)) }

/** an older server doesn't have it (and would refuse it): no row */
@Composable
internal fun AskResumeSetting(desk: SettingsDesk) {
    if (desk.profile.askResume == null) return
    SettingsToggleRow(
        "Ask to resume or start over", "Each time you start something you're partway through, pick Resume or Start over.",
        desk.profile.asksToResume, desk.loaded,
    ) { desk.save(desk.profile.copy(askResume = it)) }
    SettingsDivider()
}

/** intro, recap and credits: a button, on its own, or never */
@Composable
internal fun SkipSetting(desk: SettingsDesk) {
    val now = desk.profile
    val tv = LocalIsTv.current
    val ways = listOf("ask" to "Ask", "auto" to "Skip", "never" to "Never")
    SettingBlock(
        "Intros, recaps and credits",
        "Ask shows a Skip button. Skip does it on its own after three seconds, with a way back. The first intro of a sitting always plays.",
    ) {
        listOf(
            Triple("Intro", now.skipIntro) { v: String -> now.copy(skipIntro = v) },
            Triple("Recap", now.skipRecap) { v: String -> now.copy(skipRecap = v) },
            Triple("Credits", now.skipCredits) { v: String -> now.copy(skipCredits = v) },
        ).forEach { (label, current, change) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // as wide as the letters are big, or "Credits" breaks
                val wide = with(LocalDensity.current) { 74.sp.toDp() }
                Text(label, color = SoulSyncColors.TextSoft, fontSize = if (tv) 14.sp else 16.sp, maxLines = 1, modifier = Modifier.width(wide))
                if (tv) ways.forEach { (key, word) -> MomentChoicePublic(word, current == key) { if (desk.loaded) desk.save(change(key)) } }
                else SettingSides(ways, current, desk.loaded, Modifier.weight(1f)) { desk.save(change(it)) }
            }
        }
    }
}

@Composable
internal fun StillWatchingSetting(desk: SettingsDesk) =
    SettingPick(
        "Still watching check", "Pauses and asks once so many episodes ran without you doing anything.",
        ASK_AFTER.map { n -> n to if (n == 0) "Never" else if (LocalIsTv.current) "$n eps" else "After $n" },
        desk.profile.stillWatchingAfter, desk.loaded,
    ) { desk.save(desk.profile.copy(stillWatchingAfter = it)) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VideoQualitySetting(desk: SettingsDesk) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    val help = "Lower plays smoother on a slow connection. Original is the file as it is, when this device can play it."
    fun pick(key: String) = desk.device { it.copy(videoQuality = key) }
    if (!LocalIsTv.current) {
        val about = PlayerDevicePrefs.QUALITIES.associate { (key, info) -> key to info.second }
        SettingPick("Video quality", help, PlayerDevicePrefs.QUALITIES.map { (key, info) -> key to info.first }, prefs.videoQuality, about = about::get, onPick = ::pick)
        return
    }
    val shape = RoundedCornerShape(10.dp)
    SettingBlock("Video quality", help) {
        FlowRow(Modifier.choiceRow(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PlayerDevicePrefs.QUALITIES.forEach { (key, info) ->
                val on = prefs.videoQuality == key
                Column(
                    Modifier.clip(shape)
                        .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.035f))
                        .border(1.dp, if (on) SoulSyncColors.Accent.copy(alpha = 0.6f) else SoulSyncColors.Line, shape)
                        .dpadFocusable(shape)
                        .clickable { pick(key) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Text(info.first, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(info.second, color = if (on) SoulSyncColors.TextSoft else SoulSyncColors.TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
internal fun PictureShapeSetting(desk: SettingsDesk) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    SettingPick(
        "Picture shape", PlayerDevicePrefs.FITS.firstOrNull { it.first == prefs.pictureFit }?.third,
        PlayerDevicePrefs.FITS.map { it.first to it.second }, prefs.pictureFit,
    ) { fit -> desk.device { it.copy(pictureFit = fit) } }
}

@Composable
internal fun BrightnessSetting(desk: SettingsDesk) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    SettingPick(
        "Screen brightness", "Makes the picture darker for watching at night.",
        PlayerDevicePrefs.BRIGHTNESS_STEPS.map { step -> step to if (step >= 0.99f) "Full" else "${(step * 100).roundToInt()}%" },
        PlayerDevicePrefs.BRIGHTNESS_STEPS.minByOrNull { abs(it - prefs.brightness) } ?: 1.0f,
    ) { b -> desk.device { it.copy(brightness = b) } }
}

@Composable
internal fun TrailersSetting(desk: SettingsDesk) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    SettingsToggleRow("Background trailers", "A trailer without sound plays behind a movie's or show's page.", prefs.backgroundTrailers) { on ->
        desk.device { it.copy(backgroundTrailers = on) }
    }
}

/** how subtitles look here, with a line of a film to see it on */
@Composable
internal fun SubtitleLookCard(desk: SettingsDesk) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    val shape = RoundedCornerShape(12.dp)
    SettingsCard(Icons.Default.Subtitles, "Subtitles", "THIS SCREEN", "Preview updates live as you adjust.") {
        val lit = prefs.brightness.coerceAtLeast(0.35f)
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(104.dp).clip(shape)
                .background(Brush.linearGradient(listOf(Color(0xFF141B2D).copy(alpha = lit), Color(0xFF0A0D16).copy(alpha = lit), Color(0xFF10211B).copy(alpha = lit))))
                .border(1.dp, SoulSyncColors.Line, shape)
                .padding(12.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Text(
                "The night is darkest just before the dawn.",
                color = Color.White,
                fontSize = when (prefs.subtitleSize) {
                    "small" -> 13.sp
                    "large" -> 19.sp
                    else -> 16.sp
                },
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                    .background(if (prefs.subtitleBox) Color.Black.copy(alpha = 0.75f) else Color.Transparent)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        SettingPick("Subtitle size", null, PlayerDevicePrefs.SUBTITLE_SIZES, prefs.subtitleSize) { size -> desk.device { it.copy(subtitleSize = size) } }
        SettingsDivider()
        SettingsToggleRow("Dark backing box", "Easier to read over bright scenes.", prefs.subtitleBox) { box -> desk.device { it.copy(subtitleBox = box) } }
    }
}

/** the server's screensaver (Soul City, Toybox '98...), started after a quiet while */
@Composable
internal fun ScreensaverSettings() {
    val context = LocalContext.current
    val tv = LocalIsTv.current
    var minutes by remember { mutableStateOf(Screensaver.idleMinutes(context, tv)) }
    // its scene and sound are here: on a tv any key closes the saver, so its own
    // controls can't be reached from the remote
    var sound by remember { mutableStateOf(Screensaver.audio(context)) }
    var scene by remember { mutableStateOf(Screensaver.scene(context)) }
    var scenes by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(Unit) { scenes = Screensaver.scenes() }
    SettingPick(
        "Screensaver", "The server's animated scenes after a quiet while. Never over a video or a game; any key wakes the app.",
        Screensaver.IDLE_CHOICES.map { m -> m to if (m == 0) "Off" else "$m min" }, minutes,
    ) { m ->
        minutes = m
        Screensaver.setIdleMinutes(context, m)
    }
    if (scenes.isNotEmpty()) {
        SettingsDivider()
        SettingPick(
            "Scene", null,
            listOf<Pair<String?, String>>(null to "Any") + scenes.map { (id, name) -> id to name },
            net.ssync.app.player.city.SaverPath.offered(scene, scenes.map { it.first }),
        ) { id ->
            scene = id
            Screensaver.setScene(context, id)
        }
    }
    SettingsDivider()
    SettingsToggleRow("Screensaver sound", "Each scene's own music while it plays.", sound) { on ->
        sound = on
        Screensaver.setAudio(context, on)
    }
    TvAwareTextButton(
        onClick = { Screensaver.open = true },
        modifier = Modifier.padding(start = 6.dp, bottom = 8.dp).dpadFocusable(RoundedCornerShape(999.dp)),
    ) {
        Text("Start it now", color = SoulSyncColors.AccentLight, fontSize = if (tv) 14.sp else 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ── music ──

@Composable
internal fun CrossfadeSetting(desk: SettingsDesk) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    SettingPick(
        "Crossfade", "One song runs into the next on playlists, shuffles and artist mixes.",
        PlayerDevicePrefs.CROSSFADE_OPTIONS.map { s -> s to if (s == 0) "Off" else if (LocalIsTv.current) "${s}s" else "$s seconds" }, prefs.crossfadeSeconds, pills = true,
    ) { s -> desk.device { it.copy(crossfadeSeconds = s) } }
}

@Composable
internal fun GaplessSetting(desk: SettingsDesk) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    SettingsToggleRow("Smart album gapless", "No crossfade between two songs of the same album.", prefs.smartAlbumGapless) { on ->
        desk.device { it.copy(smartAlbumGapless = on) }
    }
}

/** presets or a curve of your own, on every song this device plays */
@Composable
internal fun EqualizerSetting(desk: SettingsDesk) {
    var open by remember { mutableStateOf(false) }
    SettingDoor(
        "Volume and equalizer",
        "The right sound for your headphones, presets like Bass boost and Late night, or a curve of your own.",
        net.ssync.app.player.eq.equalizerNow(),
    ) { open = true }
    if (open) net.ssync.app.player.eq.EqualizerSheet(desk.api, onDismiss = { open = false })
}

@Composable
internal fun PrefetchSetting(desk: SettingsDesk) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    SettingPick(
        "Pre-cache upcoming songs", "The next songs are loaded ahead, so a skip starts at once.",
        PlayerDevicePrefs.PREFETCH_OPTIONS.map { n -> n to if (n == 0) "Off" else "Next $n" }, prefs.prefetchCount, pills = true,
    ) { n -> desk.device { it.copy(prefetchCount = n) } }
}

@Composable
internal fun VisualsSetting(desk: SettingsDesk) {
    val prefs by PlayerDevicePrefs.state.collectAsState()
    SettingPick(
        "Music visuals", "What Now Playing shows: the cover, or a visualizer that moves with the music.",
        MusicVisual.CHOICES, prefs.musicVisual, pills = true,
    ) { id -> desk.device { MusicVisual.pick(it, id) } }
}

// ── the server ──

@Composable
internal fun ServerCard(desk: SettingsDesk, onUnpair: () -> Unit) {
    val record = desk.record
    val demo = DemoPlace.isDemo(record)
    var asking by remember { mutableStateOf(false) }
    val round = RoundedCornerShape(if (LocalIsTv.current) 10.dp else 999.dp)
    SettingsCard(
        icon = Icons.Default.Lock,
        title = if (demo) "The demo" else "Connected server",
        scopeBadge = if (demo) "DEMO" else if (LocalIsTv.current) "CERT-PINNED" else "",
        subtitle = if (demo) "It runs inside this app, with films and music anybody may play. Leave it to connect your own server."
        else "Direct HTTPS · zero cloud media relay.",
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(if (LocalIsTv.current) 8.dp else 12.dp)) {
            ServerMetaRow("Server", record.serverName ?: "SoulSync")
            ServerMetaRow("Profile", record.profileName)
            if (!demo) ServerMetaRow("Fingerprint", record.formattedFingerprint, accent = true)
            ServerMetaRow("App version", APP_VERSION)
        }
        SettingsDivider()
        Box(Modifier.padding(16.dp)) {
            TvAwareButton(
                onClick = { if (demo) onUnpair() else asking = true },
                colors = ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Danger.copy(alpha = 0.18f), contentColor = Color(0xFFFCA5A5)),
                border = BorderStroke(1.dp, SoulSyncColors.Danger.copy(alpha = 0.45f)),
                shape = round,
                modifier = Modifier.fillMaxWidth().height(if (LocalIsTv.current) 46.dp else 50.dp).dpadFocusable(round),
            ) {
                Text(if (demo) "Leave the demo" else "Unpair This Device", fontSize = if (LocalIsTv.current) 14.sp else 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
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
                    asking = false
                    onUnpair()
                },
                modifier = Modifier.dpadFocusable(RoundedCornerShape(999.dp)),
            ) { Text("Unpair", color = SoulSyncColors.Danger, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TvAwareTextButton(onClick = { asking = false }, modifier = Modifier.dpadFocusable(RoundedCornerShape(999.dp))) {
                Text("Cancel", color = SoulSyncColors.TextSoft)
            }
        },
    )
}

@Composable
private fun ServerMetaRow(label: String, value: String, accent: Boolean = false) {
    val size = if (LocalIsTv.current) 13.sp else 16.sp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = softInk, fontSize = size)
        Text(
            value,
            color = if (accent) SoulSyncColors.AccentLight else Color.White,
            fontSize = size,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}
