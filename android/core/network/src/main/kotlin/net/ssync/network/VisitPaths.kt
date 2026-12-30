package net.ssync.network

/**
 * A friend's place (soulsync core/friends/place.py). while visiting, the
 * player's base address is `<server>/api/friends/<id>`, so every title, song
 * and picture the pages ask for is the friend's, under an address of its own:
 * nothing cached for one place can answer for the other.
 *
 * your own things (settings, notifications, home layout, the weather, your
 * account) are asked for through that same base, and go home here. anything
 * else stays the friend's to answer, and what they don't share is a 404: your
 * own podcasts or listening stats sent home would come back as if they were
 * theirs, and play by the wrong numbers.
 *
 * hear is yours too, and harder than the rest: its chunks are microphone
 * audio, and audio goes to your own server only, never a friend's (design
 * §7). the hear screen runs on the home client outright; this entry is the
 * belt to that braces, so no hear path can ever be proxied to a friend.
 */
object VisitPaths {
    private val VISIT = Regex("^(.*)/api/friends/(\\d+)(/api/.*)$")
    private val PLACE = Regex("/api/friends/(\\d+)(/|$)")
    private val OURS = Regex(
        "^/api/player/(settings|setup|notifications|home-layout|page-layout)(/|$)" +
            "|^/api/(devices|profiles|weather|sides|friends|image-proxy|games|hear)(/|$)" +
            "|^/api/library/log-play/eligible$",
    )

    /** the base the player asks from while visiting a friend */
    fun base(server: String, friendId: Int): String = "${server.trimEnd('/')}/api/friends/$friendId"

    /** the friend an address belongs to, or null for this server's own */
    fun friendId(url: String?): Int? =
        url?.substringBefore('?')?.let { PLACE.find(it) }?.groupValues?.get(1)?.toIntOrNull()

    /** the path to ask for: an own thing asked through a visit goes home, anything else as it is */
    fun route(encodedPath: String): String {
        val m = VISIT.matchEntire(encodedPath) ?: return encodedPath
        val (root, _, rest) = m.destructured
        return if (OURS.containsMatchIn(rest)) root + rest else encodedPath
    }

    /** a name for one item in a store that goes by type and number: the friend's never meets your own */
    fun itemKey(itemType: String, itemId: String, url: String?): String =
        (friendId(url)?.let { "f$it:" } ?: "") + "$itemType:$itemId"
}
