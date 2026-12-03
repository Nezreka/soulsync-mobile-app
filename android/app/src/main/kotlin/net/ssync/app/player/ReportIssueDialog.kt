package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.TitleVersion

internal data class IssuePreset(
    val key: String,
    val label: String,
    val videoOnly: Boolean = false,
    // a whole show or season: nothing to play, so only these
    val forTitles: Boolean = false,
    // what the server files it under, when that isn't the key
    val category: String = key,
)

private val ISSUE_PRESETS = listOf(
    IssuePreset("playback", "Won't play / corrupted"),
    IssuePreset("audio", "Audio / sync issue"),
    IssuePreset("subtitles", "Subtitles missing / sync", videoOnly = true),
    IssuePreset("quality", "Poor quality"),
    IssuePreset("missing", "Missing episodes or seasons", forTitles = true, category = "other"),
    IssuePreset("metadata", "Wrong media / metadata", forTitles = true),
    IssuePreset("other", "Other", forTitles = true),
)

/** what a report from a title page's ⋯ is about */
data class ReportIssueTarget(
    val itemType: String,
    val itemId: String,
    val title: String,
    val subtitle: String = "",
    // a movie or episode: the sheet asks which copy when there's more than one
    val askCopy: Boolean = false,
)

internal object IssueReport {
    fun movie(id: Int, title: String, year: Int? = null) =
        ReportIssueTarget("movie", id.toString(), title, year?.toString().orEmpty(), askCopy = true)

    fun show(id: Int, title: String) = ReportIssueTarget("show", id.toString(), title)

    // a season is named by its show and number, the same as the web's
    fun season(showId: Int, showTitle: String, seasonNumber: Int) = ReportIssueTarget(
        "season",
        "$showId:$seasonNumber",
        "$showTitle · ${if (seasonNumber == 0) "Specials" else "Season $seasonNumber"}",
    )

    fun episode(id: Int, title: String, subtitle: String = "") =
        ReportIssueTarget("episode", id.toString(), title, subtitle, askCopy = true)

    private val VIDEO = setOf("movie", "episode", "youtube", "music_video", "commercial")
    private val TITLES = setOf("show", "season")

    fun presetsFor(itemType: String): List<IssuePreset> = when (itemType) {
        in TITLES -> ISSUE_PRESETS.filter { it.forTitles }
        in VIDEO -> ISSUE_PRESETS.filter { it.key != "missing" }
        else -> ISSUE_PRESETS.filter { it.key != "missing" && !it.videoOnly }
    }

    /** no pick: the copy play takes, the biggest file of the page's own row */
    fun mainCopy(versions: List<TitleVersion>, itemId: String): TitleVersion? =
        versions.filter { it.itemId.toString() == itemId }.maxByOrNull { it.sizeBytes ?: 0L }
            ?: versions.firstOrNull()

    /** the video side keeps its own list too (the web files both), in its words */
    fun videoCategory(presetKey: String): String = when (presetKey) {
        "playback" -> "playback_issue"
        "audio" -> "audio_issue"
        "subtitles" -> "subtitle_issue"
        "quality" -> "bad_quality"
        "missing" -> "missing_content"
        "metadata" -> "wrong_metadata"
        else -> "other"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportIssueDialog(
    api: PlayerApiClient,
    itemType: String,
    itemId: String,
    title: String,
    subtitle: String = "",
    positionSec: Int = 0,
    part: String? = null,
    askCopy: Boolean = false,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val presets = remember(itemType) { IssueReport.presetsFor(itemType) }
    var selectedCategory by remember(itemType) { mutableStateOf(presets.first().key) }
    var copies by remember(itemType, itemId) { mutableStateOf<List<TitleVersion>>(emptyList()) }
    var copy by remember(itemType, itemId) { mutableStateOf<TitleVersion?>(null) }
    if (askCopy && itemType in setOf("movie", "episode")) {
        LaunchedEffect(itemType, itemId) {
            copies = (api.fetchVersions(itemType, itemId) as? MusicApiResult.Success)?.data.orEmpty()
            copy = IssueReport.mainCopy(copies, itemId)
        }
    }
    var note by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        containerColor = Color(0xFF161822),
        titleContentColor = Color.White,
        textContentColor = Color(0xFFD0D6E4),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Report an issue", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = title,
                    fontSize = 13.sp,
                    color = SoulSyncColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            if (done) {
                Text(
                    text = "Issue submitted — thanks for flagging it!",
                    color = Color(0xFF8FF0B3),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "WHAT'S WRONG?",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = SoulSyncColors.TextSoft,
                        letterSpacing = 0.8.sp,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        presets.forEach { preset ->
                            val active = selectedCategory == preset.key
                            Text(
                                text = preset.label,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) Color.White else SoulSyncColors.TextSecondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (active) SoulSyncColors.Accent.copy(alpha = 0.28f)
                                        else Color.White.copy(alpha = 0.06f),
                                    )
                                    .border(
                                        1.dp,
                                        if (active) SoulSyncColors.Accent else Color.White.copy(alpha = 0.14f),
                                        RoundedCornerShape(999.dp),
                                    )
                                    .clickable(enabled = !submitting) { selectedCategory = preset.key }
                                    .dpadFocusable(RoundedCornerShape(999.dp))
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                    if (copies.size > 1) {
                        IssueCopyChips(copies, copy, enabled = !submitting) { copy = it }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Details (optional)", fontSize = 12.sp) },
                        placeholder = { Text("Timestamp, language, or what went wrong…", fontSize = 12.sp) },
                        singleLine = false,
                        maxLines = 3,
                        enabled = !submitting,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!errorMsg.isNullOrBlank()) {
                        Text(errorMsg!!, color = Color(0xFFFF7B7B), fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            if (!done) {
                TvAwareButton(
                    enabled = !submitting,
                    colors = ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Accent),
                    onClick = {
                        submitting = true
                        errorMsg = null
                        val picked = copy
                        val preset = presets.firstOrNull { it.key == selectedCategory }
                        scope.launch {
                            val res = api.reportIssue(
                                itemType = itemType,
                                itemId = picked?.itemId?.toString() ?: itemId,
                                title = title,
                                subtitle = subtitle,
                                category = preset?.category ?: "other",
                                note = note.trim(),
                                positionSec = positionSec.coerceAtLeast(0),
                                part = picked?.fileId?.toString() ?: part,
                            )
                            submitting = false
                            if (res is MusicApiResult.Success) {
                                mirrorToVideoIssues(api, scope, itemType, itemId, selectedCategory, title, note)
                                done = true
                                delay(900L)
                                onDismiss()
                            } else {
                                errorMsg = "Couldn't submit issue. Try again."
                            }
                        }
                    },
    modifier = Modifier.dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(999.dp)),
                ) {
                    Text(if (submitting) "Submitting…" else "Submit issue", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            if (!done) {
                TvAwareTextButton(enabled = !submitting, onClick = onDismiss, modifier = Modifier.dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(999.dp)),) {
                    Text("Cancel", color = SoulSyncColors.TextSecondary)
                }
            }
        },
    )
}

/** a title with more than one copy: which one the report is about */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IssueCopyChips(
    copies: List<TitleVersion>,
    picked: TitleVersion?,
    enabled: Boolean,
    onPick: (TitleVersion) -> Unit,
) {
    val heads = copies.map { versionHeadline(it) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "WHICH COPY?",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = SoulSyncColors.TextSoft,
            letterSpacing = 0.8.sp,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            copies.forEachIndexed { i, v ->
                // two copies that read the same: where they live and their size tell them apart
                val twin = heads.count { it == heads[i] } > 1
                val label = if (twin) "${heads[i]}  ·  ${versionDetail(v)}" else heads[i].ifBlank { versionDetail(v) }
                IssueChip(label, active = v == picked, enabled = enabled) { onPick(v) }
            }
        }
    }
}

@Composable
private fun IssueChip(label: String, active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        fontSize = 12.sp,
        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
        color = if (active) Color.White else SoulSyncColors.TextSecondary,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (active) SoulSyncColors.Accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.06f))
            .border(
                1.dp,
                if (active) SoulSyncColors.Accent else Color.White.copy(alpha = 0.14f),
                RoundedCornerShape(999.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .dpadFocusable(RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

/** the video side's issues list gets its copy, like the web does; a miss there changes nothing */
private fun mirrorToVideoIssues(
    api: PlayerApiClient,
    scope: kotlinx.coroutines.CoroutineScope,
    itemType: String,
    itemId: String,
    presetKey: String,
    title: String,
    note: String,
) {
    val id = itemId.toIntOrNull() ?: return
    if (itemType !in setOf("movie", "episode", "show")) return
    scope.launch {
        api.submitVideoIssue(
            entityType = itemType,
            entityId = id,
            category = IssueReport.videoCategory(presetKey),
            title = title,
            description = note.trim().ifBlank { null },
        )
    }
}
