package net.ssync.player

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.runBlocking
import net.ssync.connect.CandidateScope
import net.ssync.connect.ConnectLabelDns
import net.ssync.connect.PublicUrlCheck
import net.ssync.network.CandidateAddressRacer
import net.ssync.network.PublicUrlVerifier
import net.ssync.network.TrustedPublicHosts
import net.ssync.storage.PairedServerRecord
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * the paired server at whichever of its addresses answers. a song keeps the
 * address it was queued with, and at home that's one nobody reaches from the
 * street: the queue ran dry a few songs after the wifi was gone.
 *
 * [known]: every address of this server, nothing else is ever sent elsewhere.
 * [find]: the one that answers now, null for none. it blocks; calls do too
 */
class ServerReach(private val known: () -> List<String>, private val find: () -> String?) : Interceptor {
    /** where it answered when it wasn't where it was asked */
    @Volatile private var now: HttpUrl? = null
    @Volatile private var lookedAt = 0L
    private val looking = Any()

    /** another network: the address at home may be the right one again */
    fun moved() {
        now = null
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val asked = chain.request()
        val all = known().mapNotNull { it.toHttpUrlOrNull() }
        if (all.none { it.sameServer(asked.url) }) return chain.proceed(asked)
        if (all.distinctBy { Triple(it.scheme, it.host, it.port) }.size < 2) return chain.proceed(asked)
        val began = System.nanoTime()
        val first = asked.at(now)
        try {
            // with another way to go nobody waits ten seconds for this one
            return chain.withConnectTimeout(FIRST_TRY_MS, TimeUnit.MILLISECONDS).proceed(first)
        } catch (e: IOException) {
            if (chain.call().isCanceled() || !mayAskAgain(asked, e)) throw e
            val other = whereNow(first.url, began) ?: throw e
            return chain.proceed(asked.at(other))
        }
    }

    /**
     * ten songs fail at the same moment: one looks, the others take what it
     * found, nothing too. it can be the same address again: a tunnel is only
     * trusted once it was looked at, and a slow server may be awake by now
     */
    private fun whereNow(failed: HttpUrl, began: Long): HttpUrl? = synchronized(looking) {
        val had = now
        if (lookedAt > began) return had
        if (had != null && !had.sameServer(failed)) return had
        runCatching { find() }.getOrNull()?.toHttpUrlOrNull().also {
            now = it
            lookedAt = System.nanoTime()
        }
    }

    companion object {
        const val FIRST_TRY_MS = 3_000

        /** something that changes the server is sent twice only when the first one never got there */
        internal fun mayAskAgain(request: Request, e: IOException): Boolean = request.method == "GET" || request.method == "HEAD" ||
            e is ConnectException || e is NoRouteToHostException || e is UnknownHostException ||
            e is SSLHandshakeException || e is SSLPeerUnverifiedException ||
            e.message.orEmpty().startsWith("failed to connect")

        private fun HttpUrl.sameServer(other: HttpUrl) = scheme == other.scheme && host == other.host && port == other.port

        private fun Request.at(server: HttpUrl?): Request =
            if (server == null || server.sameServer(url)) this
            else newBuilder().url(url.newBuilder().scheme(server.scheme).host(server.host).port(server.port).build()).build()

        /** the one for a paired server, looked for over [client] */
        fun of(record: PairedServerRecord, client: OkHttpClient) = ServerReach(
            known = { listOf(record.lastWorkingBaseUrl) + record.candidateAddresses.map { it.url } },
            find = {
                runBlocking {
                    provePublic(record)
                    CandidateAddressRacer(client).selectBestBaseUrl(record.candidateAddresses)
                }
            },
        )
    }
}

/**
 * after a restart nothing is trusted yet, so a saved public address (and a last
 * working one that is it) proves itself again before anything uses it. a host
 * already proved this run is skipped.
 */
suspend fun provePublic(record: PairedServerRecord) {
    val saved = record.candidateAddresses.filter { it.scope == CandidateScope.CUSTOM }.map { it.url } + record.lastWorkingBaseUrl
    for (url in saved.distinct()) {
        val host = PublicUrlCheck.host(url) ?: continue
        if (ConnectLabelDns.decode(host) != null) continue // a connect name: the pin covers it
        if (TrustedPublicHosts.contains(host)) continue
        PublicUrlVerifier.verify(url, record.serverPubkey)
    }
}
