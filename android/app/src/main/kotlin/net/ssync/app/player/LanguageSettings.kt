package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.LanguageChoice
import net.ssync.player.MyLanguages
import net.ssync.player.PlayerSettings
import net.ssync.player.SubtitleLanguages

private class SubtitlesWhen(val key: String, val label: String, val help: String)

private val WHEN = listOf(
    SubtitlesWhen("auto", "Automatic", "On when it's spoken in another language than yours. In your own language only the lines somebody says in a foreign one."),
    SubtitlesWhen("always", "Always", "On for everything that has them in your language."),
    SubtitlesWhen("off", "Off", "Never on by themselves. You can still turn them on."),
)

/** the languages films and shows start in. nothing on an older server, which can't do it */
@Composable
internal fun LanguageSettingsCard(settings: PlayerSettings, enabled: Boolean, error: String?, onSave: (key: String, value: String) -> Unit) {
    val spoken = settings.audioLanguage ?: return
    val read = settings.subtitleLanguage ?: return
    val shown = WHEN.firstOrNull { it.key == settings.subtitles } ?: WHEN.first()
    var choosing by remember { mutableStateOf<String?>(null) }
    val languages = settings.server.languages
    SettingsCard(
        icon = Icons.Default.Translate,
        title = "Languages",
        scopeBadge = "ALL SCREENS",
        subtitle = "What films and shows start with.",
    ) {
        LanguageRow("Audio language", "When the film has it. Pick another track while you watch, and that film or show keeps yours.", nameOf(spoken, languages), enabled) {
            choosing = AUDIO
        }
        SettingsDivider()
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Subtitles", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(shown.help, color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
            SegmentedPillRow(
                options = WHEN.map { it.key to it.label },
                selected = shown.key,
                enabled = enabled,
                onSelect = { onSave("subtitles", it) },
            )
        }
        SettingsDivider()
        LanguageRow("Subtitle language", "The language you read them in.", nameOf(read, languages), enabled) { choosing = SUBTITLES }
        if (error != null) {
            Text(error, color = SoulSyncColors.Danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
    choosing?.let { key ->
        LanguageList(
            title = if (key == AUDIO) "Audio language" else "Subtitle language",
            languages = if (key == AUDIO) listOf(LanguageChoice(MyLanguages.AS_THE_FILE, AS_IT_IS)) + languages else languages,
            chosen = if (key == AUDIO) spoken else read,
            onPick = {
                choosing = null
                onSave(key, it)
            },
            onDismiss = { choosing = null },
        )
    }
}

private const val AUDIO = "audio_language"
private const val SUBTITLES = "subtitle_language"
private const val AS_IT_IS = "As the file has it"

private fun nameOf(code: String, languages: List<LanguageChoice>): String = when (code) {
    MyLanguages.AS_THE_FILE -> AS_IT_IS
    else -> languages.firstOrNull { it.code == code }?.name ?: SubtitleLanguages.name(code)
}

@Composable
private fun LanguageRow(label: String, help: String, value: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .dpadFocusable(shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(help, color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
        }
        Text(value, color = SoulSyncColors.AccentLight, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = SoulSyncColors.TextSecondary)
    }
}

@Composable
private fun LanguageList(title: String, languages: List<LanguageChoice>, chosen: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val isTv = LocalIsTv.current
    AdaptiveTvSheet(onDismissRequest = onDismiss, containerColor = SoulSyncColors.Surface, contentColor = Color.White) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().then(if (isTv) Modifier else Modifier.heightIn(max = 620.dp)),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "title") { Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            // the one it is now first, so it doesn't have to be looked for
            val sorted = languages.sortedBy { if (it.code == chosen) 0 else 1 }
            items(sorted, key = { it.code }) { l -> TrackOptionRow(l.name, l.code == chosen) { onPick(l.code) } }
        }
    }
}
