package net.ssync.app.player

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * hear's one-listen-at-a-time slot (captureActive) is claimed by
 * startCapture and given back by the session job's completion handler,
 * whose guard is `sessionJob === job`. any path that cancels the job and
 * nulls the reference first strands that handler: the cancelled coroutine
 * finalizes after the null lands, sees null !== job, and skips the reset,
 * leaving the slot claimed for the life of the screen and "try again"
 * silently dead. backgrounding mid-listen did exactly that. every path
 * that drops the job must free the slot in the same breath.
 */
class HearListenSlotGuardTest {
    private val hear = File("src/main/kotlin/net/ssync/app/player/HearScreen.kt").readText().replace("\r\n", "\n")

    private fun bodyOf(marker: String): String {
        val start = hear.indexOf(marker)
        assertTrue("missing: $marker", start >= 0)
        val rest = hear.substring(start)
        val end = rest.indexOf("\n    }\n")
        assertTrue("unterminated: $marker", end > 0)
        return rest.substring(0, end)
    }

    @Test
    fun `the slot is claimed once and only once per listen`() {
        val start = bodyOf("fun startCapture()")
        assertTrue(start.contains("if (captureActive) return"))
        assertTrue(start.contains("captureActive = true"))
    }

    @Test
    fun `backgrounding frees the slot itself, not via the completion handler`() {
        val settle = bodyOf("fun settleBackgrounded()")
        val nulled = settle.indexOf("sessionJob = null")
        val freed = settle.indexOf("captureActive = false")
        assertTrue("settleBackgrounded must drop the job", nulled >= 0)
        assertTrue("settleBackgrounded must free the slot after dropping the job", freed > nulled)
    }

    @Test
    fun `leaving the page frees the slot itself too`() {
        val dispose = bodyOf("onDispose {")
        assertTrue("onDispose must drop the job", dispose.contains("sessionJob = null"))
        assertTrue("onDispose must free the slot", dispose.contains("captureActive = false"))
    }
}
