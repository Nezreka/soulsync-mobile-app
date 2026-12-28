package net.ssync.app.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import net.ssync.player.FileTracks
import net.ssync.player.FoundTrack
import net.ssync.player.MusicPrefs
import net.ssync.player.MyLanguages
import net.ssync.player.ServerSubtitle
import net.ssync.player.TrackPick

/**
 * the audio track and the picture subtitle one film plays with. the server says
 * which (your languages, or what you picked for the show); played as it is, the
 * player here is turned to them, converted, the server makes the stream with
 * them. text subtitles are the app's own (ServerSubtitleState).
 */
@Stable
@OptIn(UnstableApi::class)
class FilmTracks(private val languages: () -> MyLanguages) {
    constructor(context: Context) : this({
        MyLanguages.read(context.getSharedPreferences(MusicPrefs.FILE, Context.MODE_PRIVATE))
    })

    /** the audio track by its number among the file's audio (the converter's audio=, ffmpeg 0:a:N) */
    var audio by mutableIntStateOf(0)

    /** a picture subtitle's number in the file */
    var picture by mutableStateOf<Int?>(null)
        private set

    /** the server may convert this film to draw it in (not every 4k one) */
    private var mayDraw = false

    /** what the converter draws into the film */
    val burn: Int? get() = picture.takeIf { mayDraw }

    /** the player has to be turned to [audio] once it knows its tracks */
    private var turning = false

    /** that very track, not one like it */
    private var exactly = false

    /** somebody said which subtitles, off included: the player doesn't pick any by itself */
    private var said = false

    /** a pick by hand stays, whatever the server says after it */
    private var byHand = false

    /** a downloaded film: nobody to ask, and nobody to convert it */
    private var alone = false

    private var onServer: List<ServerSubtitle> = emptyList()

    /** before the film starts: what the server picked, null when it didn't say */
    fun startWith(pick: TrackPick?) {
        if (pick == null) return
        said = true
        audio = pick.audio
        exactly = pick.audioByHand
        turning = true
        picture = pick.burn
        mayDraw = pick.burn != null
    }

    fun startAlone() {
        alone = true
        turning = true
    }

    /** the server's list of tracks is here, with the same pick in it */
    fun know(subtitles: List<ServerSubtitle>, pick: TrackPick?, player: Player, converted: Boolean) {
        onServer = subtitles
        if (pick == null || byHand) return
        if (!said) {
            said = true
            if (!converted && pick.audio != audio) {
                audio = pick.audio
                exactly = pick.audioByHand
                turning = true
            }
        }
        val shown = subtitles.firstOrNull { it.id == pick.subtitle }?.takeIf(FileTracks::isPicture)
        if (!converted) {
            picture = FileTracks.numberOf(shown?.id)
            mayDraw = pick.burn != null
            settle(player)
        }
    }

    /**
     * the player knows the file's tracks: turned to the right ones. true when it
     * can't play any in the right language, and the server has to convert it
     */
    fun settle(player: Player, tracks: Tracks = player.currentTracks): Boolean {
        val sound = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        if (turning && sound.isNotEmpty()) {
            turning = false
            if (alone) {
                val me = languages()
                audio = me.audioOf(sound.map(::found))
                val at = me.subtitleOf(text.map(::found), found(sound[audio]).language)
                if (at != null) show(player, text[at]) else if (text.any { it.isSelected }) hideText(player)
            }
            val at = FileTracks.audio(sound.map(::found), audio, exactly)
            if (at == FileTracks.CONVERT) return !alone
            audio = at
            if (!sound[at].isSelected && sound[at].isSupported) turn(player, sound[at])
        }
        if (said) {
            val at = picture?.let { FileTracks.picture(text.map(::found), onServer, it) }
            when {
                at != null -> if (!text[at].isSelected) show(player, text[at])
                text.any { it.isSelected } -> hideText(player)
            }
        }
        return false
    }

    /** played as it is again after a conversion: the same track as before */
    fun backToFile() {
        turning = true
        exactly = true
    }

    /** converted from here on: the track the player plays now is the one to keep */
    fun keepWhatPlays(player: Player) {
        if (turning) return
        val playing = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.indexOfFirst { it.isSelected }
        if (playing >= 0) audio = playing
    }

    /** told of an audio track picked by hand, to keep it for the film or show */
    var onPick: (Int) -> Unit = {}

    fun pickAudio(player: Player, index: Int, group: Tracks.Group) {
        audio = index
        turning = false
        turn(player, group)
        onPick(index)
    }

    /** another one of a converted film: the converter is asked again */
    fun pickConverted(index: Int) {
        audio = index
        onPick(index)
    }

    /** a subtitle the app draws, or none */
    fun noPicture() {
        said = true
        byHand = true
        picture = null
    }

    /** a picture subtitle by its number in the file. [drawn]: by the converter */
    fun pickPicture(number: Int?, drawn: Boolean) {
        byHand = true
        // one the server has no number for: the player shows it, nothing to look after
        said = number != null
        picture = number
        mayDraw = drawn
    }

    fun mayDraw(it: Boolean) {
        mayDraw = it
    }

    /** the server's id of one of the player's own subtitles, null when it has none for it */
    fun idOf(player: Player, group: Tracks.Group): String? {
        val text = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        return FileTracks.pictureId(text.map(::found), onServer, text.indexOf(group))
    }

    fun show(player: Player, group: Tracks.Group) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
    }

    fun hideText(player: Player) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }

    private fun turn(player: Player, group: Tracks.Group) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
    }

    companion object {
        val PICTURES = setOf(MimeTypes.APPLICATION_PGS, MimeTypes.APPLICATION_VOBSUB, MimeTypes.APPLICATION_DVBSUBS)

        fun found(group: Tracks.Group): FoundTrack {
            val f = group.getTrackFormat(0)
            return FoundTrack(
                language = f.language?.takeUnless { it == C.LANGUAGE_UNDETERMINED },
                title = f.label.orEmpty() + if (f.roleFlags and TALKING_OVER != 0) " commentary" else "",
                plays = group.isSupported,
                selected = group.isSelected,
                // unpacked while it's read, the kind it was is in codecs
                picture = f.sampleMimeType in PICTURES || f.codecs in PICTURES,
                forced = f.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
                isDefault = f.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0,
            )
        }

        private const val TALKING_OVER = C.ROLE_FLAG_COMMENTARY or C.ROLE_FLAG_DESCRIBES_VIDEO
    }
}
