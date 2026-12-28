package net.ssync.app.player.pocket

import android.content.Context
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Speed
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.ssync.app.player.AUDIO_RESUMABLE
import net.ssync.app.player.ActivePlayable
import net.ssync.app.player.PhonePlayer
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.PlayerDevicePrefs
import net.ssync.app.player.QueueText
import net.ssync.app.player.desktop.DesktopWays
import net.ssync.app.player.skins.Loud
import net.ssync.player.together.ListeningRooms
import net.ssync.player.PlayerApiClient
import net.ssync.player.QueueMarks
import net.ssync.player.desktop.OldShow
import net.ssync.player.pocket.Bricks
import net.ssync.player.pocket.PocketMenu
import net.ssync.player.pocket.PocketPage
import net.ssync.player.pocket.PocketPick
import net.ssync.player.pocket.PocketRemote
import net.ssync.player.pocket.PocketRow
import net.ssync.player.pocket.PocketWay
import net.ssync.player.pocket.Wheel

/** what the song page shows. the middle key goes to the next */
internal enum class PocketFace { SONG, SEEK, COVER, WORDS }

/** what the wheel and the keys do on every page of the pocket player */
@Stable
internal class PocketHands(private val context: Context, private val scope: CoroutineScope, private val api: PlayerApiClient, private val c: PlaybackCoordinator, private val audio: Loud) : WheelHands {
    private val menu = PocketMenu(api, scope, File(context.filesDir, "soulsync_offline"))

    /** the song page is open: that's what you came for */
    var way by mutableStateOf(PocketWay(listOf(PocketPage(ROOT, "SoulSync"), PocketPage(PLAYING, "Now Playing"))))
        private set
    var fits by mutableIntStateOf(6)
    var face by mutableStateOf(PocketFace.SONG)
    var volume by mutableFloatStateOf(audio.now())
    var volumeAt by mutableLongStateOf(0L)
    /** where the wheel has the song, until it goes there */
    var seek by mutableStateOf<Float?>(null)
    var letterAt by mutableLongStateOf(0L)
    var spoken by mutableStateOf<List<PocketRow>>(emptyList())
    var game by mutableStateOf<Bricks?>(null)
    var clicks by mutableStateOf(true); private set
    var best by mutableIntStateOf(0); private set

    // the newest of these, they change with every second of the song
    lateinit var p: PhonePlayer
    lateinit var ways: DesktopWays
    var tick: () -> Unit = {}

    init {
        val kept = PlayerDevicePrefs.state.value.pocket.split(',')
        clicks = kept.getOrNull(0) != "0"
        best = kept.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun keep() = PlayerDevicePrefs.update { it.copy(pocket = "${if (clicks) 1 else 0},$best") }

    /** a page that's made here is always right, the library's lists are fetched once */
    fun own(id: String): List<PocketRow>? = when (id) {
        ROOT -> listOf(PocketRow(PocketMenu.MUSIC, "Music")) + listOfNotNull(PocketRow(PocketMenu.SPOKEN, "Books & Podcasts").takeIf { spoken.isNotEmpty() }) + listOf(
            PocketRow(PocketMenu.DOWNLOADS, "Downloads"), PocketRow(PocketMenu.SHUFFLE, "Shuffle Songs", plays = true),
            PocketRow(QUEUE, "Up Next"), PocketRow(EXTRAS, "Extras"), PocketRow(SETTINGS, "Settings"), PocketRow(PLAYING, "Now Playing"),
        )
        PocketMenu.SPOKEN -> spoken
        EXTRAS -> OldShow.entries.map { PocketRow("$SHOW${it.key}", it.label) } + PocketRow(BRICKS, "Bricks", value = best.takeIf { it > 0 }?.toString())
        QUEUE -> QueueText.after(c.queue, p.item).take(200).map { PocketRow("$QUEUED${it.row}", it.title, it.subtitle.substringBefore(" · "), it.artworkUrl, plays = true) }
            .ifEmpty { listOf(PocketRow("$DO", "Nothing comes after this one", note = true)) }
        SONG -> listOfNotNull(p.onLike?.let { PocketRow("${DO}like", "Liked", value = onOff(p.liked), plays = true) }) + p.more.filter { it.icon !in SOUND && it.icon !in VIEW }.map { PocketRow("$DO${it.label}", it.label, it.detail, plays = true) }
        SETTINGS -> buildList {
            if (p.item.itemType !in AUDIO_RESUMABLE && !ListeningRooms.on) {
                add(PocketRow("${DO}shuffle", "Shuffle", value = onOff(c.shuffleEnabled), plays = true))
                add(PocketRow("${DO}repeat", "Repeat", value = when (c.repeatMode) { Player.REPEAT_MODE_ONE -> "One"; Player.REPEAT_MODE_ALL -> "All"; else -> "Off" }, plays = true))
            }
            p.more.filter { it.icon in SOUND }.forEach { add(PocketRow("$DO${it.label}", it.label, value = it.detail, plays = true)) }
            p.onCast?.let { add(PocketRow("${DO}cast", "Play somewhere else", plays = true)) }
            add(PocketRow("${DO}clicks", "Clicker", value = onOff(clicks), plays = true))
            add(PocketRow("${DO}skins", "Skins", plays = true))
            add(PocketRow("${DO}leave", "Usual player", plays = true))
        }
        else -> null
    }

    /** a page made here goes along with what it says */
    fun freshen() {
        for (page in way.pages) own(page.id)?.let { rows -> if (rows != page.rows) way = way.change(page.id) { it.filled(rows, fits) } }
    }

    // ── a tv's remote ──

    /** what its arrows are on this page */
    val place: PocketRemote.Place get() = way.here.id.let { id ->
        when {
            id == BRICKS -> PocketRemote.Place.GAME
            id == PLAYING -> if (face == PocketFace.SEEK) PocketRemote.Place.SEEK else PocketRemote.Place.SONG
            id.startsWith(SHOW) -> PocketRemote.Place.SONG
            else -> PocketRemote.Place.LIST
        }
    }

    // ── the wheel ──

    override fun turned(steps: Int, gear: (Int) -> Int) {
        if (clicks) tick()
        val here = way.here
        when {
            here.id == BRICKS -> game?.turn(steps)
            here.id == PLAYING && face == PocketFace.SEEK -> {
                val long = p.durationMs.takeIf { it > 0 } ?: return
                val by = maxOf(2_000L, long / 150).toFloat() / long
                seek = ((seek ?: (p.positionMs.toFloat() / long)) + steps * by * gear(100)).coerceIn(0f, 1f)
            }
            here.id == PLAYING || here.id.startsWith(SHOW) -> {
                volume = (volume + steps * 0.034f).coerceIn(0f, 1f)
                volumeAt = System.currentTimeMillis()
                audio.turn(volume)
            }
            else -> {
                val g = gear(here.rows.orEmpty().size)
                way = way.change(here.id) { it.turned(steps * g, fits) }
                if (g > 1) letterAt = System.currentTimeMillis()
            }
        }
    }

    override fun pressed(key: Wheel.Key) {
        tick()
        when (key) {
            Wheel.Key.MENU -> back()
            Wheel.Key.NEXT -> c.skipNext()
            Wheel.Key.PREVIOUS -> c.skipPrevious()
            Wheel.Key.PLAY -> c.togglePlayPause()
            Wheel.Key.PICK -> pick()
        }
    }

    override fun held(key: Wheel.Key): Boolean {
        when (key) {
            Wheel.Key.MENU -> { way = way.home(); face = PocketFace.SONG }
            Wheel.Key.NEXT, Wheel.Key.PREVIOUS -> heldOn(key)
            Wheel.Key.PICK -> if (way.here.id == PLAYING) open(PocketPage(SONG, "This Song")) else return false
            Wheel.Key.PLAY -> return false
        }
        tick()
        return true
    }

    override fun heldOn(key: Wheel.Key) {
        val by = if (key == Wheel.Key.NEXT) 4_000L else if (key == Wheel.Key.PREVIOUS) -4_000L else return
        if (p.durationMs > 0) c.seekTo((p.positionMs + by).coerceIn(0L, p.durationMs))
    }

    /** a finger on the glass does what the wheel and the middle key do */
    fun touch(at: Int) {
        way = way.change(way.here.id) { it.turned(at - it.at, fits) }
        pick()
    }

    fun back() {
        if (way.here.id == PLAYING && face != PocketFace.SONG) { face = PocketFace.SONG; seek = null; return }
        way.back()?.let { way = it } ?: p.onDismiss()
        if (way.here.id != BRICKS) endGame()
    }

    val deep: Boolean get() = way.pages.size > 1 && (way.pages.size > 2 || way.here.id != PLAYING || face != PocketFace.SONG)

    private fun endGame() {
        val g = game ?: return
        game = null
        if (g.score > best) { best = g.score; keep() }
    }

    private fun pick() {
        when (way.here.id) {
            BRICKS -> game?.press()
            PLAYING -> { seek?.let(::go); face = PocketFace.entries[(face.ordinal + 1) % PocketFace.entries.size].let { if (it == PocketFace.WORDS && p.lyrics.isEmpty()) PocketFace.SONG else it } }
            else -> way.here.row?.let(::row)
        }
    }

    fun go(to: Float) {
        c.seekTo((to * p.durationMs).toLong())
        seek = null
    }

    private fun row(row: PocketRow) {
        val again = PocketMenu.again(row.id)
        when {
            again != null -> { way = way.change(way.here.id) { it.copy(rows = null) }; load(way.here.id) }
            row.note -> Unit
            row.id == PLAYING -> { face = PocketFace.SONG; open(PocketPage(PLAYING, "Now Playing")) }
            row.id.startsWith(QUEUED) -> { c.playFromQueue(row.id.removePrefix(QUEUED)); playing() }
            row.id.startsWith(DO) -> act(row.id.removePrefix(DO))
            row.id == BRICKS -> open(PocketPage(BRICKS, "Bricks"))
            row.plays -> play(row)
            else -> { open(PocketPage(row.id, row.title)); if (own(row.id) == null && !row.id.startsWith(SHOW)) load(row.id) else freshen() }
        }
    }

    private fun open(page: PocketPage) {
        // a page is in there once: two of them would turn together
        val pages = way.pages.takeWhile { it.id != page.id }
        way = PocketWay(pages.ifEmpty { way.pages.take(1) } + page)
        freshen()
    }

    /** the song page on top of the list it came from: Menu goes back into that */
    private fun playing() {
        face = PocketFace.SONG
        way = PocketWay(way.pages.filter { it.id != PLAYING } + PocketPage(PLAYING, "Now Playing"))
    }

    fun load(id: String) {
        scope.launch {
            val rows = menu.rows(id)
            way = way.change(id) { it.filled(rows, fits) }
        }
    }

    /** books and podcasts only for who has some */
    suspend fun look() {
        spoken = menu.rows(PocketMenu.SPOKEN).filter { !it.note }
    }

    private var asking = false

    private fun play(row: PocketRow) {
        if (asking) return
        asking = true
        scope.launch {
            val pick = runCatching { menu.play(row.id) }
            asking = false
            val songs = pick.getOrNull()?.let(::songs).orEmpty()
            if (songs.isEmpty()) {
                Toast.makeText(context, if (pick.isFailure) "Your server doesn't answer" else "Nothing to play there", Toast.LENGTH_SHORT).show()
                return@launch
            }
            c.playAudio(songs.first(), songs.drop(1))
            playing()
        }
    }

    private fun songs(pick: PocketPick): List<ActivePlayable> {
        if (pick.spoken.isNotEmpty()) return pick.spoken.map { s ->
            val here = s.url.startsWith("/")
            ActivePlayable(
                itemType = s.type, itemId = s.id, title = s.title, subtitle = s.by.orEmpty(), artworkUrl = s.art?.let { if (it.startsWith("/")) "file://$it" else it },
                streamUrl = if (here) "file://${s.url}" else s.url, resumePositionMs = s.startMs, durationMs = s.lengthMs ?: 0L,
            )
        }
        val all = pick.songs.map { s ->
            ActivePlayable(
                itemType = "track", itemId = "${s.id}", title = s.title, subtitle = s.artist ?: "Unknown Artist", artworkUrl = api.artwork.albumArtwork(s.albumId),
                streamUrl = api.streamUrl("track", "${s.id}"), parentId = s.albumId?.toString(), playlistId = pick.playlist, mixKey = pick.mix,
                added = if (s.found) QueueMarks.RADIO else null, shuffle = pick.spot,
            )
        }
        // from the one that was picked on
        return all.drop(pick.start)
    }

    private fun act(what: String) {
        when (what) {
            "" -> Unit
            "like" -> p.onLike?.invoke()
            "shuffle" -> c.toggleShuffle()
            "repeat" -> c.cycleRepeatMode()
            "cast" -> p.onCast?.invoke()
            "clicks" -> { clicks = !clicks; keep() }
            "skins" -> ways.onSkins()
            "leave" -> ways.onLeave()
            else -> p.more.firstOrNull { it.label == what }?.onClick?.invoke()
        }
    }

    companion object {
        const val ROOT = "root"
        const val PLAYING = "playing"
        const val QUEUE = "queue"
        const val EXTRAS = "extras"
        const val SETTINGS = "settings"
        const val SONG = "song"
        const val BRICKS = "bricks"
        const val SHOW = "show:"
        const val DO = "do:"
        const val QUEUED = "queued:"
        private val SOUND = setOf(Icons.Default.Equalizer, Icons.Default.Bedtime, Icons.Default.Speed)
        private val VIEW = setOf(Icons.Default.GraphicEq, Icons.Default.Image)
        private fun onOff(on: Boolean) = if (on) "On" else "Off"
    }
}
