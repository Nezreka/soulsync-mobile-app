package net.ssync.player

/**
 * where a chromecast streams from.
 *
 * the app pins the server's certificate, a chromecast can't: it checks CA
 * trust like any browser. so while the server's connect port serves its own
 * local certificate (the public one not issued yet, see the server's
 * core/connect/acme.py) a cast from the connect address would fail, and the
 * cast goes to the server's home http address (stream_url) instead, the same
 * one a raw home ip pairing already uses. with the public certificate nothing
 * changes.
 */
object CastOrigin {
    private val rawLocalIp = Regex("^https?://(192\\.168\\.|10\\.|172\\.(1[6-9]|2\\d|3[01])\\.|localhost|127\\.0\\.0\\.1)")

    /** cast from the home http origin the server sent, not the paired address */
    fun useHomeOrigin(baseUrl: String, connectTls: String?, homeStreamUrl: String?): Boolean {
        if (homeStreamUrl.isNullOrBlank()) return false
        return rawLocalIp.containsMatchIn(baseUrl.trimEnd('/')) || connectTls == "local"
    }
}
