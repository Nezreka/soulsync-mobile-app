package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** a file saved in the wrong encoding draws "GAPLESS Â· HI-FI", and splits "artist · album" nowhere */
class SourceTextTest {
    @Test
    fun `no garbled characters in the app's text`() {
        val root = listOf("src/main/kotlin", "app/src/main/kotlin").map(::File).first { it.isDirectory }
        val files = root.walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(files.size > 100)
        val garbled = Regex("\u00C2[\u00A0-\u00BF]|\u00E2\u20AC")
        assertEquals(emptyList<String>(), files.filter { garbled.containsMatchIn(it.readText()) }.map { it.name })
    }
}
