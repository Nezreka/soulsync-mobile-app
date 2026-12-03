package net.ssync.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * a chromecast checks CA trust, so on the server's local certificate (Dec 2
 * 2026, before let's encrypt issues the public one) a cast from the connect
 * address fails. the server says connect_tls=local and the cast goes to its
 * home http origin.
 */
class CastOriginTest {
    private val connect = "https://192-168-1-5.abc.connect.ssync.net:8443"
    private val home = "http://192.168.1.5:8008/api/player/cast-stream/track/1?ct=x"

    @Test
    fun localCertificateCastsFromHome() {
        assertTrue(CastOrigin.useHomeOrigin(connect, "local", home))
    }

    @Test
    fun publicCertificateKeepsTheConnectAddress() {
        assertFalse(CastOrigin.useHomeOrigin(connect, "public", home))
        assertFalse(CastOrigin.useHomeOrigin(connect, null, home)) // an older server
    }

    @Test
    fun rawHomeIpPairingStillCastsFromHome() {
        assertTrue(CastOrigin.useHomeOrigin("http://192.168.1.5:8008", null, home))
    }

    @Test
    fun noHomeOriginNoSwitch() {
        assertFalse(CastOrigin.useHomeOrigin(connect, "local", null))
    }
}
