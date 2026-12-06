package net.ssync.player

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasThemeSettingTest {
    // the client's own settings: defaults are written out
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test fun `an older server's settings never send the canvas back`() {
        // a server before 3.7.2 has no canvas_theme, and refuses a save with a key it doesn't know
        val old = json.decodeFromString(PlayerSettings.serializer(), """{"accent_color":"violet"}""")
        assertNull(old.canvasTheme)
        assertFalse("canvas_theme" in json.encodeToString(PlayerSettings.serializer(), old))
    }

    @Test fun `a server that knows it gets it back`() {
        val s = json.decodeFromString(PlayerSettings.serializer(), """{"canvas_theme":"nord"}""")
        assertEquals("nord", s.canvasTheme)
        assertTrue("\"canvas_theme\":\"nord\"" in json.encodeToString(PlayerSettings.serializer(), s))
    }
}
