package net.ssync.player

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareLinksTest {
    @Test fun aLinkIsToALibraryTitle() {
        assertEquals(ShareLinkAsk("movie", "12"), ShareLinks.ask("movie", "12"))
        assertEquals(ShareLinkAsk("season", "7", 2), ShareLinks.season(7, 2))
        // a youtube video, a podcast, and a title with no library id
        assertNull(ShareLinks.ask("youtube", "dQw4w9WgXcQ"))
        assertNull(ShareLinks.ask("audiobook", "3"))
        assertNull(ShareLinks.ask("movie", "tmdb:603"))
        assertNull(ShareLinks.ask("movie", ""))
    }

    @Test fun theServerSaysWhoMay() {
        assertEquals(true, ShareLinks.allowed(MusicApiResult.Success(Unit)))
        assertEquals(false, ShareLinks.allowed(MusicApiResult.Error("Server returned HTTP 403")))
        assertEquals(false, ShareLinks.allowed(MusicApiResult.Error("Server returned HTTP 404")))
        // offline or busy: not known, ask again
        assertNull(ShareLinks.allowed(MusicApiResult.Error("timeout")))
        assertNull(ShareLinks.allowed(MusicApiResult.Error("Server returned HTTP 503")))
    }

    @Test fun theWarningsFollowTheAddress() {
        val json = Json { ignoreUnknownKeys = true }
        fun made(more: String) = json.decodeFromString<ShareLinkMade>(
            """{"success":true,"link":{"id":4,"title":"Heat","subtitle":"1995","kind":"movie"},"url":"https://a/share/x"$more}""",
        )
        val outside = made(""","reach":"anywhere","no_login":false""")
        assertEquals("Heat", outside.link.title)
        assertTrue(ShareLinks.warnings(outside).isEmpty())
        assertEquals(1, ShareLinks.warnings(made(""","reach":"home"""")).size)
        val open = ShareLinks.warnings(made(""","reach":"maybe","no_login":true"""))
        assertEquals(2, open.size)
        assertFalse(open.any { it.first.contains("home network") })
        // a party's isn't used up by anyone
        val said = { once: Boolean -> ShareLinks.warnings(made(""","reach":"maybe""""), once).single().second }
        assertTrue("only Play does" in said(true))
        assertFalse("use it up" in said(false))
    }
}
