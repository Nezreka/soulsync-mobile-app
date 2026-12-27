package net.ssync.app.player.together

import net.ssync.player.together.ListeningParty
import net.ssync.player.together.ListeningRoom
import net.ssync.player.together.PartyAdds
import net.ssync.player.together.PartySong

/** the words of listening together, the same as the web player's (listen-together.tsx) */
internal object RoomText {
    const val HOW = "Everyone hears the same song at the same time, each on their own device."
    const val HOW_JUKEBOX = "A jukebox: only this device plays. Everyone else picks songs on theirs, and they take turns."
    const val NOT_YOURS = "A song that isn't for this profile"
    const val QUIET = "It's quiet here until the next one"

    const val GUESTS =
        "A link lets anyone in by name, in their browser. They hear the songs of this party and nothing else, and it ends with the party."

    const val GUESTS_PICK = "Anyone who scans it picks songs in their browser, by name. It ends with the party."

    /** false: everyone hears it on their own device */
    val HEARD = listOf(false to "Everyone", true to "One device")
    val ADDS = listOf(PartyAdds.HOST to "Host", PartyAdds.SUGGEST to "Others suggest", PartyAdds.EVERYONE to "Everyone")
    val STEERS = listOf(false to "Host", true to "Everyone")

    /** on Now Playing: what's not as it should be, or who's here */
    fun line(room: ListeningRoom): String = when {
        room.quiet != null -> QUIET
        room.away -> "Paused here. Play joins the others"
        room.party.music?.finished == true -> "The queue is done. ${if (room.party.jukebox) "Pick" else "Add"} something"
        room.party.jukebox -> room.party.here.size.let { if (it <= 1) "Jukebox" else "Jukebox · $it here" }
        else -> who(room.party)
    }

    fun who(party: ListeningParty): String {
        val here = party.here.size
        return if (here <= 1) "Only you so far" else "$here ${if (party.jukebox) "here" else "listening together"}"
    }

    /** a jukebox on another device: which one */
    fun whose(party: ListeningParty): String = if (party.isHost) "On another device of yours" else "${party.host.name}'s jukebox"

    fun listening(here: Int): String = if (here == 1) "1 listening" else "$here listening"

    fun host(party: ListeningParty): String = "Hosted by ${if (party.isHost) "you" else party.host.name}"

    fun how(party: ListeningParty): String = when (party.music?.canAdd ?: "no") {
        "no" -> "The host picks the songs."
        "suggest" ->
            if (party.elsewhere) "Hold a song, an album or a playlist anywhere in the app to suggest it, and the host decides."
            else "Add a song to the queue anywhere in the app, and the host decides."
        else ->
            if (party.elsewhere) "Hold a song, an album or a playlist anywhere in the app to add it. Everyone takes turns."
            else "Add a song to the queue anywhere in the app, and everyone hears it."
    }

    /** a song's menu, while a jukebox plays somewhere else. null: only its host adds */
    fun menu(party: ListeningParty): String? = when (party.music?.canAdd) {
        "yes" -> "Add to the jukebox"
        "suggest" -> "Suggest for the jukebox"
        else -> null
    }

    /** the button that looks for a song. null: only the host adds */
    fun find(party: ListeningParty): String? = when {
        party.music?.canAdd == "suggest" -> "Suggest a song"
        party.music?.canAdd != "yes" -> null
        else -> if (party.jukebox) "Pick a song" else "Add a song"
    }

    fun coming(songs: Int): String = if (songs > 0) "Next up · $songs" else "Next up"

    /** who a jukebox plays a song for. the ones it began with are nobody's wish */
    fun picker(song: PartySong, party: ListeningParty): String? =
        if (song.asked == 0) null else if (own(song, party)) "you picked it" else "${song.profile.name} picked it"

    fun picked(song: PartySong, party: ListeningParty): String = join(song.artist, picker(song, party))

    fun left(party: ListeningParty): String = if (party.elsewhere) "You left the jukebox" else "You left. Your queue is yours again"

    /** on top of the queue page */
    fun queue(party: ListeningParty): String = when {
        party.jukebox -> "Everyone here picks for this queue, and they take turns"
        party.steers -> "Everyone here hears this queue"
        party.music?.canAdd == "yes" -> "Everyone here hears this queue. Add songs from anywhere"
        party.music?.canAdd == "suggest" -> "${party.host.name}'s queue. Songs you add are suggested"
        else -> "${party.host.name}'s queue"
    }

    fun title(song: PartySong?): String = song?.title?.takeIf { song.mayPlay } ?: NOT_YOURS

    /** under the song that's on. who added it, when it wasn't the host */
    fun under(song: PartySong, party: ListeningParty): String {
        if (!song.mayPlay) return QUIET
        if (party.jukebox) return picked(song, party)
        val host = party.members.firstOrNull { it.profileId == song.addedBy }?.isHost != false
        return join(song.artist, if (host) null else "added by ${song.profile.name}")
    }

    fun suggested(song: PartySong, party: ListeningParty): String =
        join(song.artist, if (own(song, party)) "from you" else "from ${song.profile.name}")

    fun own(song: PartySong, party: ListeningParty): Boolean = party.members.any { it.you && it.profileId == song.addedBy }

    /** a room in a list: whose it is, and what it's like in there */
    fun open(party: ListeningParty): String = "${party.host.name} · ${if (party.jukebox) "Jukebox" else listening(party.here.size)}"

    fun enter(party: ListeningParty, mine: Boolean): String = if (mine) "Open" else if (party.elsewhere) "Pick songs" else "Join"

    /** a room in a list: its song */
    fun playing(party: ListeningParty): String {
        val song = party.music?.song ?: return host(party)
        return if (song.mayPlay) join(song.title, song.artist) else NOT_YOURS
    }

    /** [link]: what the server says of it, "on" when it was made before */
    fun guestLink(made: Boolean, busy: Boolean, link: String?, jukebox: Boolean = false): String {
        val it = if (jukebox) "code" else "link"
        return when {
            made -> if (busy) "Turning it off\u2026" else "Turn the $it off"
            busy -> "One moment\u2026"
            else -> if (link == "on") "Show the $it" else "Make a $it"
        }
    }

    fun leftOut(songs: Int): String = "${if (songs == 1) "1 song" else "$songs songs"} left out: ${if (songs == 1) "it isn't" else "they aren't"} in the library"

    /** the id in "/player/watching?party=…", an invite's link */
    fun invited(link: String?): String? {
        val query = link?.substringAfter("/watching?", "")?.takeIf { it.isNotEmpty() } ?: return null
        return query.substringBefore('#').split('&').firstOrNull { it.startsWith("party=") }?.removePrefix("party=")?.takeIf { it.isNotBlank() }
    }

    private fun join(vararg parts: String?) = parts.filter { !it.isNullOrBlank() }.joinToString(" · ")
}
