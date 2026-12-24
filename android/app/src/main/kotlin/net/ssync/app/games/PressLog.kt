package net.ssync.app.games

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keys, clicks and fingers on their way out. The input channel resends nothing
 * and keeps no order: a press that's lost never happened, and a release that's
 * lost leaves a key held down. So a host that takes them numbered gets each at
 * once, again with the ones after it, and a few times more, and takes every
 * number once, in order: one list for everything said on a connection. An older
 * host hears each release three times over. The web player does the same
 * (pressLog and pressSender, pc-mouse-keyboard.ts).
 */
internal class PressLog(private val scope: CoroutineScope, private val send: (String) -> Unit) {
    private class Press(val n: Int, val id: String, val down: Boolean, val msg: String) {
        val at = System.nanoTime()
    }

    private val log = ArrayDeque<Press>()
    private var count = 0
    private var again: Job? = null
    /** for a host that takes no numbers: the last press or release of each */
    private val latest = HashMap<String, Int>()

    /** the other end takes them numbered */
    @Volatile var numbered = false
        private set

    /** a new connection's other end answered, and reads input of [version]: what the last one was told doesn't happen again */
    @Synchronized fun answered(version: Int) {
        clear()
        numbered = version >= 3
    }

    /** [msg]: the press as one JSON message; [id]: what it's about, a key, a button or a finger */
    @Synchronized fun add(id: String, down: Boolean, msg: String) {
        if (numbered) return number(id, down, msg)
        val mine = ++count
        latest[id] = mine
        send(msg)
        if (down) return
        scope.launch(Dispatchers.Default) {
            for (wait in longArrayOf(25, 60)) {
                delay(wait)
                synchronized(this@PressLog) { if (latest[id] == mine) send(msg) } // unless it's pressed again since
            }
        }
    }

    private fun number(id: String, down: Boolean, msg: String) {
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

    @Synchronized fun clear() {
        again?.cancel()
        log.clear()
        latest.clear()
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
