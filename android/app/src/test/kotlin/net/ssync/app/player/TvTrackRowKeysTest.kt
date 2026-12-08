package net.ssync.app.player

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * a track row on a tv is one stop, and its like and ⋯ are reachable: Right
 * from the row walks into them, Left from the first walks back, Right on the
 * last stays put, Menu opens the ⋯. the buttons sat inside the row, where
 * the remote's focus search never looks (Boulder: "cant access any of the
 * buttons like likeing or the '...' on any track row").
 */
class TvTrackRowKeysTest {

    @Test
    fun rightFromTheRowWalksIntoItsActions() {
        assertEquals(TrackRowKey.ToActions, TvTrackRowKeys.onRow(Key.DirectionRight, selfFocused = true, hasActions = true, hasMenu = true))
    }

    @Test
    fun aRowWithoutActionsLetsRightGoOn() {
        assertEquals(TrackRowKey.None, TvTrackRowKeys.onRow(Key.DirectionRight, selfFocused = true, hasActions = false, hasMenu = true))
    }

    @Test
    fun keysOnAButtonInsideTheRowAreTheButtons() {
        // the row hears its buttons' keys first (preview): it must not steal them
        assertEquals(TrackRowKey.None, TvTrackRowKeys.onRow(Key.DirectionRight, selfFocused = false, hasActions = true, hasMenu = true))
        assertEquals(TrackRowKey.None, TvTrackRowKeys.onRow(Key.Menu, selfFocused = false, hasActions = true, hasMenu = true))
    }

    @Test
    fun upAndDownStayRowToRow() {
        for (k in listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionCenter)) {
            assertEquals(k.toString(), TrackRowKey.None, TvTrackRowKeys.onRow(k, selfFocused = true, hasActions = true, hasMenu = true))
        }
    }

    @Test
    fun menuOpensTheSameActionsAsTheDots() {
        assertEquals(TrackRowKey.Menu, TvTrackRowKeys.onRow(Key.Menu, selfFocused = true, hasActions = true, hasMenu = true))
        assertEquals(TrackRowKey.None, TvTrackRowKeys.onRow(Key.Menu, selfFocused = true, hasActions = true, hasMenu = false))
    }

    @Test
    fun leftFromTheFirstActionGoesBackToTheRow() {
        assertEquals(TrackRowKey.ToRow, TvTrackRowKeys.onAction(Key.DirectionLeft, isFirst = true, isLast = false))
        // the second one walks left to the first like any row of buttons
        assertEquals(TrackRowKey.None, TvTrackRowKeys.onAction(Key.DirectionLeft, isFirst = false, isLast = true))
    }

    @Test
    fun rightOnTheLastActionStaysPut() {
        assertEquals(TrackRowKey.Stay, TvTrackRowKeys.onAction(Key.DirectionRight, isFirst = false, isLast = true))
        assertEquals(TrackRowKey.None, TvTrackRowKeys.onAction(Key.DirectionRight, isFirst = true, isLast = false))
    }

    @Test
    fun everyMusicTrackRowHandsTheRemoteItsButtons() {
        val dir = listOf(File("src/main/kotlin/net/ssync/app/player"), File("app/src/main/kotlin/net/ssync/app/player"))
            .first { it.isDirectory }
        fun body(file: String, start: String, end: String): String {
            val s = File(dir, file).readText()
            return s.substringAfter(start).substringBefore(end)
        }
        val rows = mapOf(
            "MusicTrackRow (tracks tab, playlists, mixes, liked)" to body("MusicScreens.kt", "private fun MusicTrackRow(", "private fun PlaylistListRow("),
            "album page songs" to body("CinemaMusicDetailScreens.kt", "// 3. Track Rows", "album-server-reviews"),
            "artist page popular tracks" to body("CinemaMusicDetailScreens.kt", "itemsIndexed(topTracks.take(8)", "// 4. Discography Rails"),
            "search songs" to body("GuideWatchlistWatchingScreens.kt", "private fun SearchSongRow(", "private data class SearchTopCandidate("),
        )
        rows.forEach { (name, src) ->
            assertTrue("$name: the row hands Right to its buttons", src.contains(".tvTrackRow("))
            assertTrue("$name: its buttons know their row", src.contains("LocalTvTrackRow provides"))
        }
        val icons = body("MusicTrackActions.kt", "internal fun TrackRowActionIcons(", "\n}\n")
        assertTrue("the heart is the first action", icons.contains("tvRowAction(first = true"))
        assertTrue("the ⋯ is the last action", icons.contains("tvRowAction(first = false, last = true)"))
    }
}
