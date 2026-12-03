package net.ssync.player

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * the social layer: reactions at moments, the heat on the seek bar,
 * reactions and replies on comments, and "send to". the server is the
 * judge of who may see what (server: core/player/social.py).
 */
@Serializable
data class SocialReaction(
    val id: String,
    val codepoint: String = "",
    val emoji: String = "",
    val label: String = "",
)

@Serializable
data class SocialPrefs(
    val see: String = "everyone",
    @SerialName("tell_sender") val tellSender: Boolean = true,
    /** the "rate it?" card after something finishes */
    @SerialName("rate_prompt") val ratePrompt: Boolean = true,
)

@Serializable
data class SocialHome(
    val reactions: List<SocialReaction> = emptyList(),
    val quick: List<String> = emptyList(),
    val attribution: String = "",
    val enabled: Boolean = false,
    val capped: Boolean = false,
    val prefs: SocialPrefs = SocialPrefs(),
    val unseen: Int = 0,
)

@Serializable
data class MomentReaction(
    val id: Int = 0,
    val at: Double = 0.0,
    val emoji: String = "",
    @SerialName("profile_id") val profileId: Int = 0,
    val name: String? = null,
    @SerialName("avatar_color") val avatarColor: String? = null,
    val mine: Boolean = false,
    val merged: Boolean = false,
)

@Serializable
data class MomentPeak(val at: Double = 0.0, val count: Int = 0, val emoji: String = "")

@Serializable
data class MomentActivity(val people: Int = 0, val reactions: Int = 0, val top: List<String> = emptyList())

@Serializable
data class Moments(
    val see: String = "everyone",
    val reactions: List<MomentReaction> = emptyList(),
    val heat: List<Double> = emptyList(),
    val peaks: List<MomentPeak> = emptyList(),
    val activity: MomentActivity = MomentActivity(),
    val line: String = "",
)

@Serializable
data class SocialPerson(
    val id: Int,
    val name: String? = null,
    @SerialName("avatar_color") val avatarColor: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("last_sent") val lastSent: Double? = null,
)

@Serializable
data class SharePerson(
    val name: String? = null,
    @SerialName("avatar_color") val avatarColor: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

@Serializable
data class Share(
    val id: Int,
    @SerialName("from_profile") val fromProfile: Int = 0,
    @SerialName("to_profile") val toProfile: Int = 0,
    @SerialName("item_type") val itemType: String = "",
    @SerialName("item_id") val itemId: String = "",
    @SerialName("parent_id") val parentId: String? = null,
    val title: String = "",
    val subtitle: String? = null,
    val artwork: String? = null,
    val at: Double? = null,
    val message: String = "",
    val emoji: String? = null,
    @SerialName("created_at") val createdAt: Double = 0.0,
    val seen: Boolean = false,
    val opened: Boolean = false,
    val finished: Boolean = false,
    @SerialName("reply_emoji") val replyEmoji: String? = null,
    val from: SharePerson = SharePerson(),
    val to: SharePerson = SharePerson(),
    val link: String? = null,
)

/** what is being sent: enough for the recipient's card and to play it */
data class ShareItem(
    val itemType: String,
    val itemId: String,
    val title: String,
    val subtitle: String? = null,
    val artwork: String? = null,
    val parentId: String? = null,
)

data class SendResult(val sent: Int, val to: List<String>, val skipped: List<String>)

@Serializable
internal data class MomentsEnvelope(
    val see: String = "everyone",
    val reactions: List<MomentReaction> = emptyList(),
    val heat: List<Double> = emptyList(),
    val peaks: List<MomentPeak> = emptyList(),
    val activity: MomentActivity = MomentActivity(),
    val line: String = "",
)

@Serializable
internal data class ReactionEnvelope(val reaction: MomentReaction = MomentReaction())

@Serializable
internal data class PeopleEnvelope(val people: List<SocialPerson> = emptyList())

@Serializable
internal data class SharesEnvelope(val shares: List<Share> = emptyList(), val unseen: Int = 0)

@Serializable
internal data class ShareEnvelope(val share: Share, val mine: Boolean = false)

@Serializable
internal data class SendEnvelope(
    val sent: Int = 0,
    val to: List<String?> = emptyList(),
    val skipped: List<String> = emptyList(),
)

@Serializable
internal data class NoteReactEnvelope(
    val reactions: Map<String, Int> = emptyMap(),
    @SerialName("my_reactions") val myReactions: List<String> = emptyList(),
)

@Serializable
internal data class SocialPrefsEnvelope(val prefs: SocialPrefs = SocialPrefs())

@Serializable
internal data class ErrorEnvelope(val message: String? = null, val error: String? = null)
