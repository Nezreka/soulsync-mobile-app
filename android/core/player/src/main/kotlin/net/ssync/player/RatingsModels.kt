package net.ssync.player

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * ratings and reviews (api/player_reviews.py on the server). your rating is
 * half stars, 0.5 to 5. songs and albums share theirs with the music apps
 * (the subsonic stars). a review is your rating plus what you thought; its
 * reactions and replies are the comments' own.
 */

/** the kinds the server rates */
val RATE_KINDS: Set<String> = setOf(
    "movie", "show", "season", "episode", "album", "track", "audiobook", "podcast_episode", "youtube",
)

/** what Rate… shows on in a menu: a youtube video has no rating anywhere (its stored stars stay readable) */
val MENU_RATE_KINDS: Set<String> = RATE_KINDS - "youtube"

/**
 * what the server may ask "rate it?" about (an album only when the app says
 * it was listened through). never a youtube video: nothing rates one
 */
val PROMPT_KINDS: Set<String> = setOf("movie", "episode", "audiobook", "podcast_episode", "album")

@Serializable
data class ServerScore(
    /** average stars, null when nobody rated it */
    val average: Double? = null,
    val count: Int = 0,
    /** how many gave each half star, "0.5" to "5" */
    val distribution: Map<String, Int> = emptyMap(),
)

/** what this profile may do here. the app never decides this itself */
@Serializable
data class RateCan(
    val rate: Boolean = false,
    val review: Boolean = false,
    /** false: a kid's profile, stars only */
    val words: Boolean = false,
    /** an admin: can take down anyone's shared review */
    val moderate: Boolean = false,
)

@Serializable
data class TitleRating(
    val rating: Double? = null,
    val server: ServerScore = ServerScore(),
    val reviews: Int = 0,
    val can: RateCan = RateCan(),
)

/** what the app knows of a title, kept by the server for lists and Home */
@Serializable
data class RateMeta(
    val title: String? = null,
    val subtitle: String? = null,
    val artwork: String? = null,
    val href: String? = null,
    /** a youtube video's channel: its page is the channel, on that video */
    @SerialName("parent_id") val parentId: String? = null,
)

@Serializable
data class ReviewAuthor(
    val name: String = "Someone",
    @SerialName("avatar_color") val avatarColor: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

/** a reply under a review: a comment, one level down */
@Serializable
data class ReviewReply(
    val id: Int,
    val body: String = "",
    val profile: ReviewAuthor? = null,
    @SerialName("profile_id") val profileId: Int? = null,
    @SerialName("created_at") val createdAt: Double? = null,
    val mine: Boolean = false,
    val reactions: Map<String, Int> = emptyMap(),
    @SerialName("my_reactions") val myReactions: List<String> = emptyList(),
)

@Serializable
data class Review(
    val id: Int,
    @SerialName("note_id") val noteId: Int = 0,
    @SerialName("profile_id") val profileId: Int = 0,
    val profile: ReviewAuthor = ReviewAuthor(),
    @SerialName("item_type") val itemType: String = "",
    @SerialName("item_id") val itemId: String = "",
    val body: String = "",
    val spoiler: Boolean = false,
    val shared: Boolean = true,
    val mine: Boolean = false,
    @SerialName("created_at") val createdAt: Double = 0.0,
    @SerialName("edited_at") val editedAt: Double? = null,
    val rating: Double? = null,
    val helpful: Int = 0,
    @SerialName("my_helpful") val myHelpful: Boolean = false,
    val friend: Boolean = false,
    val reactions: Map<String, Int> = emptyMap(),
    @SerialName("my_reactions") val myReactions: List<String> = emptyList(),
    val replies: List<ReviewReply> = emptyList(),
)

@Serializable
data class ReviewsPage(
    val mine: Review? = null,
    val reviews: List<Review> = emptyList(),
    val total: Int = 0,
    val rating: Double? = null,
    val server: ServerScore = ServerScore(),
    val can: RateCan = RateCan(),
    val sort: String = "newest",
)

/** a title's name, picture and page, as the server dresses a row */
@Serializable
data class TitleDress(
    val title: String = "",
    val subtitle: String? = null,
    val artwork: String? = null,
    val href: String? = null,
)

@Serializable
data class MyReviewBrief(
    val id: Int = 0,
    val body: String = "",
    val spoiler: Boolean = false,
    val shared: Boolean = true,
)

@Serializable
data class MyRating(
    @SerialName("item_type") val itemType: String = "",
    @SerialName("item_id") val itemId: String = "",
    val rating: Double = 0.0,
    @SerialName("rated_at") val ratedAt: Double = 0.0,
    val title: String = "",
    val subtitle: String? = null,
    val artwork: String? = null,
    val href: String? = null,
    val review: MyReviewBrief? = null,
    /** a youtube row's channel (the server fills it from what it knows) */
    @SerialName("parent_id") val parentId: String? = null,
)

@Serializable
data class MyRatingsPage(
    val total: Int = 0,
    val counts: Map<String, Int> = emptyMap(),
    val ratings: List<MyRating> = emptyList(),
)

/** Home's "Reviewed on your server": someone's review with the title it's about */
@Serializable
data class RecentReview(
    val id: Int,
    val profile: ReviewAuthor = ReviewAuthor(),
    @SerialName("profile_id") val profileId: Int = 0,
    @SerialName("item_type") val itemType: String = "",
    @SerialName("item_id") val itemId: String = "",
    val body: String = "",
    val spoiler: Boolean = false,
    val rating: Double? = null,
    @SerialName("created_at") val createdAt: Double = 0.0,
    val title: TitleDress = TitleDress(),
)

/** the server's answer to "should we ask rate it?" */
@Serializable
data class RatePromptAnswer(
    val ask: Boolean = false,
    @SerialName("item_type") val itemType: String = "",
    @SerialName("item_id") val itemId: String = "",
    val title: String = "",
    val subtitle: String? = null,
    val artwork: String? = null,
    val href: String? = null,
)

/** what a rating save gives back */
@Serializable
data class RatingSaved(
    val rating: Double? = null,
    val server: ServerScore = ServerScore(),
)

@Serializable
data class ReviewSaved(
    val review: Review? = null,
    val server: ServerScore = ServerScore(),
)

@Serializable
data class HelpfulState(
    val helpful: Int = 0,
    @SerialName("my_helpful") val myHelpful: Boolean = false,
)

@Serializable
data class ReactionState(
    val reactions: Map<String, Int> = emptyMap(),
    @SerialName("my_reactions") val myReactions: List<String> = emptyList(),
)

@Serializable
internal data class RecentReviewsEnvelope(val reviews: List<RecentReview> = emptyList())

@Serializable
internal data class ReviewEnvelope(val review: Review? = null, val title: TitleDress? = null)

@Serializable
internal data class ReplyEnvelope(val reply: ReviewReply? = null)

@Serializable
data class RatingsLookup(
    val mine: Map<String, Double> = emptyMap(),
    val server: Map<String, ServerScore> = emptyMap(),
)
