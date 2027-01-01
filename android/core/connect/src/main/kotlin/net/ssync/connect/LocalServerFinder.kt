package net.ssync.connect

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** a SoulSync found on the home network, before it is trusted for anything */
data class LocalServer(
    val baseUrl: String,
    val fingerprint: String,
    val lookupId: String,
)

@Serializable
private data class LocalHello(
    val soulsync: Boolean = false,
    val fingerprint: String = "",
    @SerialName("lookup_id") val lookupId: String = "",
)

@Serializable
private data class LocalLookupBody(
    val selector: String,
    @SerialName("reply_key") val replyKey: String,
)

@Serializable
private data class LocalLookupResponse(val sealed: String? = null)

/**
 * Pairing on the home network without connect.ssync.net.
 *
 * finds a SoulSync on this network ([find]) and asks it for the same sealed,
 * signed answer the relay would carry ([lookup]). the answer goes through the
 * same [RendezvousAnswerVerifier] as a relayed one, so the code is still the
 * authorisation: only something that knows the code's hash can seal an answer
 * that opens and verifies, and the code is named by a one-way selector, never
 * sent. the raw code still only goes to /redeem, over the pinned https the
 * answer sets up.
 *
 * these two calls skip tls checks on purpose: the server's certificate isn't
 * pinned yet (the answer is what pins it), nothing secret is sent, and what
 * comes back is trusted for its signature, not for the connection.
 */
class LocalServerFinder(
    private val port: Int = DEFAULT_PORT,
    private val verifier: RendezvousAnswerVerifier = RendezvousAnswerVerifier(),
    private val keyPairFactory: () -> EphemeralX25519KeyPair = { EphemeralX25519KeyPair.generate() },
    private val json: Json = Json { ignoreUnknownKeys = true },
    /** who to ask. a test asks nobody */
    private val hosts: () -> List<String> = { homeHosts() },
) {
    private val client: OkHttpClient by lazy { unverifiedClient() }

    /** every SoulSync answering on this phone's home networks (each /24), fastest first */
    suspend fun find(): List<LocalServer> = withContext(Dispatchers.IO) {
        val hosts = hosts()
        if (hosts.isEmpty()) return@withContext emptyList()
        val gate = Semaphore(48)
        coroutineScope {
            hosts.map { host ->
                async { gate.withPermit { hello(host) } }
            }.awaitAll().filterNotNull().distinctBy { it.lookupId }
        }
    }

    /** one address the person typed (an ip, or ip:port) */
    suspend fun probe(address: String): LocalServer? = withContext(Dispatchers.IO) {
        val trimmed = address.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
        if (trimmed.isEmpty()) return@withContext null
        hello(trimmed)
    }

    /** the sealed answer for [code] from [server], verified exactly like a relayed one */
    suspend fun lookup(server: LocalServer, code: PairingCode): LookupOutcome = withContext(Dispatchers.IO) {
        val ephemeral = keyPairFactory()
        try {
            val body = json.encodeToString(
                LocalLookupBody.serializer(),
                LocalLookupBody(code.localSelector, CryptoUtils.base64UrlEncodeNoPadding(ephemeral.publicKey)),
            )
            val request = Request.Builder()
                .url("${server.baseUrl}/api/devices/local/lookup")
                .post(body.toRequestBody(JSON))
                .build()
            client.newCall(request).execute().use { response ->
                if (response.code == 429) return@withContext LookupOutcome.RateLimited(60L)
                if (!response.isSuccessful) {
                    return@withContext LookupOutcome.Unreachable(PairingMessages.UNKNOWN_CODE, LookupOutcome.Reason.UNKNOWN_CODE)
                }
                val sealed = runCatching { json.decodeFromString<LocalLookupResponse>(response.body?.string().orEmpty()).sealed }
                    .getOrNull()?.let { runCatching { CryptoUtils.base64UrlDecodeNoPadding(it) }.getOrNull() }
                    ?: return@withContext LookupOutcome.Unreachable(PairingMessages.BAD_ANSWER, LookupOutcome.Reason.BAD_ANSWER)
                val verified = try {
                    verifier.verifyAndUnseal(
                        ephemeralPrivateKey = ephemeral.privateKey,
                        sealedBytes = sealed,
                        requestedCodeHash = code.codeHash,
                    )
                } catch (e: Exception) {
                    return@withContext LookupOutcome.Unreachable(PairingMessages.forBadAnswer(e), LookupOutcome.Reason.BAD_ANSWER)
                }
                LookupOutcome.Verified(verified)
            }
        } catch (_: IOException) {
            LookupOutcome.Unreachable(PairingMessages.NO_INTERNET, LookupOutcome.Reason.NO_INTERNET)
        } catch (_: Exception) {
            LookupOutcome.Unreachable()
        } finally {
            ephemeral.privateKey.fill(0)
        }
    }

    private fun hello(hostAndMaybePort: String): LocalServer? {
        val base = if (':' in hostAndMaybePort) "https://$hostAndMaybePort" else "https://$hostAndMaybePort:$port"
        return runCatching {
            val request = Request.Builder().url("$base/api/devices/local/hello").get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val hello = json.decodeFromString<LocalHello>(response.body?.string().orEmpty())
                if (!hello.soulsync || hello.lookupId.isBlank()) null
                else LocalServer(base, hello.fingerprint, hello.lookupId)
            }
        }.getOrNull()
    }

    companion object {
        /** SoulSync's https listener (core/connect/rendezvous.py DEFAULT_TLS_PORT) */
        const val DEFAULT_PORT = 8443
        private val JSON = "application/json; charset=utf-8".toMediaType()

        /** every other address on this phone's private ipv4 networks, as /24s */
        internal fun homeHosts(): List<String> {
            val mine = runCatching {
                NetworkInterface.getNetworkInterfaces().toList()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<Inet4Address>()
                    .filter { it.isSiteLocalAddress }
            }.getOrDefault(emptyList())
            return mine.flatMap { addr ->
                val b = addr.address
                val prefix = "${b[0].toInt() and 255}.${b[1].toInt() and 255}.${b[2].toInt() and 255}"
                val self = b[3].toInt() and 255
                (1..254).filter { it != self }.map { "$prefix.$it" }
            }.distinct()
        }

        private fun unverifiedClient(): OkHttpClient {
            val trustAll = object : X509TrustManager {
                // the answer, not the connection, is what's trusted (see the class doc)
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), SecureRandom()) }
            return OkHttpClient.Builder()
                .sslSocketFactory(ssl.socketFactory, trustAll)
                .hostnameVerifier { _, _ -> true }
                .connectTimeout(700, TimeUnit.MILLISECONDS)
                .readTimeout(4, TimeUnit.SECONDS)
                .build()
        }
    }
}
