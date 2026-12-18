package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** a 1500 song playlist listed every waiting song and pushed what's already
 *  on the phone a thousand rows down: the waiting list shows a few, then folds */
class PendingFoldTest {
    private fun src(): String =
        File("src/main/kotlin/net/ssync/app/player/OfflineDownloadsScreen.kt").readText().replace("\r\n", "\n")

    @Test
    fun theWaitingListShowsAFewThenFolds() {
        assertEquals(5, PENDING_SHOWN)
        val s = src()
        assertTrue(s.contains("val shownPending = if (showAllPending) pending else pending.take(PENDING_SHOWN)"))
        assertTrue(s.contains("items(shownPending, key = { \"p-\" + it.key })"))
        assertTrue(s.contains("if (pending.size > PENDING_SHOWN) item(key = \"p-more\")"))
    }
}
