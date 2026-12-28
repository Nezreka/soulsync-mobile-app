package net.ssync.app.player.desktop

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Speed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import net.ssync.app.player.AUDIO_RESUMABLE
import net.ssync.app.player.AudioQueueEdit
import net.ssync.app.player.MissingPlays
import net.ssync.app.player.PhonePlayer
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.PlayerDevicePrefs
import net.ssync.app.player.QueueText
import net.ssync.app.player.skins.Held
import net.ssync.app.player.skins.PlayKeyAgain
import net.ssync.app.player.skins.SkinClock
import net.ssync.app.player.skins.SkinScene
import net.ssync.app.player.skins.marked
import net.ssync.app.player.skins.playKey
import net.ssync.app.player.skins.rememberFeel
import net.ssync.app.player.skins.rememberLoud
import net.ssync.app.player.skins.takesRemote
import net.ssync.app.player.skins.tapOnly
import net.ssync.app.player.together.RoomText
import net.ssync.app.player.together.roomHere
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.desktop.OldColours
import net.ssync.player.desktop.OldShow
import net.ssync.player.desktop.OldText

/** where its keys lead, outside the window */
internal class DesktopWays(val onSkins: () -> Unit, val onVisuals: () -> Unit, val onLeave: () -> Unit)

private const val PICTURE = 0
private const val MONITOR = 1
private const val LYRICS = 2
private const val ABOUT = 3

/** what's open on it, and what it was set to last time */
@Stable
private class Desk {
    var tab by mutableStateOf(PICTURE)
    var show by mutableStateOf(OldShow.LAMPS)
    var colours by mutableStateOf(OldColours.MANY)
    var menu by mutableStateOf<Int?>(null)
    var list by mutableStateOf(false)
    var big by mutableStateOf(false)
    var queue by mutableStateOf(false)
    var asks by mutableStateOf(false)

    /** the menu a remote came from: it goes back there */
    var from: Int? = null

    init {
        val kept = PlayerDevicePrefs.state.value.desktop.split(',')
        tab = kept.getOrNull(0)?.toIntOrNull()?.coerceIn(PICTURE, ABOUT) ?: PICTURE
        show = OldShow.of(kept.getOrNull(1))
        colours = OldColours.of(kept.getOrNull(2))
    }

    fun set(tab: Int = this.tab, show: OldShow = this.show, colours: OldColours = this.colours) {
        this.tab = tab
        this.show = show
        this.colours = colours
        PlayerDevicePrefs.update { it.copy(desktop = "$tab,${show.key},${colours.key}") }
    }

    /** something lies on the window */
    val lies get() = menu != null || list || queue || asks
    val anything get() = big || lies

    fun back() {
        if (asks) asks = false else if (menu != null) menu = null else if (list) list = false else if (queue) queue = false else big = false
    }
}

/**
 * the whole player as a program of 1995: a window with menus, tabs and keys that
 * go in, on a phone upright or sideways. everything on it does what it says.
 */
@Composable
internal fun DesktopPlayer(c: PlaybackCoordinator, p: PhonePlayer, scene: SkinScene, held: Held, clock: SkinClock, ways: DesktopWays, modifier: Modifier = Modifier, live: Boolean = true, queue: @Composable () -> Unit) {
    val real = LocalDensity.current
    OldDots(modifier.fillMaxSize(), lying = 300) {
        val font = rememberOldFont()
        val old = remember(scene.look, font) { OldLook(scene.look, font) }
        val desk = remember { Desk() }
        BackHandler(live && desk.anything) { desk.back() }
        val names = remember { List(3) { FocusRequester() } }
        PlayKeyAgain(desk.lies, live, desk.big) { desk.from?.let(names::get).also { desk.from = null } }
        CompositionLocalProvider(LocalOld provides old) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(4.dp), contentAlignment = Alignment.Center) {
                val upright = maxHeight >= maxWidth
                Box(Modifier.widthIn(max = if (upright) 460.dp else 860.dp).fillMaxSize().raised().marked { corner(it, old) }.padding(4.dp)) {
                    Program(c, p, scene, held, clock, ways, desk, names, upright, real, queue)
                }
            }
        }
    }
}

@Composable
private fun Program(c: PlaybackCoordinator, p: PhonePlayer, scene: SkinScene, held: Held, clock: SkinClock, ways: DesktopWays, desk: Desk, names: List<FocusRequester>, upright: Boolean, real: Density, queue: @Composable () -> Unit) {
    var window by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var field by remember { mutableStateOf(Offset.Zero) }
    val starts = remember { mutableStateMapOf<Int, Float>() }
    val spoken = p.item.itemType in AUDIO_RESUMABLE
    val menus = menus(c, p, ways, desk, spoken)
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { window = it }) {
        // a short phone: smaller tools and one field less, so the pane keeps its size
        val low = upright && maxHeight < 650.dp
        Column(Modifier.fillMaxSize()) {
            OldTitle("${p.item.title} - SoulSync", OldIcons.mark) {
                OldTitleKey('_', "Put the player away", p.onDismiss)
                OldTitleKey('#', if (desk.big) "Back to the window" else "Monitor in the whole window") { desk.big = !desk.big }
                OldTitleKey('x', "Leave this skin") { desk.asks = true }
            }
            Row(Modifier.height(25.dp)) {
                menus.forEachIndexed { i, (name, _) ->
                    val on = desk.menu == i
                    Box(
                        Modifier.fillMaxHeight().focusRequester(names[i]).onGloballyPositioned { starts[i] = it.positionInParent().x }.background(if (on) LocalOld.current.title else Color.Transparent)
                            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { desk.menu = if (on) null else i; desk.from = i }.padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) { Words(name, color = if (on) LocalOld.current.titleWords else LocalOld.current.ink) }
                }
            }
            Groove()
            val covers = remember(c.queue, p.item.row) { covers(c, p) }
            val panes: @Composable (Modifier) -> Unit = { m -> Panes(p, c, scene, clock, desk, covers, m) }
            val track: @Composable () -> Unit = {
                Fields(p, scene, low, { desk.list = !desk.list }) { at -> window?.takeIf { it.isAttached && at.isAttached }?.let { field = it.localPositionOf(at, Offset.Zero) } }
            }
            if (desk.big) {
                Monitor(scene.look, covers, desk.show, c.isPlaying, p.casting, Modifier.weight(1f).fillMaxWidth().padding(top = 3.dp).playKey().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Back to the window") { desk.big = false })
            } else if (upright) {
                Tools(p, desk, ways, low)
                Groove(Modifier.padding(bottom = 6.dp))
                panes(Modifier.weight(1f))
                Column(Modifier.padding(top = 7.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    track()
                    Clocks(p, clock, held)
                    BlockWave(scene, held, clock, Modifier.fillMaxWidth().height(48.dp))
                    Keys(c, p, spoken, 46)
                    VolumeRail(rememberLoud())
                }
            } else {
                Row(Modifier.weight(1f).padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    panes(Modifier.weight(0.46f).fillMaxHeight())
                    Column(Modifier.weight(0.54f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        track()
                        Clocks(p, clock, held)
                        BlockWave(scene, held, clock, Modifier.fillMaxWidth().weight(1f))
                        Keys(c, p, spoken, 40)
                        VolumeRail(rememberLoud())
                    }
                }
            }
            Status(c, p, Modifier.padding(top = 5.dp))
        }

        if (desk.lies) {
            // a tap beside it closes it
            // from one menu to the next is one tap
            Box(Modifier.fillMaxSize().padding(top = if (desk.menu != null) 51.dp else 0.dp).tapOnly("Close") { if (!desk.asks) desk.back() })
        }
        desk.menu?.let { i ->
            // left and right go to the menu beside it, like they always did
            fun beside(by: Int) { desk.menu = (i + by + menus.size) % menus.size; desk.from = desk.menu }
            key(i) {
                OldMenu(
                    menus[i].second,
                    // it ends where the window does: the end of a long one was under the edge of the tv
                    Modifier.padding(top = 50.dp).offset { IntOffset(starts[i]?.toInt() ?: 0, 0) }.widthIn(min = 190.dp, max = 300.dp).onKeyEvent {
                        if (it.type != KeyEventType.KeyDown) false else when (it.key) { Key.DirectionLeft -> { beside(-1); true }; Key.DirectionRight -> { beside(1); true }; else -> false }
                    }.takesRemote(),
                ) { desk.menu = null }
            }
        }
        if (desk.list) Upcoming(c, p, field) { desk.list = false }
        if (desk.queue) QueueWindow(real, { desk.queue = false }, queue)
        if (desk.asks) LeaveBox({ desk.asks = false }) { desk.asks = false; ways.onLeave() }
    }
}

/** what the remote is on: a frame in the colour of the title bar, dotted inside like it was then */
private fun DrawScope.corner(at: Rect, o: OldLook) {
    val d = 1.dp.toPx()
    drawRect(o.title, Offset(at.left - d, at.top - d), Size(at.width + 2 * d, at.height + 2 * d), style = Stroke(2 * d))
    val dots = PathEffect.dashPathEffect(floatArrayOf(d, d))
    drawRect(o.ink, Offset(at.left + 3.5f * d, at.top + 3.5f * d), Size(at.width - 7 * d, at.height - 7 * d), style = Stroke(d, pathEffect = dots))
}

/** the covers of what's next, the one playing first. each once */
private fun covers(c: PlaybackCoordinator, p: PhonePlayer): List<String> {
    val q = c.queue
    val at = AudioQueueEdit.currentIndex(q, p.item).coerceAtLeast(0)
    return (listOf(p.item) + q.drop(at + 1) + q.take(at)).mapNotNull { it.artworkUrl }.distinct().take(8)
}

/** the menus. what a song can do comes from the same list the usual player has under More */
@Composable
private fun menus(c: PlaybackCoordinator, p: PhonePlayer, ways: DesktopWays, desk: Desk, spoken: Boolean): List<Pair<String, List<OldChoice>>> {
    val sound = setOf(Icons.Default.Equalizer, Icons.Default.Bedtime, Icons.Default.Speed)
    val view = setOf(Icons.Default.GraphicEq, Icons.Default.Image)
    fun row(a: net.ssync.app.player.TvPlayerAction) = OldChoice(a.label, a.detail.takeIf { a.keepOpen || a.icon == Icons.Default.Equalizer }, keepOpen = a.keepOpen, onClick = a.onClick)
    val alone = roomHere() == null
    return listOf(
        "Song" to buildList {
            p.onLike?.let { add(OldChoice("Liked", on = p.liked, keepOpen = true, onClick = it)) }
            p.more.filter { it.icon !in sound && it.icon !in view }.forEach { add(row(it)) }
        },
        "Sound" to buildList {
            if (!spoken && alone) {
                add(OldChoice("Shuffle", on = c.shuffleEnabled, keepOpen = true) { c.toggleShuffle() })
                val again = when (c.repeatMode) { Player.REPEAT_MODE_ONE -> "This song"; Player.REPEAT_MODE_ALL -> "All"; else -> "Off" }
                add(OldChoice("Repeat", again, on = c.repeatMode != Player.REPEAT_MODE_OFF, keepOpen = true) { c.cycleRepeatMode() })
            }
            p.more.filter { it.icon in sound }.forEach { add(row(it)) }
            p.onCast?.let { add(OldChoice("Play somewhere else", line = true, onClick = it)) }
        },
        "View" to buildList {
            TABS.forEachIndexed { i, (_, name) -> add(OldChoice(name, on = desk.tab == i && !desk.big) { desk.big = false; desk.set(tab = i) }) }
            add(OldChoice("Monitor, whole window", on = desk.big, line = true) { desk.big = !desk.big })
            add(OldChoice("Visuals, whole screen", onClick = ways.onVisuals))
            add(OldChoice("Queue", line = true) { desk.queue = true })
            add(OldChoice("Skins", onClick = ways.onSkins))
        },
    )
}

private val TABS = listOf(OldIcons.picture to "Picture", OldIcons.monitor to "Monitor", OldIcons.words to "Lyrics", OldIcons.about to "About")

@Composable
private fun Tools(p: PhonePlayer, desk: Desk, ways: DesktopWays, low: Boolean) = Row(Modifier.fillMaxWidth().height(if (low) 30.dp else 46.dp).padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
    Tool(OldIcons.queue, "Queue", low) { desk.queue = true }
    Tool(OldIcons.lyrics, "Lyrics", low) { desk.big = false; desk.set(tab = LYRICS) }
    Tool(OldIcons.equalizer, "Equalizer", low) { p.more.firstOrNull { it.icon == Icons.Default.Equalizer }?.onClick?.invoke() }
    p.onCast?.let { Tool(OldIcons.cast, "Cast", low, onClick = it) }
    Tool(OldIcons.skins, "Skins", low, onClick = ways.onSkins)
}

@Composable
private fun RowScope.Tool(icon: OldIcon, name: String, low: Boolean, onClick: () -> Unit) = Column(
    Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
) {
    OldImage(icon, if (low) Modifier.semantics { contentDescription = name } else Modifier)
    if (!low) Words(name, Modifier.padding(top = 2.dp))
}

@Composable
private fun Panes(p: PhonePlayer, c: PlaybackCoordinator, scene: SkinScene, clock: SkinClock, desk: Desk, covers: List<String>, modifier: Modifier) = BoxWithConstraints(modifier) {
    val icons = maxWidth >= 326.dp
    Column(Modifier.fillMaxSize()) {
        OldTabs(TABS, desk.tab, icons) { desk.set(tab = it) }
        OldPage(Modifier.weight(1f).fillMaxWidth()) {
            when (desk.tab) {
                MONITOR -> MonitorPane(scene.look, covers, desk.show, { desk.set(show = it) }, c.isPlaying, p.casting, clock) { desk.big = true }
                LYRICS -> LyricsPane(p.lyrics, p.positionMs) { c.seekTo(it) }
                ABOUT -> AboutPane(p.item.title, scene.artist, p.facts, OldText.clock(if (p.durationMs > 0) p.durationMs else -1))
                else -> PicturePane(p.item.artworkUrl, desk.colours, { desk.set(colours = it) }, p.liked, p.onLike)
            }
        }
    }
}

/** the song in three fields. the first opens what's next, like a drawer */
@Composable
private fun Fields(p: PhonePlayer, scene: SkinScene, low: Boolean, onList: () -> Unit, onPlaced: (LayoutCoordinates) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Field("Track:", OldIcons.song, p.item.title, bold = true, modifier = Modifier.onGloballyPositioned(onPlaced), onArrow = onList)
    val album = p.facts.album ?: MissingPlays.line(p.item).substringAfter(" · ", "").takeIf { it.isNotBlank() }
    if (scene.artist.isNotBlank()) Field("Artist:", OldIcons.artist, if (low && album != null) "${scene.artist}, $album" else scene.artist)
    if (album != null && !(low && scene.artist.isNotBlank())) Field("Album:", OldIcons.album, album + p.facts.year?.let { " ($it)" }.orEmpty())
}

@Composable
private fun Field(label: String, icon: OldIcon, text: String, bold: Boolean = false, modifier: Modifier = Modifier, onArrow: (() -> Unit)? = null) = Row(modifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.CenterVertically) {
    val o = LocalOld.current
    Words(label, Modifier.width(47.dp))
    Row(
        Modifier.weight(1f).fillMaxHeight().sunken()
            .then(if (onArrow == null) Modifier else Modifier.tapOnly("What's next", onArrow)).padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OldImage(icon, Modifier.padding(horizontal = 4.dp))
        Words(text, Modifier.weight(1f), bold = bold, color = o.paperInk)
        if (onArrow != null) OldKey("What's next", Modifier.width(20.dp).fillMaxHeight(), onClick = onArrow) { Down() }
    }
}

/** what's next, dropped out of the track field: a tap plays it */
@Composable
private fun Upcoming(c: PlaybackCoordinator, p: PhonePlayer, field: Offset, onDone: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val o = LocalOld.current
    val songs = QueueText.after(c.queue, p.item).take(100)
    val top = with(LocalDensity.current) { field.y.toDp() }
    val up = top > maxHeight / 2
    Box(
        if (up) Modifier.fillMaxWidth().height(top).padding(start = 47.dp) else Modifier.fillMaxWidth().padding(start = 47.dp + with(LocalDensity.current) { field.x.toDp() }, top = top + 26.dp),
        contentAlignment = if (up) Alignment.BottomStart else Alignment.TopStart,
    ) {
        LazyColumn(Modifier.takesRemote().fillMaxWidth().heightIn(max = 250.dp).background(o.paperInk).padding(1.dp).background(o.paper)) {
            if (songs.isEmpty()) item { Words("Nothing comes after this one", Modifier.padding(8.dp), color = o.paperInk) }
            items(songs) { song ->
                Row(
                    Modifier.fillMaxWidth().height(27.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Play it") { onDone(); c.playFromQueue(song.row) }.padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OldImage(OldIcons.song)
                    Words(song.title, Modifier.weight(1f, fill = false), color = o.paperInk)
                    Words(song.subtitle.substringBefore(" · "), Modifier.weight(0.7f, fill = false), color = o.shade)
                }
            }
        }
    }
}

/** the queue is the app's own, with everything it can do, in a window of this one's kind */
@Composable
private fun QueueWindow(real: Density, onClose: () -> Unit, queue: @Composable () -> Unit) = Box(Modifier.fillMaxSize().padding(top = 26.dp, start = 6.dp, end = 6.dp, bottom = 6.dp)) {
    Column(Modifier.fillMaxSize().raised().tapOnly().takesRemote().padding(4.dp)) {
        OldTitle("Queue", OldIcons.song) { if (!LocalIsTv.current) OldTitleKey('x', "Close the queue", onClose) }
        Box(Modifier.padding(top = 4.dp).weight(1f).fillMaxWidth().sunken(Color(0xFF0B0C12)).padding(2.dp)) {
            CompositionLocalProvider(LocalDensity provides real) { queue() }
        }
    }
}

@Composable
private fun LeaveBox(onNo: () -> Unit, onYes: () -> Unit) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Column(Modifier.width(280.dp).raised().takesRemote().padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        OldTitle("SoulSync", null) { OldTitleKey('x', "Stay", onNo) }
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            OldImage(OldIcons.monitor)
            Words("Do you want to leave 1995 and go back to the usual player?", lines = 4)
        }
        Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OldKey("Yes", Modifier.width(80.dp).height(30.dp), onClick = onYes) { Words("Yes") }
            OldKey("No", Modifier.width(80.dp).height(30.dp), onClick = onNo) { Words("No", bold = true) }
        }
    }
}

@Composable
private fun Keys(c: PlaybackCoordinator, p: PhonePlayer, spoken: Boolean, high: Int) {
    val feel = rememberFeel()
    val room = roomHere() != null
    Row(Modifier.fillMaxWidth().height(high.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        if (spoken) OldKey("Start over", Modifier.weight(0.75f).fillMaxHeight(), onClick = { feel.tick(); c.startOverAudio() }) { OldImage(OldIcons.startover) }
        // a room has one order for everyone. a tap says so
        else OldKey("Shuffle", Modifier.weight(0.75f).fillMaxHeight(), on = c.shuffleEnabled, faint = room, onClick = { feel.tick(); c.toggleShuffle() }) { OldImage(OldIcons.mix) }
        OldKey("Previous", Modifier.weight(1f).fillMaxHeight(), onClick = { feel.tick(); c.skipPrevious() }) { OldImage(OldIcons.previous) }
        OldKey(if (c.isPlaying) "Pause" else "Play", Modifier.weight(1.5f).fillMaxHeight().playKey(), onClick = { feel.tick(); c.togglePlayPause() }) { OldImage(if (c.isPlaying) OldIcons.pause else OldIcons.play) }
        OldKey("Next", Modifier.weight(1f).fillMaxHeight(), onClick = { feel.tick(); c.skipNext() }) { OldImage(OldIcons.next) }
        if (spoken) OldKey("Speed", Modifier.weight(0.75f).fillMaxHeight(), onClick = { feel.tick(); c.cycleSpeed() }) { Words(p.speed, bold = true) }
        else OldKey("Repeat", Modifier.weight(0.75f).fillMaxHeight(), on = c.repeatMode != Player.REPEAT_MODE_OFF, faint = room, onClick = { feel.tick(); c.cycleRepeatMode() }) {
            OldImage(if (c.repeatMode == Player.REPEAT_MODE_ONE) OldIcons.again1 else OldIcons.again)
        }
    }
}

@Composable
private fun Status(c: PlaybackCoordinator, p: PhonePlayer, modifier: Modifier) = Row(modifier.fillMaxWidth().height(23.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
    val at = AudioQueueEdit.currentIndex(c.queue, p.item)
    Cell(Modifier.weight(1f)) {
        OldImage(if (c.isPlaying) OldIcons.run else OldIcons.rest)
        Words(if (!c.isPlaying) "Paused" else if (at >= 0 && c.queue.size > 1) "Track ${at + 1} of ${c.queue.size}" else "Playing")
    }
    p.sleep?.let { Cell(Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Change the sleep timer", onClick = p.onSleep)) { OldImage(OldIcons.moon); Words(it) } }
    roomHere()?.let { room -> Cell(Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Open the listening party") { net.ssync.app.player.together.ListenTogether.open = true }) { OldImage(OldIcons.people); Words(RoomText.who(room.party)) } }
    OldText.sound(p.facts.quality)?.let { Cell(Modifier) { Lamp(c.isPlaying); Words(it) } }
}

@Composable
private fun Cell(modifier: Modifier, content: @Composable RowScope.() -> Unit) = Row(modifier.fillMaxHeight().hollow().padding(horizontal = 7.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically, content)
