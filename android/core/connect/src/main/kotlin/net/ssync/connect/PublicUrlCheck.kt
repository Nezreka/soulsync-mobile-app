package net.ssync.connect

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.net.URI
import java.security.SecureRandom

/**
 * the server's public address (a cloudflare tunnel or a proxy) has the tunnel's
 * certificate, not the server's, so the pin can't vouch for it. before the app
 * sends its token there it asks `/api/devices/whoami` with a fresh challenge and
 * checks two things (server side: core/connect/public_url.py):
 *
 * 1. the answer is signed by the key this app pinned at pairing. a lookalike
 *    host can't sign.
 * 2. the address the server signed is the one the app dialed. a host that
 *    relays to the real server under another name fails here.
 */
object PublicUrlCheck {
    const val PATH = "/api/devices/whoami"
    private const val LABEL = "soulsync-whoami-v1"
    private val json = Json { ignoreUnknownKeys = true }

    fun newChallenge(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        return CryptoUtils.base64UrlEncodeNoPadding(bytes)
    }

    fun message(challenge: String, publicUrl: String): ByteArray =
        "$LABEL\n$challenge\n$publicUrl".toByteArray(Charsets.UTF_8)

    /** scheme and host lower case, no trailing slash: how the server saves it */
    fun normalize(url: String): String? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (scheme != "https") return null
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val path = (uri.rawPath ?: "").trimEnd('/')
        return "$scheme://$host$port$path"
    }

    fun host(url: String): String? = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull()

    fun verify(
        body: String,
        challenge: String,
        dialedUrl: String,
        serverPubkeyBase64Url: String,
        verifier: Ed25519SignatureVerifier = BouncyCastleEd25519Verifier,
    ): Boolean {
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return false
        if ((obj["soulsync_whoami"] as? JsonPrimitive)?.intOrNull != 1) return false
        if (obj.str("c") != challenge) return false
        val signedUrl = obj.str("public_url") ?: return false
        val dialed = normalize(dialedUrl) ?: return false
        if (normalize(signedUrl) != dialed) return false
        val sig = runCatching { CryptoUtils.base64UrlDecodeNoPadding(obj.str("sig") ?: "") }.getOrNull() ?: return false
        val key = runCatching { CryptoUtils.base64UrlDecodeNoPadding(serverPubkeyBase64Url) }.getOrNull() ?: return false
        return verifier.verify(key, message(challenge, signedUrl), sig)
    }

    private fun JsonObject.str(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
