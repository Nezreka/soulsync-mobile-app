package net.ssync.app.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** search waits for typing to settle, enter goes at once, a newer search cancels the old and an old answer never lands */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchRunnerTest {

    private fun TestScope.runner(
        landed: MutableList<String>,
        sent: MutableList<String>,
        serverMs: (String) -> Long = { 0L },
        ignoreCancel: Boolean = false,
    ) = SearchRunner<String>(
        scope = backgroundScope,
        search = { q, emit ->
            sent += q
            if (ignoreCancel) withContext(NonCancellable) { delay(serverMs(q)) } else delay(serverMs(q))
            emit(q)
        },
        onResult = { landed += it },
    )

    @Test
    fun typingSendsOneSearchAfterAPause() = runTest {
        val landed = mutableListOf<String>()
        val sent = mutableListOf<String>()
        val r = runner(landed, sent)
        for (q in listOf("m", "ma", "mat", "matr", "matri", "matrix")) {
            r.type(q)
            advanceTimeBy(150)
        }
        assertTrue(sent.isEmpty())
        advanceTimeBy(SEARCH_DEBOUNCE_MS)
        runCurrent()
        assertEquals(listOf("matrix"), sent)
        assertEquals(listOf("matrix"), landed)
    }

    @Test
    fun enterSearchesAtOnce() = runTest {
        val landed = mutableListOf<String>()
        val sent = mutableListOf<String>()
        val r = runner(landed, sent)
        r.type("mat")
        r.submit("matrix")
        runCurrent()
        assertEquals(listOf("matrix"), sent)
        advanceTimeBy(10_000); runCurrent()
        assertEquals(listOf("matrix"), landed)
    }

    @Test
    fun aNewSearchCancelsTheOneInFlight() = runTest {
        val landed = mutableListOf<String>()
        val sent = mutableListOf<String>()
        val r = runner(landed, sent, serverMs = { 2_000L })
        r.submit("ma")
        runCurrent()
        advanceTimeBy(500)
        r.submit("matrix")
        advanceTimeBy(10_000); runCurrent()
        assertEquals(listOf("ma", "matrix"), sent)
        assertEquals(listOf("matrix"), landed)
    }

    @Test
    fun anOldAnswerThatStillComesBackIsDropped() = runTest {
        // the http call can't always be stopped: "ma" (slow) answers after "matrix" (fast)
        val landed = mutableListOf<String>()
        val sent = mutableListOf<String>()
        val r = runner(landed, sent, serverMs = { if (it == "ma") 3_000L else 200L }, ignoreCancel = true)
        r.submit("ma")
        runCurrent()
        r.submit("matrix")
        advanceTimeBy(10_000); runCurrent()
        assertEquals(listOf("matrix"), landed)
    }

    @Test
    fun emptyingTheFieldStopsEverything() = runTest {
        val landed = mutableListOf<String>()
        val sent = mutableListOf<String>()
        var busy = false
        val r = SearchRunner<String>(
            scope = backgroundScope,
            search = { q, emit -> sent += q; delay(1_000); emit(q) },
            onResult = { landed += it },
            onBusy = { busy = it },
        )
        r.submit("ma")
        runCurrent()
        assertTrue(busy)
        r.clear()
        advanceTimeBy(10_000); runCurrent()
        assertTrue(landed.isEmpty())
        assertFalse(busy)
    }

    @Test
    fun theScreenUsesTheRunner() {
        val src = java.io.File("src/main/kotlin/net/ssync/app/player/GuideWatchlistWatchingScreens.kt").readText()
        assertTrue(src.contains("LocalSearch.run(typed, latestSources.value)"))
        assertTrue(src.contains("kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default)"))
        assertTrue(src.contains("else -> runner.type(query)"))
        assertTrue(src.contains("if (query.isNotBlank()) runner.submit(query)"))
        // a superseded music search aborts its http call, not just its coroutine
        val client = java.io.File("../core/player/src/main/kotlin/net/ssync/player/PlayerApiClient.kt").readText()
        assertTrue(client.contains("return getJsonCancellable(url.toString()) { body -> json.decodeFromString<MusicQuickSearch>(body) }"))
        assertTrue(client.contains("cont.invokeOnCancellation { call.cancel() }"))
        // the old per-letter filtering in composition is gone
        assertFalse(src.contains("val movieHits = if (q.isEmpty()) emptyList() else SearchRank.rank("))
    }
}
