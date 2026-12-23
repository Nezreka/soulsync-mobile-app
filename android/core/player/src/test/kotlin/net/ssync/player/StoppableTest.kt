package net.ssync.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** the songs loaded ahead stop when the listener skips on: 60 downloads ran at
 * once on a shield, and the song playing waited for all of them (Dec 23 2026) */
class StoppableTest {
    @Test
    fun `a cancelled job ends the download it's in`() = runBlocking {
        val running = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        var gaveUp = false
        val job = launch(Dispatchers.IO) {
            stoppable(stop = { stopped.countDown() }) {
                running.countDown()
                gaveUp = stopped.await(20, TimeUnit.SECONDS)
            }
        }
        running.await()
        withTimeout(10_000) { job.cancelAndJoin() }
        assertTrue(gaveUp)
    }

    @Test
    fun `what isn't cancelled is never stopped, and answers`() = runBlocking {
        var stops = 0
        assertEquals("done", stoppable(stop = { stops++ }) { "done" })
        assertEquals(0, stops)
    }

    @Test
    fun `a download that fails says so`() = runBlocking {
        val failed = runCatching { stoppable<Unit>(stop = {}) { throw IOException("no space") } }.exceptionOrNull()
        assertTrue(failed is IOException)
    }
}
