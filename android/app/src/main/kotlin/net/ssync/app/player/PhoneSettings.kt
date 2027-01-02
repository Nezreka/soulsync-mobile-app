package net.ssync.app.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.demo.DemoPlace

/** a phone's settings: a list to start from, and each of these a page of its own */
internal enum class PhoneSettings(val label: String, val about: String, val icon: ImageVector) {
    MUSIC("Music", "Crossfade, sound, quality, Now Playing", Icons.Default.MusicNote),
    VIDEO("Movies and TV", "Quality, skipping, what plays next", Icons.Default.Movie),
    LANGUAGES("Languages and subtitles", "What films start in, how subtitles look", Icons.Default.Subtitles),
    LIVETV("Live TV", "Old commercials between programs", Icons.Default.Tv),
    LOOK("Colors and home page", "Accent color, posters, what Home shows", Icons.Default.Palette),
    NOTIFICATIONS("Notifications", "What reaches you, and when", Icons.Default.Notifications),
    HEAR("Hear", "Name a song without opening the app", Icons.Default.Mic),
    SCREENSAVER("Screensaver", "When it starts, its scene and sound", Icons.Default.Bedtime),
    LINK("Link a device", "Let a TV in by the code on its screen", Icons.Default.AddLink),
    SHARING("Sharing", "What others see, reactions, ratings", Icons.Default.People),
    ISSUES("Reported problems", "Broken files, and what became of them", Icons.Default.Flag),
    SERVER("Server and sign-in", "Who the app opens as, unpairing", Icons.Default.Lock),
}

private val GROUPS = listOf(
    "Playing" to listOf(PhoneSettings.MUSIC, PhoneSettings.VIDEO, PhoneSettings.LANGUAGES, PhoneSettings.LIVETV),
    "This app" to listOf(PhoneSettings.LOOK, PhoneSettings.NOTIFICATIONS, PhoneSettings.HEAR, PhoneSettings.SCREENSAVER),
    "You and your server" to listOf(PhoneSettings.LINK, PhoneSettings.SHARING, PhoneSettings.ISSUES, PhoneSettings.SERVER),
)

/** the list, in its groups. [hears]: this phone can listen. the demo has no server to let anybody into */
internal fun phoneSettings(hears: Boolean, demo: Boolean): List<Pair<String, List<PhoneSettings>>> =
    GROUPS.map { (name, pages) -> name to pages.filter { (it != PhoneSettings.HEAR || hears) && (it != PhoneSettings.LINK || !demo) } }

/** a page with pages of its own: while one is open, the arrow in the app's top bar goes back to it, not out of it */
internal object PageInPage {
    var back by mutableStateOf<(() -> Unit)?>(null)
}

@Composable
internal fun PhoneSettingsScreen(desk: SettingsDesk, onCustomizeHome: () -> Unit, onUnpair: () -> Unit, start: PhoneSettings? = null) {
    var page by remember { mutableStateOf(start) }
    // the list stays where it was while one of its pages is open
    val list = rememberLazyListState()
    val back = {
        page = null
        desk.error = null
    }
    BackHandler(enabled = page != null, onBack = back)
    DisposableEffect(page != null) {
        PageInPage.back = back.takeIf { page != null }
        onDispose { PageInPage.back = null }
    }
    AnimatedContent(
        targetState = page,
        transitionSpec = {
            val way = if (targetState != null) 1 else -1
            (slideInHorizontally(tween(220)) { way * it / 6 } + fadeIn(tween(220))) togetherWith
                (slideOutHorizontally(tween(160)) { -way * it / 8 } + fadeOut(tween(120)))
        },
        label = "settings page",
        modifier = Modifier.fillMaxSize(),
    ) { open ->
        if (open == null) StartList(desk, list) { page = it }
        else OnePage(open, desk, onCustomizeHome, onUnpair)
    }
}

@Composable
private fun StartList(desk: SettingsDesk, state: LazyListState, onOpen: (PhoneSettings) -> Unit) {
    val hears = rememberHears()
    val demo = remember(desk) { DemoPlace.isDemo(desk.record) }
    Pages(state) {
        item(key = "head") {
            Column(Modifier.padding(start = 4.dp, bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Settings", color = Color.White, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { heading() })
                Text(
                    listOfNotNull(desk.record.profileName, if (demo) "The demo" else desk.record.serverName).filter(String::isNotBlank).joinToString("  ·  "),
                    color = SoulSyncColors.TextSoft, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        phoneSettings(hears, demo).forEach { (name, pages) ->
            item(key = name) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(name, color = SoulSyncColors.TextSoft, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() })
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.055f))) {
                        pages.forEachIndexed { i, p ->
                            if (i > 0) Box(Modifier.padding(start = 70.dp)) { SettingsDivider() }
                            PageRow(p) { onOpen(p) }
                        }
                    }
                }
            }
        }
        item(key = "version") { SmallPrint("SoulSync $APP_VERSION", Modifier.padding(horizontal = 4.dp)) }
    }
}

@Composable
private fun PageRow(page: PhoneSettings, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 72.dp).padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsTile(page.icon, 42, 12)
        Spacer(Modifier.width(14.dp))
        SettingWords(page.label, page.about, Modifier.weight(1f))
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(24.dp))
    }
}

/** its name stays on the screen while the page scrolls under it, the way back is in the bar above */
@Composable
private fun OnePage(page: PhoneSettings, desk: SettingsDesk, onCustomizeHome: () -> Unit, onUnpair: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 680.dp).fillMaxWidth().heightIn(min = 52.dp).padding(start = 20.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                page.label, color = Color.White, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            SavedMark(desk.savedNow)
        }
        desk.error?.let {
            Text(it, color = Color(0xFFFDA4AF), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp))
        }
        Pages(rememberLazyListState(), top = 6) { settingsOf(page, desk, onCustomizeHome, onUnpair) }
    }
}

@Composable
private fun SavedMark(on: Boolean) {
    AnimatedVisibility(visible = on, enter = fadeIn(), exit = fadeOut()) {
        Row(
            Modifier.padding(end = 10.dp).clip(CircleShape).background(SoulSyncColors.Accent.copy(alpha = 0.2f)).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(Icons.Default.Check, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(16.dp))
            Text("Saved", color = SoulSyncColors.AccentLight, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** a tablet's lines don't run the whole way across */
@Composable
private fun Pages(state: LazyListState, top: Int = 12, content: LazyListScope.() -> Unit) = Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
        Modifier.widthIn(max = 680.dp).fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top.dp, bottom = 56.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        content = content,
    )
}

private const val EVERYWHERE = "On all your screens"
private const val HERE = "Only on this device"

private fun LazyListScope.settingsOf(page: PhoneSettings, desk: SettingsDesk, onCustomizeHome: () -> Unit, onUnpair: () -> Unit) {
    fun card(title: String?, vararg under: String, content: @Composable () -> Unit) = item(key = "${page.name} $title") { PhoneSettingsCard(title, under.toList(), content) }
    when (page) {
        PhoneSettings.MUSIC -> {
            card("From song to song", HERE) {
                CrossfadeSetting(desk)
                SettingsDivider()
                AutoMixSetting(rememberPrefs().autoMix) { mode -> desk.device { it.copy(autoMix = mode) } }
                SettingsDivider()
                GaplessSetting(desk)
                SettingsDivider()
                PrefetchSetting(desk)
            }
            card("Sound", HERE) {
                SongSizeRows(rememberPrefs(), desk.profile.server.songKbps) { desk.device(it) }
                EqualizerSetting(desk)
            }
            // an older server knows none of these: no card with nothing in it
            if (hasMusicSettings(desk.profile)) card("Your music", EVERYWHERE) { MusicSettingRows(desk.profile, desk.loaded) { desk.save(it) } }
            card("Now Playing", HERE) {
                VisualsSetting(desk)
                SettingsDivider()
                PlayerBarSetting()
            }
        }
        PhoneSettings.VIDEO -> {
            card("While you watch", EVERYWHERE) {
                AutoplaySetting(desk)
                SettingsDivider()
                AskResumeSetting(desk)
                SkipSetting(desk)
                SettingsDivider()
                StillWatchingSetting(desk)
                FilmLevelSetting(desk)
            }
            card("Sound of films and shows", HERE) { FilmSoundSetting() }
            card("Picture", HERE) {
                VideoQualitySetting(desk)
                SettingsDivider()
                PictureShapeSetting(desk)
                SettingsDivider()
                BrightnessSetting(desk)
                SettingsDivider()
                TrailersSetting(desk)
            }
        }
        PhoneSettings.LANGUAGES -> {
            item(key = "languages") { LanguageSettingsCard(desk.profile, desk.loaded, null, desk::language) }
            item(key = "look") { SubtitleLookCard(desk) }
        }
        PhoneSettings.LIVETV -> item(key = "commercials") { CommercialsCard(desk) }
        PhoneSettings.LOOK -> {
            card("Colors", EVERYWHERE) {
                AccentSetting(desk)
                SettingsDivider()
                CanvasSetting(desk)
            }
            card("Home") { HomeLayoutSetting(onCustomizeHome) }
            item(key = "posters") { PosterLookCard(desk) }
            item(key = "weather") { WeatherCard() }
        }
        PhoneSettings.NOTIFICATIONS -> item(key = "notifications") { NotificationsSettingsSection(record = desk.record, api = desk.api, onSaved = desk::saved) }
        PhoneSettings.HEAR -> card(null) { HearOutsideRows() }
        PhoneSettings.SCREENSAVER -> card(null) { ScreensaverSettings() }
        PhoneSettings.LINK -> item(key = "link") {
            // only the keyboard: with the focus gone too, letting go of a real keyboard's Enter pressed Back
            val keyboard = LocalSoftwareKeyboardController.current
            LinkDevicePage(desk.api.linking) { keyboard?.hide() }
        }
        PhoneSettings.SHARING -> {
            card("Watching together", EVERYWHERE) { ShareActivitySetting(desk) }
            item(key = "social") { SocialSettingsCard(api = desk.api, onSaved = desk::saved) }
        }
        PhoneSettings.ISSUES -> item(key = "issues") { IssuesCard(desk) }
        PhoneSettings.SERVER -> {
            item(key = "sign in") { SignInSettingsCard(record = desk.record, api = desk.api, onSaved = desk::saved) }
            item(key = "server") { ServerCard(desk, onUnpair) }
        }
    }
}
