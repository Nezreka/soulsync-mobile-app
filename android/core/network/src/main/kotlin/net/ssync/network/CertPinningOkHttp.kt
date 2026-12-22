package net.ssync.network

import net.ssync.connect.ConnectLabelDns
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.internal.tls.OkHostnameVerifier
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Leaf TLS certificate SHA-256 fingerprint pinning for direct SoulSync connections
 * (DESIGN-CONNECT v0 Section 5).
 *
 * Pinning the exact leaf certificate fingerprint from the verified HPKE sealed answer
 * defeats MITM attacks even on hostile networks or with rogue CAs.
 */
object CertPinningOkHttp {

    fun createPinnedClient(
        expectedCertFingerprintSha256: String,
        deviceTokenProvider: (() -> String?)? = null,
        onUnauthorized: (() -> Unit)? = null,
        connectTimeoutSeconds: Long = 10,
        readTimeoutSeconds: Long = 30,
        // a tunnel's ordinary certificate, for hosts in TrustedPublicHosts only
        publicTrust: () -> X509TrustManager = { PlatformTrust.manager },
    ): OkHttpClient {
        val normalizedPin = expectedCertFingerprintSha256.lowercase().replace(":", "")
        require(normalizedPin.length == 64 && normalizedPin.all { it in '0'..'9' || it in 'a'..'f' }) {
            "Expected 64-char lowercase hex SHA-256 leaf cert fingerprint"
        }

        val trustManager = LeafCertPinTrustManager(normalizedPin, publicTrust)
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustManager), SecureRandom())
        }

        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 24
        }

        val builder = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            // Leaf cert fingerprint pin is the cryptographic server identity binding,
            // allowing direct IP/LAN fallback without weakening MITM protection.
            .hostnameVerifier { host, session ->
                val peerLeaf = session.peerCertificates.firstOrNull() as? X509Certificate
                    ?: return@hostnameVerifier false
                KeyPinStore.accepts(peerLeaf, normalizedPin) || publicHostOk(host, session)
            }
            .connectTimeout(connectTimeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
            // a connect name carries its own ip: no dns, so a router's rebinding
            // protection can't hide the server's home address (#2328)
            .dns(ConnectLabelDns.INSTANCE)

        if (deviceTokenProvider != null) {
            builder.addInterceptor(BearerTokenInterceptor(deviceTokenProvider, onUnauthorized))
        }

        return builder.build()
    }
}

/**
 * not the pinned certificate: only a server's public address that proved itself
 * with the server's key (TrustedPublicHosts), with a CA-valid certificate for
 * that exact name. checked right after the handshake, before any request (or
 * token) is sent.
 */
internal fun publicHostOk(host: String, session: javax.net.ssl.SSLSession): Boolean =
    TrustedPublicHosts.contains(host) && OkHostnameVerifier.verify(host, session)

private class LeafCertPinTrustManager(
    private val expectedSha256Hex: String,
    private val publicTrust: () -> X509TrustManager,
) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("Client certificates are not supported")
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull()
            ?: throw CertificateException("Server presented an empty certificate chain")
        // the pinned certificate, or a renewal of it under the same key (KeyPinStore)
        if (KeyPinStore.accepts(leaf, expectedSha256Hex)) return
        // else it has to be a CA-valid chain, and the hostname check then
        // refuses it unless the host is a proved public address (publicHostOk)
        try {
            publicTrust().checkServerTrusted(chain, authType)
        } catch (e: CertificateException) {
            throw CertificateException("TLS leaf certificate SHA-256 fingerprint mismatch", e)
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

/** /api/player/token-stream/... and /api/player/token-transcode/...: played by the ?ct= in the url */
internal fun isSignedStream(path: String): Boolean =
    path.contains("/api/player/token-stream/") || path.contains("/api/player/token-transcode/")

private class BearerTokenInterceptor(
    private val tokenProvider: () -> String?,
    private val onUnauthorized: (() -> Unit)?,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val asked = chain.request()
        // visiting a friend: your own settings and the like are asked for at home
        val route = VisitPaths.route(asked.url.encodedPath)
        val original = if (route == asked.url.encodedPath) asked else {
            asked.newBuilder().url(asked.url.newBuilder().encodedPath(route).build()).build()
        }
        // a signed address carries its own credential (?ct=), and the server
        // refuses one that names the device too (403 device_not_allowed)
        val token = if (isSignedStream(original.url.encodedPath)) null else tokenProvider()
        val request = if (!token.isNullOrBlank() && original.header("Authorization") == null) {
            original.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            original
        }

        val response = chain.proceed(request)
        // only the server saying this device is gone unpairs it. other 401s
        // ("Not signed in", an expired cast token, a service not signed in)
        // used to wipe the vault too
        if (response.code == 401 && isRevocation(response.peekBody(4096).string())) {
            onUnauthorized?.invoke()
        }
        return response
    }
}

/** the server's words for "this device isn't paired any more" (core/connect/device_access.py) */
fun isRevocation(body: String): Boolean =
    body.contains("\"device_token_invalid\"") || body.contains("\"device_pick_expired\"")
