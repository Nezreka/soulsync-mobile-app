package net.ssync.connect

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PublicUrlCheckTest {
    // made by the server's own code (core/connect/public_url.py answer()) for
    // ServerIdentity(key=07 * 32): the app and the server agree byte for byte
    private val serverKey = "v-8Zt71udnhKaiwU3FO2mQ3Hgpfh8BiJUkM3pMMD_oA"
    private val challenge = "Y2hhbGxlbmdlLWZvci10ZXN0cw"
    private val body = """{"soulsync_whoami": 1, "c": "Y2hhbGxlbmdlLWZvci10ZXN0cw", "fingerprint": "5a18ee0695f5", "public_url": "https://music.example.com", "sig": "604vIPi3MVbECrZnaVW800jSigNja20e3WqVzjvWdtVDiVL2GMYi3NoHHNspoC5a66taDszY-bxKVxDG9FBEBw"}"""
    private val otherKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"

    @Test
    fun `the servers own answer passes`() {
        assertTrue(PublicUrlCheck.verify(body, challenge, "https://music.example.com", serverKey))
        assertTrue(PublicUrlCheck.verify(body, challenge, "https://MUSIC.example.com/", serverKey))
    }

    @Test
    fun `another key cant pass as the server`() {
        assertFalse(PublicUrlCheck.verify(body, challenge, "https://music.example.com", otherKey))
    }

    @Test
    fun `a relay under another name fails`() {
        assertFalse(PublicUrlCheck.verify(body, challenge, "https://evil.example.net", serverKey))
    }

    @Test
    fun `an old answer for another challenge fails`() {
        assertFalse(PublicUrlCheck.verify(body, "c2VxdWVuY2UtcmVwbGF5ZWQtaGVyZQ", "https://music.example.com", serverKey))
    }

    @Test
    fun `an edited address breaks the signature`() {
        val edited = body.replace("https://music.example.com", "https://evil.example.net")
        assertFalse(PublicUrlCheck.verify(edited, challenge, "https://evil.example.net", serverKey))
    }

    @Test
    fun `plain http is never a public address`() {
        assertEquals(null, PublicUrlCheck.normalize("http://music.example.com"))
        assertEquals("https://music.example.com:8443/sub", PublicUrlCheck.normalize("HTTPS://Music.Example.com:8443/sub/"))
    }

    @Test
    fun `tailnet addresses are told apart`() {
        val dns = "0123456789abcdef0123456789abcdef"
        assertTrue(CandidateAddress.isTailnetUrl("https://100-101-102-103.$dns.connect.ssync.net:8443"))
        assertTrue(CandidateAddress.isTailnetUrl("http://box.tail1234.ts.net:8008"))
        assertFalse(CandidateAddress.isTailnetUrl("https://81-2-69-160.$dns.connect.ssync.net:8443"))
        assertFalse(CandidateAddress.isTailnetUrl("https://192-168-1-20.$dns.connect.ssync.net:8443"))
        assertFalse(CandidateAddress.isTailnetUrl("https://music.example.com"))
        // a tailnet name is not home: it races with the away ones
        assertEquals(CandidateScope.WAN, CandidateAddress("https://100-101-102-103.$dns.connect.ssync.net:8443").scope)
    }
}
