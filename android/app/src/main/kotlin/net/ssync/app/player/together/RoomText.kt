package net.ssync.app.player.together

import net.ssync.player.together.ListeningParty
import net.ssync.player.together.ListeningRoom
import net.ssync.player.together.PartyAdds
import net.ssync.player.together.PartySong

/** the words of listening together, the same as the web player's (listen-together.tsx) */
internal object RoomText {
    const val HOW = "Everyone hears the same song at the same time, each on their own device."
    const val NOT_YOURS = "A song that isn't for this profile"
    const val QUIET = "It's quiet here until the next one"

    const val GUESTS =
        "A link lets anyone in by name, in their browser. They hear the songs of this party and nothing else, and it ends with the party."

    val ADDS = listOf(PartyAdds.HOST to "Host", PartyAdds.SUGGEST to "Others suggest", PartyAdds.EVERYONE to "Everyone")
    val STEERS = listOf(false to "Host", true to "Everyone")

    /** on Now Playing: what's not as it should be, or who's here */
    fun line(room: ListeningRoom): String = when {
        room.quiet != null -> QUIET
        room.away -> "Paused here. Play joins the others"
        room.party.music?.finished == true -> "The queue is done. Add something"
        else -> who(room.party.here.size)
    }

    fun who(here: Int): String = if (here <= 1) "Only you so far" else "$here listening together"

    fun listening(here: Int): String = if (here == 1) "1 listening" else "$here listening"

    fun host(party: ListeningParty): String = "Hosted by ${if (party.isHost) "you" else party.host.name}"

    fun how(canAdd: String): String = when (canAdd) {
        "no" -> "The host picks the songs."
        "suggest" -> "Add a song to the queue anywhere in the app, and the host decides."
        else -> "Add a song to the queue anywhere in the app, and everyone hears it."
    }

    /** on top of the queue page */
    fun queue(party: ListeningParty): String = when {
        party.steers -> "Everyone here hears this queue"
        party.music?.canAdd == "yes" -> "Everyone here hears this queue. Add songs from anywhere"
        party.music?.canAdd == "suggest" -> "${party.host.name}'s queue. Songs you add are suggested"
        else -> "${party.host.name}'s queue"
    }

    fun title(song: PartySong?): String = song?.title?.takeIf { song.mayPlay } ?: NOT_YOURS

    /** under the song that's on. who added it, when it wasn't the host */
    fun under(song: PartySong, party: ListeningParty): String {
        if (!song.mayPlay) return QUIET
        val host = party.members.firstOrNull { it.profileId == song.addedBy }?.isHost != false
        return join(song.artist, if (host) null else "added by ${song.profile.name}")
    }

    fun suggested(song: PartySong, party: ListeningParty): String =
        join(song.artist, if (own(song, party)) "from you" else "from ${song.profile.name}")

    fun own(song: PartySong, party: ListeningParty): Boolean = party.members.any { it.you && it.profileId == song.addedBy }

    /** a room in a list: its song */
    fun playing(party: ListeningParty): String {
        val song = party.music?.song ?: return host(party)
        return if (song.mayPlay) join(song.title, song.artist) else NOT_YOURS
    }

    /** [link]: what the server says of it, "on" when it was made before */
    fun guestLink(made: Boolean, busy: Boolean, link: String?): String = when {
        made -> if (busy) "Turning it off\u2026" else "Turn the link off"
        busy -> "One moment\u2026"
        else -> if (link == "on") "Show the link" else "Make a link"
    }

    fun leftOut(songs: Int): String = "${if (songs == 1) "1 song" else "$songs songs"} left out: ${if (songs == 1) "it isn't" else "they aren't"} in the library"

    /** the id in "/player/watching?party=…", an invite's link */
    fun invited(link: String?): String? {
        val query = link?.substringAfter("/watching?", "")?.takeIf { it.isNotEmpty() } ?: return null
        return query.substringBefore('#').split('&').firstOrNull { it.startsWith("party=") }?.removePrefix("party=")?.takeIf { it.isNotBlank() }
    }

    private fun join(vararg parts: String?) = parts.filter { !it.isNullOrBlank() }.joinToString(" · ")
}
