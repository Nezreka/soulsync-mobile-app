package net.ssync.player.social

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * the rules somebody agrees to before anything of theirs is shared, and what a
 * report can say (core/social/rules.py, core/social/reports.py)
 */

@Serializable
data class ReportReason(val id: String = "", val words: String = "")

/** all of it in the server's words, so a changed rule needs no new app */
@Serializable
data class SocialRules(
    val accepted: Boolean = false,
    val version: Int = 0,
    val title: String = "",
    val intro: String = "",
    val rules: List<String> = emptyList(),
    val outro: String = "",
    @SerialName("terms_url") val terms: String = "",
    val reasons: List<ReportReason> = emptyList(),
    @SerialName("note_max") val noteMost: Int = 500,
    @SerialName("messages_max") val messagesMost: Int = 10,
)

/** what's wrong with it, and a word more when they want to say one */
data class Complaint(val reason: String, val note: String = "")
