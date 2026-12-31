package net.ssync.app.player.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.app.player.FocusOnOpen
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.TvPageEdge
import net.ssync.app.player.keptGrid
import net.ssync.app.player.rememberKept
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.social.CatalogEntry
import net.ssync.player.social.Person

/** the catalog looks in names and songs too: only what this one published stays */
internal fun List<CatalogEntry>.by(owner: String): List<CatalogEntry> = filter { it.owner.trim().equals(owner.trim(), ignoreCase = true) }

/** a playlist only says its owner's name, and two people can have the same one */
internal fun List<Person>.named(owner: String): List<Person> = filter { it.name.trim().equals(owner.trim(), ignoreCase = true) }.take(3)

/** what somebody published, under the page they have when they go by the same name */
@Composable
internal fun CatalogByScreen(owner: String, api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit) {
    val tv = LocalIsTv.current
    val shelf = rememberKept("by", owner) { CatalogShelf().apply { words = owner } }
    var pages by rememberKept("pages", owner) { mutableStateOf<List<Person>>(emptyList()) }
    LaunchedEffect(shelf) { shelf.look(api) }
    LaunchedEffect(owner) { if (pages.isEmpty()) (api.social.search(owner) as? Reply.Ok)?.let { pages = it.data.named(owner) } }
    val list = shelf.found.by(owner)
    val first = remember { FocusRequester() }
    var held by remember { mutableStateOf(false) }
    var acted by remember { mutableStateOf(false) }
    if (tv && list.isNotEmpty()) FocusOnOpen("by $owner", first, holds = { held }, userActed = { acted })
    val side = if (tv) TvPageEdge else SocialSide
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (tv) 156.dp else 148.dp), state = keptGrid("by"),
        contentPadding = PaddingValues(start = side - 6.dp, end = SocialSide - 6.dp, top = if (tv) 30.dp else 6.dp, bottom = 130.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize().onFocusChanged { held = it.hasFocus }.onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown) acted = true
            false
        },
    ) {
        whole("name") {
            Column(Modifier.padding(horizontal = 6.dp).padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(owner, color = Color.White, fontSize = if (tv) 30.sp else 26.sp, lineHeight = if (tv) 36.sp else 32.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("Playlists they published", color = SoulSyncColors.TextSecondary, fontSize = 14.sp)
            }
        }
        for (p in pages) whole("page ${p.handle}") {
            // six is all that's left of the margin: the grid has the rest already
            PersonRow(p, onOpen = { onNavigate(PlayerDestination.SocialProfile(p)) }, Modifier.padding(bottom = 8.dp), under = listOf("@${p.handle}", p.bio).filter { it.isNotBlank() }.joinToString(" · "), side = 6.dp) {
                SocialButton("Their page") { onNavigate(PlayerDestination.SocialProfile(p)) }
            }
        }
        itemsIndexed(list, key = { _, e -> e.key }) { i, e ->
            CatalogCard(e, api, if (i == 0) Modifier.focusRequester(first) else Modifier) { onNavigate(PlayerDestination.CatalogPlaylist(e)) }
        }
        if (list.isEmpty()) {
            if (shelf.loading) whole("waiting") { Busy() }
            else whole("none") { SocialNote("Nothing to show", shelf.note ?: "Nothing of theirs is in the catalog right now.", Modifier.padding(6.dp)) }
        }
    }
}
