package net.ssync.player

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** home's stored copy is read while the logo is up, and never outlives a profile switch */
class HomeReadAheadTest {
    private val dir = Files.createTempDirectory("home-ahead").toFile()
    private val server = "https://home.test"

    private fun snap(title: String) = HomeDiskSnapshot(
        baseUrl = server,
        catalog = VideoCatalog(movies = listOf(CatalogMovie(id = 1, title = title))),
    )

    /** the reader is done: windows won't delete or replace a file that's still open */
    private fun settled() = Thread.getAllStackTraces().keys.filter { it.name == "home-ahead" }.forEach { it.join() }

    @Test
    fun `what was read ahead is what home gets, once`() {
        HomeDiskSnapshot.write(dir, snap("One"))
        HomeDiskSnapshot.readAhead(dir)
        assertEquals("One", HomeDiskSnapshot.read(dir, server)?.catalog?.movies?.single()?.title)
        // the next read is from the disk again
        java.io.File(dir, "home_snapshot_v1.json").delete()
        assertNull(HomeDiskSnapshot.read(dir, server))
    }

    @Test
    fun `a switch of profile, or something newer, drops it`() {
        HomeDiskSnapshot.write(dir, snap("Theirs"))
        HomeDiskSnapshot.readAhead(dir)
        settled()
        HomeDiskSnapshot.clear(dir)
        assertNull(HomeDiskSnapshot.read(dir, server))

        HomeDiskSnapshot.write(dir, snap("Old"))
        HomeDiskSnapshot.readAhead(dir)
        settled()
        java.io.File(dir, "home_snapshot_v1.json").delete()
        HomeDiskSnapshot.write(dir, snap("New"))
        assertEquals("New", HomeDiskSnapshot.read(dir, server)?.catalog?.movies?.single()?.title)
    }

    @Test
    fun `another server's copy is left alone, and nothing stored is nothing`() {
        HomeDiskSnapshot.readAhead(dir)
        assertNull(HomeDiskSnapshot.read(dir, server))
        HomeDiskSnapshot.write(dir, snap("One"))
        HomeDiskSnapshot.readAhead(dir)
        assertNull(HomeDiskSnapshot.read(dir, "https://other.test"))
        assertNotNull(HomeDiskSnapshot.read(dir, server))
    }
}
