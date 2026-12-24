package net.ssync.app.games

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keys and clicks for a game host that takes them numbered. The input channel
 * resends nothing and keeps no order: a press that's lost never happened, and a
 * release that's lost leaves a key held down. So each goes out at once, again
 * with the ones after it, and a few times more; the host takes every number
 * once, in order. The web player does the same (pressLog, pc-mouse-keyboard.ts).
 */
internal class PressLog(private val scope: CoroutineScope, private val send: (String) -> Unit) {
    private class Press(val n: Int, val id: String, val down: Boolean, val msg: String) {
        val at = System.nanoTime()
    }

    private val log = ArrayDeque<Press>()
    private var count = 0
    private var again: Job? = null

    /** [msg]: the press as one JSON message; [id]: what it's about, a key or a button */
    @Synchronized fun add(id: String, down: Boolean, msg: String) {
        // held, a key says the same over and over: the last of it is enough
        log.lastOrNull()?.let { if (it.id == id && it.down == down) log.removeLast() }
        log.addLast(Press(++count, id, down, msg))
        say()
        again?.cancel()
        again = scope.launch(Dispatchers.Default) {
            for (wait in AGAIN_MS) {
                delay(wait)
                say()
            }
        }
    }

    /** a new connection: what the last one was told doesn't happen again on this one */
    @Synchronized fun clear() {
        again?.cancel()
        log.clear()
    }

    @Synchronized private fun say() {
        val now = System.nanoTime()
        val last = log.associate { it.id to it.n }
        log.removeAll { (now - it.at) / 1_000_000 >= if (last[it.id] == it.n) LAST_WORD_FOR_MS else SAID_FOR_MS }
        while (log.size > MOST_AT_ONCE) log.removeFirst()
        if (log.isEmpty()) return
        send(log.joinToString(",", "{\"type\":\"presses\",\"log\":[", "]}") { "{\"n\":${it.n}," + it.msg.drop(1) })
    }

    private companion object {
        /** how long a press is said again with the ones after it, and the last word on a key */
        const val SAID_FOR_MS = 700
        const val LAST_WORD_FOR_MS = 4000
        const val MOST_AT_ONCE = 12
        /** 25, 85, 250, 600 ms after the last press, then 1.5 and 3 s */
        val AGAIN_MS = longArrayOf(25, 60, 165, 350, 900, 1500)
    }
}
