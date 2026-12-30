package net.ssync.app.player

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * hear's one-listen-at-a-time slot (captureActive) is claimed by
 * start and given back by the session job's completion handler,
 * whose guard is `sessionJob === job`. any path that cancels the job and
 * nulls the reference first strands that handler: the cancelled coroutine
 * finalizes after the null lands, sees null !== job, and skips the reset,
 * leaving the slot claimed for the life of the screen and "try again"
 * silently dead. backgrounding mid-listen did exactly that. every path
 * that drops the job must free the slot in the same breath.
 */
class HearListenSlotGuardTest {
    private val hear = File("src/main/kotlin/net/ssync/app/player/HearListening.kt").readText().replace("\r\n", "\n")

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
        val start = bodyOf("fun start()")
        assertTrue(start.contains("if (captureActive) return"))
        assertTrue(start.contains("captureActive = true"))
    }

    @Test
    fun `backgrounding frees the slot itself, not via the completion handler`() {
        val end = bodyOf("fun end()")
        val nulled = end.indexOf("sessionJob = null")
        val freed = end.indexOf("captureActive = false")
        assertTrue("end must drop the job", nulled >= 0)
        assertTrue("end must free the slot after dropping the job", freed > nulled)
        assertTrue("going away is an end", bodyOf("fun settle()").contains("end()"))
    }

    @Test
    fun `both pages end it when they go`() {
        fun source(name: String) = File("src/main/kotlin/net/ssync/app/player/$name.kt").readText().replace("\r\n", "\n")
        val page = source("HearScreen")
        assertTrue(page.substringAfter("onDispose {").substringBefore("}").contains("listening.end()"))
        assertTrue(page.contains("if (!listening.settle()) return"))
        val locked = source("HearLockActivity")
        assertTrue(locked.substringAfter("override fun onPause()").substringBefore("\n    }\n").contains("listening.settle()"))
        assertTrue(locked.substringAfter("override fun onDestroy()").substringBefore("\n    }\n").contains("listening.end()"))
    }
}
