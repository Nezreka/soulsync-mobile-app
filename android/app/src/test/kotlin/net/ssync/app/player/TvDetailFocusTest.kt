package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * a tv album, artist or playlist page opens on its play button, not the
 * sidebar, and only the focused button is white, so play at rest never reads
 * as focused.
 */
class TvDetailFocusTest {

    private fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun albumArtistAndPlaylistOpenOnPlay() {
        val music = src("CinemaMusicDetailScreens.kt")
        assertTrue(music.contains("if (isTv) FocusOnOpen(albumId, albumPlayFocus, holds = { albumHeroFocused }, userActed = { albumUserActed })"))
        assertTrue(music.contains(".focusRequester(albumPlayFocus)"))
        assertTrue(music.contains("if (isTv) FocusOnOpen(artistId, artistPlayFocus, holds = { artistHeroFocused }, userActed = { artistUserActed })"))
        assertTrue(music.contains(".focusRequester(artistPlayFocus)"))
        // a key press stops the page pulling focus back
        assertTrue(music.contains("if (it.type == KeyEventType.KeyDown) albumUserActed = true; false"))
        assertTrue(music.contains("if (it.type == KeyEventType.KeyDown) artistUserActed = true; false"))
        val playlists = src("MusicScreens.kt")
        assertTrue(playlists.contains("if (isTvPage) FocusOnOpen(playlistId, playlistPlayFocus, holds = { playlistPlayFocused }, userActed = { playlistUserActed })"))
        assertTrue(playlists.contains(".focusRequester(playlistPlayFocus)"))
    }

    @Test
    fun onlyTheFocusedButtonIsWhiteOnATv() {
        val pill = src("CinemaMusicDetailScreens.kt").substringAfter("private fun CinemaMusicActionPill(").substringBefore("\n}\n")
        assertTrue(pill.contains("primary && tvLook -> SoulSyncColors.Accent"))
        assertTrue(pill.contains("focused && tvLook) TV_FOCUS_RING"))
        val hero = src("TvDetailParts.kt").substringAfter("internal fun TvHeroButton(").substringBefore("\n}\n")
        assertTrue(hero.contains("primary -> SoulSyncColors.Accent\n"))
        assertFalse(hero.contains("primary -> Color.White.copy(alpha = 0.92f)"))
        assertTrue(hero.contains("if (focused) TV_FOCUS_RING else 1.dp"))
        assertTrue(hero.contains("if (focused) TV_FOCUS_SCALE else 1f"))
        assertEquals(1.08f, TV_FOCUS_SCALE)
    }

    @Test
    fun leftFromTheFirstButtonGoesToTheSidebarAndRightComesBack() {
        val music = src("CinemaMusicDetailScreens.kt")
        // focus search from play found the page's own buttons below it, never the sidebar
        assertTrue(music.contains("onLeft = albumToSidebar,"))
        assertTrue(music.contains("onLeft = artistToSidebar,"))
        assertTrue(music.contains("TvReturnFocus.lastKey = albumReturnKey"))
        assertTrue(music.contains(".tvReturnTarget(\"artist:\$artistId\", 0, \"hero\")"))
        val shell = src("PlayerShell.kt")
        assertTrue(shell.contains("TvSidebarDoor.open = if (!isTv) null else {"))
    }

    @Test
    fun theFocusWorkStaysOutOfTheVideoHud() {
        val overlay = src("VideoPlayerOverlay.kt")
        for (name in listOf("FocusOnOpen(", "TV_FOCUS_RING", "LyricTranslationSwitch", "PlaylistQueueButton")) {
            assertFalse(name, overlay.contains(name))
        }
    }
}
