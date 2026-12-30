package net.ssync.app.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import net.ssync.player.HearRecording
import net.ssync.player.HearResult
import net.ssync.player.HearWish
import net.ssync.player.MusicApiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** the two buttons under a found song: what they start as, and what a tap makes of them */
class HearKeepingTest {
    private val here = HearResult(tier = "match", recording = HearRecording(title = "T", artist = "A"), inLibrary = true, trackId = 4, liked = false, wanted = false)
    private val elsewhere = here.copy(inLibrary = false, trackId = null)
    private val asked = mutableListOf<String>()
    private val hearts = mutableListOf<Boolean>()
    private var revoked = 0

    private fun kept(
        song: HearResult,
        like: suspend (HearResult, Boolean) -> MusicApiResult<Boolean> = { _, on -> asked += "like $on"; MusicApiResult.Success(on) },
        wish: suspend (HearResult) -> MusicApiResult<HearWish> = { asked += "wish"; MusicApiResult.Success(HearWish("added", song = HearWish.Song("T", "A", "The Album"))) },
    ) = HearKeeping(CoroutineScope(Dispatchers.Unconfined), song, like, wish, { revoked++ }, { hearts += it })

    @Test fun `a song of yours is liked and never wished for`() {
        val k = kept(here)
        assertNull(k.wanted)
        k.wish()
        k.like()
        assertEquals(true, k.liked)
        k.like()
        assertEquals(false, k.liked)
        assertEquals(listOf("like true", "like false"), asked)
        assertEquals(listOf(true, false), hearts)
    }

    @Test fun `a wish is made once and says where the song is from`() {
        val k = kept(elsewhere)
        k.wish()
        assertEquals(true, k.wanted)
        assertEquals("On your wishlist, from The Album.", k.note)
        k.wish()
        assertEquals(listOf("wish"), asked)
        // the next page that shows it knows
        assertEquals(true, k.now.wanted)
    }

    @Test fun `the server's no is the note, and the button stays`() {
        val k = kept(elsewhere, like = { _, _ -> MusicApiResult.Error("down") }, wish = { MusicApiResult.Error("SoulSync isn't sure") })
        k.wish()
        assertEquals("SoulSync isn't sure", k.note)
        assertEquals(false, k.wanted)
        k.like()
        assertEquals(false, k.liked)
        assertTrue(hearts.isEmpty())
    }

    @Test fun `a second tap while it asks is not another wish`() {
        val answer = CompletableDeferred<MusicApiResult<HearWish>>()
        val k = kept(elsewhere, wish = { asked += "wish"; answer.await() })
        k.wish()
        k.wish()
        k.like()
        assertEquals(HearKeeping.Doing.WISH, k.doing)
        assertEquals(listOf("wish"), asked)
        answer.complete(MusicApiResult.Success(HearWish("already")))
        assertNull(k.doing)
        assertEquals(true, k.wanted)
    }

    @Test fun `it came in the meantime`() {
        val k = kept(elsewhere, wish = { MusicApiResult.Success(HearWish("owned")) })
        k.wish()
        assertEquals(false, k.wanted)
        assertEquals("That one is in your library already.", k.note)
    }

    @Test fun `an older server has no buttons, an unpaired phone is told`() {
        val old = kept(here.copy(liked = null, wanted = null))
        assertFalse(old.any)
        old.like()
        old.wish()
        assertTrue(asked.isEmpty())
        kept(here, like = { _, _ -> MusicApiResult.DeviceRevoked }).like()
        assertEquals(1, revoked)
    }

    @Test fun `a likely song is somebody's guess until you say so, on both pages`() {
        fun source(name: String) = File("src/main/kotlin/net/ssync/app/player/$name.kt").readText().replace("\r\n", "\n")
        val locked = source("HearLockActivity")
        assertTrue(locked.contains("val wish = if (sure && kept != null) kept.wishButton() else null"))
        assertTrue(locked.contains("if (sure && kept != null) kept.heart() else null"))
        val page = source("HearFoundPage")
        assertTrue(page.contains("if (sure && !guest) kept.heart() else null"))
        assertTrue("the first thing asked is whether it's the song", page.contains("!sure -> HearMain(Icons.Default.Check, \"That's the song\") { sure = true }"))
        listOf(locked, page).forEach { assertTrue(it.contains("remember(result) { mutableStateOf(!result.isLikely) }")) }
    }

    @Test fun `the buttons say what they are`() {
        val yours = kept(here)
        assertEquals("Like", yours.heart()?.label)
        assertNull("a song of yours has no wish", yours.wishButton())
        val k = kept(elsewhere, wish = { MusicApiResult.Success(HearWish("wishlist")) })
        assertEquals("Add to wishlist", k.wishButton()?.label)
        assertFalse(k.wishButton()!!.rests)
        k.wishButton()!!.run()
        assertEquals("On your wishlist", k.wishButton()?.label)
        assertTrue("nothing to tap any more", k.wishButton()!!.rests)
        val old = kept(here.copy(liked = null, wanted = null))
        assertNull(old.heart())
        assertNull(old.wishButton())
    }
}
