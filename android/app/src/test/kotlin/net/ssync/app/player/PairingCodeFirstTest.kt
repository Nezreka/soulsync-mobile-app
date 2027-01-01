package net.ssync.app.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import net.ssync.connect.DeviceCodeClient
import net.ssync.connect.LocalServerFinder
import net.ssync.pairing.PairingStep
import net.ssync.pairing.PairingViewModel
import net.ssync.storage.PairedServerRecord
import net.ssync.storage.ServerVault
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** a tv opens its sign-in page with the short code, a phone with the typed one */
@OptIn(ExperimentalCoroutinesApi::class)
class PairingCodeFirstTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val asked = AtomicInteger()
    private val answer = CountDownLatch(1)

    private fun page(tv: Boolean, offered: Boolean = true): PairingViewModel {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            val said = when {
                path.endsWith("/status") -> {
                    answer.await(5, TimeUnit.SECONDS)
                    """{"ok":true,"version":"1","time":"t","features":[${if (offered) "\"device_codes\"" else ""}]}"""
                }
                path.endsWith("/poll") -> """{"state":"waiting"}"""
                else -> {
                    asked.incrementAndGet()
                    """{"short_code":"ABC-123","poll_token":"t","session_hash":"${"ab".repeat(32)}","expires_in":600,"interval":5}"""
                }
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("test").code(200)
                .body(said.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val vault = object : ServerVault {
            override suspend fun load(): PairedServerRecord? = null
            override suspend fun save(record: PairedServerRecord) = Unit
            override suspend fun clear() = Unit
        }
        return PairingViewModel(
            vault = vault,
            localFinder = LocalServerFinder(hosts = { emptyList() }),
            deviceCodes = DeviceCodeClient(okHttpClient = client),
            deviceName = "a tv",
            codeFirst = tv,
        )
    }

    private fun PairingViewModel.until(what: (PairingStep) -> Boolean) = runBlocking { withTimeout(5_000) { step.first(what) } }

    @Test
    fun `a tv waits for its code and shows it`() {
        val page = page(tv = true)
        assertEquals(PairingStep.ShortCode(), page.step.value)
        answer.countDown()
        val shown = page.until { it is PairingStep.ShortCode && it.code != null } as PairingStep.ShortCode
        assertEquals("ABC-123", shown.code)
        page.cancelShortCode()
        assertTrue(page.step.value is PairingStep.CodeEntry)
    }

    @Test
    fun `without short codes a tv gets the typed one`() {
        val page = page(tv = true, offered = false)
        answer.countDown()
        page.until { it is PairingStep.CodeEntry }
        assertEquals(0, asked.get())
    }

    @Test
    fun `somebody who went on to the typed code stays there`() {
        val page = page(tv = true)
        page.cancelShortCode()
        answer.countDown()
        runBlocking { withTimeout(5_000) { page.shortCodeOffered.first { it } } }
        Thread.sleep(200)
        assertTrue(page.step.value is PairingStep.CodeEntry)
        assertEquals(0, asked.get())
    }

    @Test
    fun `a phone opens with the typed code and only offers the short one`() {
        val page = page(tv = false)
        assertTrue(page.step.value is PairingStep.CodeEntry)
        answer.countDown()
        runBlocking { withTimeout(5_000) { page.shortCodeOffered.first { it } } }
        Thread.sleep(200)
        assertTrue(page.step.value is PairingStep.CodeEntry)
        assertEquals(0, asked.get())
    }
}
