package net.ssync.app.player

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import net.ssync.pairing.ui.LocalIsTv

/**
 * what a page holds on to while you're on a page it opened: its tab, its
 * filter, what it had loaded. a page is built anew when you come back to it,
 * and it started over: an album opened from the Albums tab came back to
 * For you, at the top.
 */
internal class KeptPage {
    private class Thing(val of: List<Any?>, val value: Any)

    private val things = HashMap<String, Thing>()

    /** the one from before, or a new one when there's none or it was another [of]'s */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(name: String, of: List<Any?>, make: () -> T): T {
        things[name]?.let { if (it.of == of) return it.value as T }
        return make().also { things[name] = Thing(of, it) }
    }
}

/** null: nobody keeps this page, everything is made fresh */
internal val LocalKeptPage = staticCompositionLocalOf<KeptPage?> { null }

/**
 * remember, and still there when you come Back to the page. [name] is its own
 * on the page, [of] is what it belongs to (a server, an album).
 */
@Composable
internal fun <T : Any> rememberKept(name: String, vararg of: Any?, make: () -> T): T {
    val page = LocalKeptPage.current
    return remember(page, name, *of) { page?.get(name, of.toList(), make) ?: make() }
}

/** a list that is where you left it. [name] is its own on the page */
@Composable
internal fun keptList(name: String): LazyListState = rememberKept("list-$name") { LazyListState() }

@Composable
internal fun keptGrid(name: String): LazyGridState = rememberKept("grid-$name") { LazyGridState() }

/**
 * the pages under the one on screen. what they keep goes when they're left
 * for good, and a page opened anew starts at its top.
 *
 * [places] keeps every list's scroll by itself. a tv has none: there a page
 * comes back to the card you left (TvFocusMemory), and one that isn't on
 * screen yet couldn't take the focus.
 */
internal class PageMemory(private val places: SaveableStateHolder?) {
    private val ids = HashMap<PlayerDestination, String>()
    private val pages = HashMap<PlayerDestination, KeptPage>()

    /** the same page has the same id (also after android built the screen anew), two pages never do */
    internal fun id(page: PlayerDestination): String = ids.getOrPut(page) {
        val id = "${page.javaClass.simpleName}-${page.hashCode()}"
        if (id in ids.values) "$id-${ids.size}" else id
    }

    internal fun page(page: PlayerDestination): KeptPage = pages.getOrPut(page) { KeptPage() }

    /** [page] is about to be opened, or was closed */
    fun forget(page: PlayerDestination) {
        pages.remove(page)
        ids[page]?.let { places?.removeState(it) }
    }

    /** another profile, or another server */
    fun forgetAll() {
        (ids.keys + pages.keys).forEach { forget(it) }
    }

    /** the way back now: everything not on it was closed */
    fun keepOnly(wayBack: List<PlayerDestination>) {
        pages.keys.filter { it !in wayBack }.forEach { forget(it) }
    }

    @Composable
    fun Page(page: PlayerDestination, content: @Composable () -> Unit) {
        // held on to here: a page on its way out was forgotten already
        val id = remember(page) { id(page) }
        val kept = remember(page) { page(page) }
        CompositionLocalProvider(LocalKeptPage provides kept) {
            CompositionLocalProvider(LocalCardReturn provides rememberCardReturn()) {
                if (places == null) content() else places.SaveableStateProvider(id, content)
            }
        }
    }
}

/**
 * tv: the card a page was left from, so Back puts the focus on it again.
 * its lists have to be kept too ([rememberKept]), a card off the screen can't
 * take the focus. a phone has none, there the scroll is the place.
 */
internal class CardReturn(internal val back: String?, private val keep: (String) -> Unit) {
    internal val focus = FocusRequester()
    private var on: String? = null

    private val since = keys

    /** a key was pressed: the focus is yours, it isn't moved any more */
    internal val acted: Boolean get() = keys != since

    internal val isBack: Boolean get() = on == back

    internal fun focusChanged(card: String, has: Boolean) {
        if (has) {
            on = card
            keep(card)
        } else if (on == card) {
            on = null
        }
    }

    companion object {
        /** the keys pressed on a page so far, counted by the shell */
        var keys = 0
    }
}

internal val LocalCardReturn = staticCompositionLocalOf<CardReturn?> { null }

@Composable
internal fun rememberCardReturn(): CardReturn? {
    if (!LocalIsTv.current) return null
    val left = rememberKept("card") { arrayOfNulls<String>(1) }
    val cards = remember(left) { CardReturn(left[0]) { left[0] = it } }
    if (cards.back != null) FocusOnOpen(cards, cards.focus, holds = { cards.isBack }, userActed = { cards.acted })
    return cards
}

/** a card Back can come to, and Right out of the sidebar. [id] is its own on the page */
@Composable
internal fun Modifier.keptCard(id: String): Modifier {
    val cards = LocalCardReturn.current ?: return this
    val own = remember(id) { FocusRequester() }
    val watched = focusRequester(own).onFocusChanged {
        cards.focusChanged(id, it.hasFocus)
        TvReturnFocus.cardFocus(own, it.hasFocus)
    }
    return if (cards.back == id) watched.focusRequester(cards.focus) else watched
}
