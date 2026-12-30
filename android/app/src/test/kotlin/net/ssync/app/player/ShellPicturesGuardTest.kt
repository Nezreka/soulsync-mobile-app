package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * a panel drawn above the shell's picture loader closes the app the moment it
 * shows a cover or a face. sharing a link to the app did that, and so did
 * listen together.
 */
class ShellPicturesGuardTest {
    private val shell = File("src/main/kotlin/net/ssync/app/player/PlayerShell.kt").readText().replace("\r\n", "\n")

    @Test
    fun `no panel is drawn before the picture loader is there`() {
        val start = shell.indexOf("\nfun PlayerShell(")
        val loader = shell.indexOf("LocalSoulSyncImageLoader provides imageLoader", start)
        assertTrue(start > 0 && loader > start)
        val early = Regex("""\n\s+(?:[a-z]+\.)*([A-Z]\w*(?:Sheets?|Dialog|Panel|Picker|Menu|Card))\(""")
            .findAll(shell.substring(start, loader)).map { it.groupValues[1] }.toList()
        assertEquals(emptyList<String>(), early)
        for (panel in listOf("SharedLinkDialog(homeApi", "ListenTogetherSheets(homeApi")) assertTrue(panel, shell.indexOf(panel) > loader)
    }

    /** a page of its own has no shell above it: asking there closed Hear on the lock screen before it listened */
    @Test
    fun `a page of its own never asks above itself for the loader`() {
        val pages = File("src/main/kotlin").walkTopDown().filter { it.name.endsWith("Activity.kt") }.toList()
        assertTrue(pages.any { it.name == "HearLockActivity.kt" })
        for (page in pages) assertFalse(page.name, page.readText().contains("LocalSoulSyncImageLoader.current"))
    }
}
