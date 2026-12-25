package net.ssync.app.player

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ResolvedLink

/**
 * paste a link, anywhere (the server's links wave): a music link shared to
 * the app (spotify, apple music, tidal, youtube, song.link, the pixel's now
 * playing share) or typed in search resolves to what it is, whether it's in
 * the library, and what you can do: play it, open it, add it to the
 * wishlist, download it now.
 */
internal object MusicLinks {
    private val URL = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val SPOTIFY_URI = Regex("""spotify:(track|album|artist|playlist):[A-Za-z0-9]+""")

    /** the hosts the server resolves: a link to anything else isn't music */
    private val HOSTS = listOf(
        "spotify.com", "spotify.link", "music.apple.com", "itunes.apple.com", "tidal.com", "qobuz.com",
        "deezer.com", "deezer.page.link", "dzr.page.link", "youtube.com", "youtu.be", "music.youtube.com",
        "soundcloud.com", "bandcamp.com", "musicbrainz.org", "discogs.com", "song.link", "album.link",
        "odesli.co", "lnk.to",
    )

    /** the first music link in shared or typed text, else null */
    fun find(text: String?): String? {
        if (text.isNullOrBlank()) return null
        SPOTIFY_URI.find(text)?.let { return it.value }
        for (m in URL.findAll(text)) {
            val url = m.value.trimEnd('.', ',', ')', ']', '!', '?', ';', ':')
            if (isMusicHost(url)) return url
        }
        return null
    }

    /** the whole query is a link (a link typed with words around it is a search) */
    fun isLinkQuery(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty() || q.any { it.isWhitespace() }) return false
        return find(q) == q || find(q) == q.trimEnd('.', ',', ')', ']', '!', '?', ';', ':')
    }

    private fun isMusicHost(url: String): Boolean {
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').lowercase()
        return HOSTS.any { host == it || host.endsWith(".$it") }
    }

    /** "Spotify" for the badge */
    fun serviceName(raw: String?): String? = when (val source = raw?.substringBefore(':')?.trim()?.lowercase()) {
        null, "" -> null
        "spotify" -> "Spotify"
        "apple", "applemusic", "apple_music", "itunes" -> "Apple Music"
        "tidal" -> "Tidal"
        "qobuz" -> "Qobuz"
        "deezer" -> "Deezer"
        "youtube", "youtube_music", "ytmusic" -> "YouTube"
        "soundcloud" -> "SoundCloud"
        "bandcamp" -> "Bandcamp"
        "musicbrainz" -> "MusicBrainz"
        "discogs" -> "Discogs"
        "songlink" -> "song.link"
        else -> source.replaceFirstChar { it.uppercase() }
    }

    /** an album that's here plays from its page's owned songs; a song plays by itself */
    fun playsAlbum(link: ResolvedLink): Boolean =
        link.actions.playNow && link.library.trackId == null && link.library.albumId != null

    /** "In your library" / "3 of 12 songs here" / "Not in your library" */
    fun ownership(link: ResolvedLink): String {
        val lib = link.library
        return when {
            link.kind == "album" && lib.inLibrary && lib.totalTracks > lib.ownedTracks ->
                "${lib.ownedTracks} of ${lib.totalTracks} songs here"
            lib.inLibrary -> "In your library"
            else -> "Not in your library"
        }
    }

    fun kindLabel(kind: String?): String = when (kind) {
        "track" -> "Song"
        "album" -> "Album"
        "artist" -> "Artist"
        "playlist" -> "Playlist"
        else -> "Link"
    }
}

/** a link shared to the app, waiting for the player to show it */
internal object SharedLinkInbox {
    private val _pending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = _pending

    enum class Took { NOT_A_SHARE, NO_MUSIC_LINK, TAKEN }

    /**
     * an ACTION_SEND with text. reopening the app from recents hands the old
     * share back (FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY): that's not a new share
     */
    fun take(intent: Intent?): Took {
        if (intent?.action != Intent.ACTION_SEND) return Took.NOT_A_SHARE
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return Took.NOT_A_SHARE
        val text = listOfNotNull(
            intent.getStringExtra(Intent.EXTRA_TEXT),
            intent.getStringExtra(Intent.EXTRA_SUBJECT),
        ).joinToString(" ")
        val link = MusicLinks.find(text) ?: return Took.NO_MUSIC_LINK
        _pending.value = link
        return Took.TAKEN
    }

    fun clear() {
        _pending.value = null
    }
}

/** what the card is doing: resolving, the answer, or why not */
private sealed interface LinkState {
    data object Loading : LinkState
    data class Ready(val link: ResolvedLink) : LinkState
    data class Failed(val why: String) : LinkState
}

/**
 * the resolved link: art, title, artist, where it came from, whether it's
 * here, and the actions it allows. tv: the first action takes focus, one stop each.
 */
@Composable
internal fun PastedLinkCard(
    url: String,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onDone: () -> Unit = {},
    focusFirst: Boolean = false,
) {
    var state by remember(url) { mutableStateOf<LinkState>(LinkState.Loading) }
    var note by remember(url) { mutableStateOf<String?>(null) }
    var busy by remember(url) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(url, api.baseUrl) {
        state = LinkState.Loading
        state = when (val res = api.resolveLink(url)) {
            is MusicApiResult.Success -> when {
                res.data == null -> LinkState.Failed("This server doesn't read links yet. Update SoulSync to use them.")
                !res.data!!.available -> LinkState.Failed(res.data!!.error ?: "Couldn't read that link.")
                else -> LinkState.Ready(res.data!!)
            }
            is MusicApiResult.Error -> LinkState.Failed(res.message)
            else -> LinkState.Failed("Couldn't reach SoulSync.")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (val s = state) {
            LinkState.Loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = SoulSyncColors.AccentLight)
                Text("Reading the link...", color = SoulSyncColors.TextSoft, fontSize = 14.sp)
            }
            is LinkState.Failed -> Text(s.why, color = SoulSyncColors.TextSoft, fontSize = 14.sp)
            is LinkState.Ready -> LinkBody(s.link, api)
        }
        val ready = (state as? LinkState.Ready)?.link
        if (ready != null) {
            val first = remember { FocusRequester() }
            val actions = buildList<Pair<String, () -> Unit>> {
                val lib = ready.library
                if (ready.actions.playNow && lib.trackId != null) {
                    add("Play" to {
                        coordinator.playAudio(
                            ActivePlayable(
                                itemType = "track",
                                itemId = lib.trackId.toString(),
                                title = ready.title,
                                subtitle = ready.artist.ifBlank { "Unknown Artist" },
                                artworkUrl = lib.albumId?.let { api.artwork.albumArtwork(it) } ?: ready.imageUrl,
                                streamUrl = api.streamUrl("track", lib.trackId.toString()),
                                parentId = lib.albumId?.toString(),
                            ),
                        )
                        onDone()
                    })
                }
                val albumId = lib.albumId
                val artistId = lib.artistId
                if (MusicLinks.playsAlbum(ready) && albumId != null) {
                    add("Play" to {
                        scope.launch {
                            val det = (api.fetchAlbumDetail(albumId, resolve = false) as? MusicApiResult.Success)?.data
                            val cover = det?.let { api.artwork.resolve(it.imageUrl) } ?: api.artwork.albumArtwork(albumId)
                            val songs = det?.tracks.orEmpty().filter { it.isOwned }.map { t ->
                                ActivePlayable(
                                    itemType = "track",
                                    itemId = t.id.toString(),
                                    title = t.title,
                                    subtitle = det?.primaryArtist?.name ?: ready.artist,
                                    artworkUrl = cover,
                                    streamUrl = api.streamUrl("track", t.id.toString()),
                                    parentId = albumId.toString(),
                                )
                            }
                            if (songs.isEmpty()) {
                                note = "Couldn't load the album's songs"
                            } else {
                                coordinator.playAudio(songs.first(), songs.drop(1))
                                onDone()
                            }
                        }
                    })
                }
                if (ready.actions.openAlbum && albumId != null) {
                    add("Open album" to { onNavigate(PlayerDestination.AlbumDetail(albumId)); onDone() })
                }
                if (ready.actions.openArtist && artistId != null) {
                    add("Open artist" to { onNavigate(PlayerDestination.ArtistDetail(artistId)); onDone() })
                }
                fun queue(action: String) {
                    if (busy != null) return
                    busy = action
                    scope.launch {
                        val res = api.linkAction(url, action)
                        busy = null
                        note = when (res) {
                            is MusicApiResult.Success -> LinkCopy.queued(action, res.data.added, res.data.updated, res.data.total)
                            is MusicApiResult.Error -> res.message
                            else -> "Couldn't reach SoulSync."
                        }
                    }
                }
                if (ready.actions.wishlist) add((if (busy == "wishlist") "Adding..." else "Add to wishlist") to { queue("wishlist") })
                if (ready.actions.downloadNow) add((if (busy == "download") "Starting..." else "Download now") to { queue("download") })
            }
            if (actions.isNotEmpty()) {
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(actions.size) { i ->
                        val (label, run) = actions[i]
                        Box(if (i == 0) Modifier.focusRequester(first) else Modifier) {
                            LyricsPill(label = label, on = i == 0, onClick = run)
                        }
                    }
                }
                if (focusFirst) LaunchedEffect(ready) { runCatching { first.requestFocus() } }
            }
        }
        note?.let { Text(it, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp) }
    }
}

/** the words after an add or a download */
internal object LinkCopy {
    fun queued(action: String, added: Int, updated: Int, total: Int): String {
        val songs = if (total == 1) "the song" else "$total songs"
        return when {
            action == "download" && added + updated > 0 -> "Downloading $songs now"
            action == "download" -> "Already on its way"
            added > 0 && added == total -> "Added $songs to your wishlist"
            added > 0 -> "Added $added of $total to your wishlist"
            else -> "Already on your wishlist"
        }
    }
}

@Composable
private fun LinkBody(link: ResolvedLink, api: PlayerApiClient) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(10.dp))) {
            val art = link.library.albumId?.let { api.artwork.albumArtwork(it) } ?: link.imageUrl
            SoulSyncArtwork(url = art, contentDescription = link.title, fallbackIcon = Icons.Default.MusicNote, modifier = Modifier.size(72.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.widthIn(max = 560.dp)) {
            Text(
                listOfNotNull(MusicLinks.kindLabel(link.kind), MusicLinks.serviceName(link.resolvedVia ?: link.source)?.let { "from $it" })
                    .joinToString(" "),
                color = SoulSyncColors.AccentLight,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(link.title.ifBlank { "Untitled" }, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (link.artist.isNotBlank() && link.kind != "artist") {
                Text(link.artist, color = SoulSyncColors.TextSoft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(MusicLinks.ownership(link), color = if (link.library.inLibrary) SoulSyncColors.AccentLight else SoulSyncColors.TextSecondary, fontSize = 12.sp)
        }
    }
}

/** a link shared to the app: the card in a dialog over whatever's open */
@Composable
internal fun SharedLinkDialog(
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
) {
    val url by SharedLinkInbox.pending.collectAsState()
    val link = url ?: return
    Dialog(onDismissRequest = { SharedLinkInbox.clear() }) {
        Box(
            Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF12151F))
                .padding(6.dp),
        ) {
            PastedLinkCard(
                url = link,
                api = api,
                coordinator = coordinator,
                onNavigate = onNavigate,
                onDone = { SharedLinkInbox.clear() },
                focusFirst = true,
            )
        }
    }
}

