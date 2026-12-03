package net.ssync.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ssync.connect.PublicUrlCheck
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * hosts of a server's public address (a tunnel) that proved, with the server's
 * own key, that they lead to it ([PublicUrlCheck]). only these may present a
 * certificate the pin doesn't match, and then only a normal CA-valid one for
 * that very name (CertPinningOkHttp). kept for the process: a fresh start checks
 * again before the address is used.
 */
object TrustedPublicHosts {
    private val hosts = ConcurrentHashMap.newKeySet<String>()

    fun add(host: String) {
        hosts.add(host.lowercase())
    }

    fun contains(host: String): Boolean = hosts.contains(host.lowercase())

    fun clear() = hosts.clear()
}

/** the phone's own CA store, for a tunnel's ordinary certificate */
internal object PlatformTrust {
    val manager: X509TrustManager by lazy {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }
}

object PublicUrlVerifier {
    private val plain: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }

    /**
     * asks the address who it is, with no token. true (and its host trusted from
     * then on) only when the server's pinned key signed this challenge and this
     * address.
     */
    suspend fun verify(publicUrl: String, serverPubkeyBase64Url: String, client: OkHttpClient = plain): Boolean =
        withContext(Dispatchers.IO) {
            val base = PublicUrlCheck.normalize(publicUrl) ?: return@withContext false
            val challenge = PublicUrlCheck.newChallenge()
            val url = "$base${PublicUrlCheck.PATH}".toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("c", challenge)?.build() ?: return@withContext false
            val ok = runCatching {
                client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                    resp.isSuccessful &&
                        PublicUrlCheck.verify(resp.body?.string().orEmpty(), challenge, base, serverPubkeyBase64Url)
                }
            }.getOrDefault(false)
            if (ok) PublicUrlCheck.host(base)?.let { TrustedPublicHosts.add(it) }
            ok
        }
}

/**
 * the candidates a paired app races: the server's own connect names (home ones
 * scoped LAN, tailscale and public ones WAN, the same classifier pairing uses),
 * then the public address, only once it proved itself.
 */
fun candidateList(urls: List<String>, provedPublicUrl: String?): List<net.ssync.connect.CandidateAddress> {
    val out = urls.distinct().map { net.ssync.connect.CandidateAddress(url = it) }.toMutableList()
    val pub = provedPublicUrl?.let { PublicUrlCheck.normalize(it) }
    if (pub != null && out.none { it.url.trimEnd('/') == pub }) {
        out += net.ssync.connect.CandidateAddress(url = pub, scope = net.ssync.connect.CandidateScope.CUSTOM)
    }
    return out
}
