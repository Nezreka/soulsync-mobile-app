package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MusicSortsTest {
    @Test
    fun `the pill cycles round and wraps`() {
        assertEquals("title", MusicSorts.next(MusicSorts.ALBUMS, "added"))
        assertEquals("added", MusicSorts.next(MusicSorts.ALBUMS, "year_asc"))
        assertEquals("added", MusicSorts.next(MusicSorts.ALBUMS, "nonsense"))
        assertEquals("Most albums", MusicSorts.label(MusicSorts.ARTISTS, "albums"))
        assertEquals("A to Z", MusicSorts.label(MusicSorts.ARTISTS, "nonsense"))
    }

    @Test
    fun `the first option is what the page loaded before sorting existed`() {
        assertEquals("added", MusicSorts.ALBUMS.first().key)
        assertEquals("name", MusicSorts.ARTISTS.first().key)
        assertEquals("title", MusicSorts.SONGS.first().key)
    }

    @Test
    fun `every key is one the server knows`() {
        // the server falls back to its default on an unknown key, so a typo would sort silently wrong
        val root = File("../../../SoulSync").takeIf { it.isDirectory } ?: return
        val q = File(root, "core/library2/queries.py").readText()
        val ar = File(root, "core/library2/artist_reader.py").readText()
        MusicSorts.ALBUMS.forEach { assertTrue(it.key, q.contains("\"${it.key}\":") || q.contains("[\"${it.key}\"]")) }
        MusicSorts.SONGS.forEach { assertTrue(it.key, q.contains("\"${it.key}\":")) }
        MusicSorts.ARTISTS.forEach { assertTrue(it.key, ar.contains("\"${it.key}\":")) }
    }
}
