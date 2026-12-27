package net.ssync.player.together

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import net.ssync.player.SocialProfileRef
import net.ssync.player.WatchPartyMessage

/** who adds songs to a room */
enum class PartyAdds(val key: String) {
    HOST("host"),
    SUGGEST("suggest"),
    EVERYONE("everyone"),
    ;

    companion object {
        fun of(key: String?): PartyAdds = entries.firstOrNull { it.key == key } ?: SUGGEST
    }
}

/** a song of a room. one this profile may not hear keeps its turn and its length, and has no name */
@Serializable
data class PartySong(
    /** its place in this room, not the library's number */
    val id: Int,
    @SerialName("track_id") val trackId: Int? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("album_id") val albumId: Int? = null,
    val artwork: String? = null,
    @SerialName("duration_ms") val durationMs: Long = 0,
    @SerialName("added_by") val addedBy: Int = 0,
    val profile: SocialProfileRef = SocialProfileRef(),
    @SerialName("may_play") val mayPlay: Boolean = false,
    /** a jukebox: 1 when somebody picked it, 0 for the ones it began with */
    val asked: Int = 0,
) {
    val seconds: Double get() = durationMs.coerceAtLeast(0) / 1000.0
}

@Serializable
data class PartyMusic(
    /** the song that's on */
    @SerialName("song_id") val songId: Int? = null,
    val adds: String = PartyAdds.SUGGEST.key,
    /** "yes", "suggest" or "no" for whoever is asking */
    @SerialName("can_add") val canAdd: String = "no",
    /** the last song is over and nothing comes after it */
    val finished: Boolean = false,
    /** who hears it: "all", or "host" for a jukebox. null: an older server, which has none */
    val sound: String? = null,
    /** whether this device plays it. in a jukebox only the host's does */
    val plays: Boolean = true,
    /** changes with the queue: named in the ask, the songs only come when they're new */
    val rev: Int = 0,
    val songs: List<PartySong>? = null,
    val suggestions: List<PartySong>? = null,
    /** in the list of parties: only the one that's on */
    val song: PartySong? = null,
)

@Serializable
data class RoomMember(
    @SerialName("profile_id") val profileId: Int,
    val profile: SocialProfileRef = SocialProfileRef(),
    @SerialName("is_host") val isHost: Boolean = false,
    val you: Boolean = false,
    @SerialName("seen_at") val seenAt: Double = 0.0,
)

/** a party that plays music: one queue and one clock for everyone in it (core/player/listening.py) */
@Serializable
data class ListeningParty(
    val id: String,
    val title: String = "Listening together",
    @SerialName("item_type") val itemType: String = "",
    @SerialName("host_profile") val host: SocialProfileRef = SocialProfileRef(),
    @SerialName("is_host") val isHost: Boolean = false,
    @SerialName("is_member") val isMember: Boolean = false,
    /** "playing", "paused" or "ended" */
    val status: String = "",
    @SerialName("control_mode") val controlMode: String = "host",
    /** seconds into the song at [positionAt], a moment on the server's clock */
    val position: Double = 0.0,
    @SerialName("position_at") val positionAt: Double = 0.0,
    @SerialName("server_now") val serverNow: Double = 0.0,
    /** the link for people without an account: "on", "off", or "no" when this host may not share. null: an older server */
    @SerialName("guest_link") val guestLink: String? = null,
    val members: List<RoomMember> = emptyList(),
    val messages: List<WatchPartyMessage> = emptyList(),
    val music: PartyMusic? = null,
) {
    /** may skip, pause and seek for everyone */
    val steers: Boolean get() = isHost || controlMode == "everyone"

    /** one device plays, and everyone else picks the songs for it */
    val jukebox: Boolean get() = music?.sound == JUKEBOX

    /** a jukebox on another device than this one: nothing of it is heard here, and the player here stays yours */
    val elsewhere: Boolean get() = music?.plays == false

    val mayLink: Boolean get() = isHost && (guestLink == "on" || guestLink == "off")

    /** whose player asked for the room in the last minute */
    val here: List<RoomMember> get() = members.filter { serverNow - it.seenAt < HERE_SEC }

    internal companion object {
        private const val HERE_SEC = 60.0
        const val JUKEBOX = "host"
        const val EVERYONE = "all"
    }
}
