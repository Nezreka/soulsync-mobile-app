package net.ssync.player

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class LastAskTest {
    /** the main thread as the service has it: what starts on it runs at once, what waits its turn is queued */
    private class MainLike : CoroutineDispatcher() {
        val turns = ArrayDeque<Runnable>()
        override fun isDispatchNeeded(context: CoroutineContext) = false
        override fun dispatch(context: CoroutineContext, block: Runnable) { turns += block }
        fun run() { while (turns.isNotEmpty()) turns.removeFirst().run() }
    }

    private val main = MainLike()
    private val sent = mutableListOf<String>()
    private val asking = LastAsk(CoroutineScope(main))

    @Test
    fun aNewSongAsksForOneRadioNotTwo() {
        asking.ask { sent += "the queue changed" }
        asking.ask { sent += "the song changed" }
        main.run()
        assertEquals(listOf("the song changed"), sent)
    }

    @Test
    fun theNextSongAsksAgain() {
        asking.ask { sent += "one" }
        main.run()
        asking.ask { sent += "two" }
        main.run()
        assertEquals(listOf("one", "two"), sent)
    }

    @Test
    fun whatsNextWasClearedBeforeItLeft() {
        asking.ask { sent += "one" }
        asking.cancel()
        main.run()
        assertEquals(emptyList<String>(), sent)
    }
}
