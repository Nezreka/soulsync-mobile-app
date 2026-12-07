package net.ssync.player

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YoutubeTitlesSettingTest {
    // the client's own settings: defaults are written out
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test fun `an older server never gets the key back`() {
        // before 3.7.3 there's no show_youtube_titles, and a save with an unknown key is refused
        val old = json.decodeFromString(PlayerSettings.serializer(), """{"show_year_on_cards":true}""")
        assertNull(old.showYoutubeTitles)
        assertFalse("show_youtube_titles" in json.encodeToString(PlayerSettings.serializer(), old))
    }

    @Test fun `a newer server's choice round trips`() {
        val off = json.decodeFromString(PlayerSettings.serializer(), """{"show_youtube_titles":false}""")
        assertEquals(false, off.showYoutubeTitles)
        assertTrue("\"show_youtube_titles\":false" in json.encodeToString(PlayerSettings.serializer(), off))
    }
}
