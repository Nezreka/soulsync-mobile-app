package net.ssync.player

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * one-time share links (the server's /api/share-links): a movie, show, season,
 * episode, album or song for someone with no account. it opens once, in a
 * browser, on a page with only the player and only this title. a listening
 * party's opens for anyone, as long as the party goes on.
 */
data class ShareLinkAsk(val kind: String, val id: String, val season: Int? = null)

@Serializable
data class ShareLinkRow(val id: Int, val title: String = "", val subtitle: String? = null, val state: String = "waiting")

@Serializable
data class ShareLinkMade(
    val link: ShareLinkRow,
    val url: String,
    /** who can open it: anywhere, maybe (anywhere, but never tried from outside) or home (this network only) */
    val reach: String = "home",
    /** the address leads to a server that asks nobody to sign in */
    @SerialName("no_login") val noLogin: Boolean = false,
)

object ShareLinks {
    private val KINDS = setOf("movie", "show", "episode", "album", "track")

    /** what a menu's title is as a link, or null when it can't be one */
    fun ask(itemType: String, itemId: String): ShareLinkAsk? =
        if (itemType in KINDS && itemId.isNotEmpty() && itemId.all { it in '0'..'9' }) ShareLinkAsk(itemType, itemId) else null

    /** a listening party you host. asking again gives the same link */
    fun party(id: String) = ShareLinkAsk("party", id)

    fun season(showId: Int, number: Int) = ShareLinkAsk("season", showId.toString(), number)

    /** may this profile make links: the server's answer to asking for its list, or null when it didn't say */
    fun allowed(answer: MusicApiResult<*>): Boolean? = when (answer) {
        is MusicApiResult.Success -> true
        // 403 it may not, 404 or 405 an older server
        is MusicApiResult.Error -> if (listOf("HTTP 403", "HTTP 404", "HTTP 405").any { it in answer.message }) false else null
        MusicApiResult.DeviceRevoked -> null
    }

    /** what the person sharing should know before they send it: a heading and the rest. [once]: pressing play uses it up */
    fun warnings(made: ShareLinkMade, once: Boolean = true): List<Pair<String, String>> = buildList {
        if (made.reach == "home") {
            add("This only opens on your home network." to
                "For someone elsewhere, the server needs an address that works from outside. An admin can set that up in Settings, under Devices.")
        }
        if (made.reach == "maybe") {
            add("Not tried from outside yet." to
                "Open the link on a phone that isn't on your wifi and make sure the page shows." +
                if (once) " Looking doesn't use it up, only Play does." else "")
        }
        if (made.noLogin) {
            add("This server doesn't ask anyone to sign in." to
                "The link has its address in it, so whoever gets it could open the rest of SoulSync too. An admin can turn on Require login first.")
        }
    }
}
