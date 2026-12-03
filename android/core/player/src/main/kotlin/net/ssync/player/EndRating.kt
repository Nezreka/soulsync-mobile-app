package net.ssync.player

/**
 * "how was it?" in the player itself: small stars at the bottom when the
 * credits start (the marker says where) or when it ends, never over the
 * last scene. the same rules as the web player's end screen
 * (ratings/rate-at-end.tsx). a title asked here is noted so the rate-it card
 * doesn't ask again once the player closes.
 */
object EndRating {
    /** what the player asks about at its end: the rest keep the rate-it card */
    val KINDS: Set<String> = setOf("movie", "episode")

    private val askedHere = LinkedHashSet<String>()
    private val timedOut = LinkedHashSet<String>()

    /**
     * is now the moment: into the credits by their marker (and not the scene
     * after them), or played to the end. near the end with no marker could
     * be the last scene, so not then.
     */
    fun moment(
        itemType: String,
        live: Boolean,
        markers: List<VideoMarker>,
        positionSec: Double,
        ended: Boolean,
    ): Boolean {
        if (itemType !in KINDS || live) return false
        if (ended) return true
        val credits = markers.firstOrNull { it.kind == "credits" } ?: return false
        if (positionSec < credits.start - 0.5) return false
        val scene = credits.postCredits
        return !(scene != null && positionSec >= scene.start - 0.5)
    }

    sealed interface Show {
        data object Nothing : Show
        /** the server said ask: "How was it?" and empty stars */
        data object Ask : Show
        /** rated already: "You gave it ★ 4", which changes it */
        data class Gave(val stars: Double) : Show
    }

    /**
     * what the strip shows. nothing for the guest (social off), a watch
     * party, "Don't ask me", a profile the server says can't rate, or when
     * the server didn't say ask (asked before, not watched enough)
     */
    fun show(
        social: Boolean,
        ratePrompt: Boolean,
        inParty: Boolean,
        rating: TitleRating?,
        serverAsks: Boolean?,
    ): Show {
        if (!social || !ratePrompt || inParty) return Show.Nothing
        val r = rating ?: return Show.Nothing
        if (!r.can.rate) return Show.Nothing
        r.rating?.takeIf { it > 0 }?.let { return Show.Gave(it) }
        return if (serverAsks == true) Show.Ask else Show.Nothing
    }

    /** the strip asks the server only when there's no rating yet */
    fun shouldAskServer(social: Boolean, ratePrompt: Boolean, inParty: Boolean, rating: TitleRating?): Boolean =
        social && ratePrompt && !inParty && rating != null && rating.can.rate && (rating.rating ?: 0.0) <= 0.0

    @Synchronized
    fun noteAsked(kind: String, id: String) {
        askedHere.add("$kind:$id")
        while (askedHere.size > 300) askedHere.remove(askedHere.first())
    }

    /** the player asked about this one: the rate-it card stays out of it */
    @Synchronized
    fun askedAtEnd(kind: String, id: String): Boolean = "$kind:$id" in askedHere

    /** its 30 seconds ran out with nobody using it: "not now", not asked again */
    @Synchronized
    fun timedOut(kind: String, id: String) {
        timedOut.add("$kind:$id")
        while (timedOut.size > 300) timedOut.remove(timedOut.first())
    }

    @Synchronized
    fun hasTimedOut(kind: String, id: String): Boolean = "$kind:$id" in timedOut

    /** tests and a profile switch */
    @Synchronized
    fun forget() {
        askedHere.clear()
        timedOut.clear()
        PromptLives.forget()
    }
}
