package net.ssync.network

import net.ssync.connect.CryptoUtils
import java.io.File
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap

/**
 * The server's key, learned from a certificate the pin already trusted.
 *
 * A paired device pins the server's certificate (its SHA-256). Let's Encrypt
 * certificates last 90 days and the server renews them with the SAME key, but a
 * renewed certificate has a new fingerprint, so a certificate pin alone would
 * lock every paired device out at the first renewal. So: whenever the
 * certificate pin matches, the key inside that certificate is remembered against
 * it, and later a certificate whose key matches is accepted too.
 *
 * Only ever learned from a connection the certificate pin verified, so it trusts
 * nothing the pin didn't. Key fingerprints aren't secret (hashes of public keys),
 * so a plain file is fine. [file] is set once per process by the app's entry
 * points; without it the learned key lives for the process only.
 */
object KeyPinStore {
    @Volatile
    var file: File? = null
        set(value) {
            field = value
            loaded = false
        }

    private val pins = ConcurrentHashMap<String, String>()

    @Volatile
    private var loaded = false

    /** the SHA-256 (lowercase hex) of the certificate's public key (SubjectPublicKeyInfo DER) */
    fun keyFingerprint(cert: X509Certificate): String = CryptoUtils.sha256Hex(cert.publicKey.encoded)

    /** the key learned for this certificate pin, or null */
    fun keyFor(certPin: String): String? {
        load()
        return pins[certPin]
    }

    /** remember [keyPin] for [certPin]; written through when it is new */
    fun learn(certPin: String, keyPin: String) {
        load()
        if (pins.put(certPin, keyPin) != keyPin) save()
    }

    /**
     * does [leaf] stand for the server pinned as [certPin]: its own certificate
     * (and the key is learned), or a renewal carrying the learned key.
     */
    fun accepts(leaf: X509Certificate, certPin: String): Boolean {
        val certFp = CryptoUtils.sha256Hex(leaf.encoded)
        val keyFp = keyFingerprint(leaf)
        if (CryptoUtils.constantTimeEquals(certFp, certPin)) {
            learn(certPin, keyFp)
            return true
        }
        val known = keyFor(certPin) ?: return false
        return CryptoUtils.constantTimeEquals(keyFp, known)
    }

    /** tests only */
    internal fun clearForTests() {
        pins.clear()
        loaded = true
    }

    @Synchronized
    private fun load() {
        if (loaded) return
        loaded = true
        val f = file ?: return
        runCatching {
            if (!f.exists()) return
            f.readLines().forEach { line ->
                val parts = line.trim().split(' ')
                if (parts.size == 2 && parts.all { p -> p.length == 64 && p.all { it in '0'..'9' || it in 'a'..'f' } }) {
                    pins[parts[0]] = parts[1]
                }
            }
        }
    }

    @Synchronized
    private fun save() {
        val f = file ?: return
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(pins.entries.joinToString("\n") { "${it.key} ${it.value}" } + "\n")
            if (!tmp.renameTo(f)) {
                f.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }
}
