package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MusicApiResult

// the settings that are the whole server's: the live guide's old commercials, and what people reported

private val ERAS = listOf("auto" to "Auto", "70s" to "70s", "80s" to "80s", "90s" to "90s", "2000s" to "2000s", "kids" to "Kids", "mix" to "Mix")
private val BREAKS = listOf("cable" to "Classic cable", "short" to "Short (1–2 spots)")

/** old commercials between the programs of the live guide: the same break for everybody who watches */
@Composable
internal fun CommercialsCard(desk: SettingsDesk) {
    val api = desk.api
    val scope = desk.scope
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
        desk.error = null
        scope.launch {
            when (val res = api.saveCommercialsConfig(enabled = enabled, era = era, mode = mode)) {
                is MusicApiResult.Success -> {
                    commConfig = res.data
                    commStatus = res.data.status
                    desk.saved()
                }
                else -> {
                    commConfig = before
                    desk.error = "Couldn't save the commercial settings. Try again in a moment."
                }
            }
            savingComm = false
        }
    }
    SettingsCard(
        icon = Icons.Default.Tv,
        title = "Retro commercial breaks",
        scopeBadge = "SERVER-WIDE",
        subtitle = "Old commercials between the programs of the Live Guide, at the same moment for everybody watching.",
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
            SettingPick("Commercial era", null, ERAS, commConfig?.era ?: "auto", isAdminUser, pills = true) { updateServerComm(era = it) }
            SettingsDivider()
            SettingPick("Break style", null, BREAKS, commConfig?.mode ?: "cable", isAdminUser, pills = true) { updateServerComm(mode = it) }
            if (isAdminUser) {
                Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        modifier = Modifier.dpadFocusable(RoundedCornerShape(999.dp)),
                    ) {
                        Text(
                            text = if (warmingComm || commStatus?.warming == true) "Fetching spots…" else "Fetch spots now",
                            color = Color.White,
                            fontSize = smallPrint,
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
                        modifier = Modifier.dpadFocusable(RoundedCornerShape(999.dp)),
                    ) {
                        Text(
                            text = if (clearingComm) "Clearing…" else "Clear cache",
                            color = Color.White,
                            fontSize = smallPrint,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

/** what people flagged: an admin works through all of it, everybody else sees their own */
@Composable
internal fun IssuesCard(desk: SettingsDesk) {
    val api = desk.api
    val scope = desk.scope
    val tv = LocalIsTv.current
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
                desk.saved()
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
        // a tv only scrolls to what the remote can stand on
        val stop = Modifier.dpadFocusable(RoundedCornerShape(12.dp)).focusable()
        if (list.isEmpty()) {
            Text(
                text = "No reported media issues yet. Use the flag on any movie, episode, YouTube video, track, podcast or audiobook to report a broken file.",
                color = softInk,
                fontSize = if (tv) 13.sp else 15.sp,
                modifier = Modifier.fillMaxWidth().then(if (tv && issuesResp != null) stop else Modifier).padding(horizontal = 16.dp, vertical = 12.dp),
            )
        } else {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                list.take(20).forEach { iss ->
                    val works = issuesResp?.canManage == true && iss.status == "open"
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (tv && !works) stop else Modifier)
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
                                fontSize = if (tv) 14.sp else 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = iss.status.uppercase(),
                                color = if (iss.status == "open") Color(0xFFFFD180) else Color(0xFF8FF0B3),
                                fontSize = if (tv) 10.sp else 12.sp,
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
                            fontSize = if (tv) 11.5.sp else 13.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        if (iss.note.isNotBlank()) {
                            Text(
                                text = iss.note,
                                color = Color(0xFFD0D6E4),
                                fontSize = if (tv) 12.5.sp else 15.sp,
                            )
                        }
                        if (iss.filePath.isNotBlank()) {
                            Text(
                                text = iss.filePath,
                                color = SoulSyncColors.TextSoft,
                                fontSize = if (tv) 11.sp else 13.sp,
                            )
                        }
                        if (works) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                androidx.compose.material3.OutlinedButton(
                                    enabled = updatingIssueId == null,
                                    onClick = { setStatus(iss.id, "resolved") },
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, SoulSyncColors.LineStrong),
                                    modifier = Modifier.dpadFocusable(RoundedCornerShape(999.dp)),
                                ) {
                                    Text("Resolve", color = Color.White, fontSize = smallPrint)
                                }
                                androidx.compose.material3.OutlinedButton(
                                    enabled = updatingIssueId == null,
                                    onClick = { setStatus(iss.id, "dismissed") },
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, SoulSyncColors.LineStrong),
                                    modifier = Modifier.dpadFocusable(RoundedCornerShape(999.dp)),
                                ) {
                                    Text("Dismiss", color = SoulSyncColors.TextSecondary, fontSize = smallPrint)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
