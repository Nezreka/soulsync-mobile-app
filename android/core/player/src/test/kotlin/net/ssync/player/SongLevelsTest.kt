package net.ssync.player

import android.content.SharedPreferences
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.OutputForTests
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** the same cases as the server's and the web player's (test_loudness_levelling.py, loudness.test.ts) */
class SongLevelsTest {
    private val loud = SongLoudness(trackGain = -7f, trackPeak = 0.98f, albumGain = -9f, albumPeak = 1f, reference = -18f)
    private fun rules(mode: LevelMode, target: Float = -18f, preamp: Float = 0f, prevent: Boolean = true) = LevelRules(mode, target, preamp, prevent)
    private fun db(song: SongLoudness?, rules: LevelRules, album: Boolean = false) = SongLevels.db(song, rules, album)
    private fun same(want: Double, got: Float) = assertEquals(want, got.toDouble(), 0.011)

    @Test
    fun `the mode picks the song's gain or its album's`() {
        same(-7.0, db(loud, rules(LevelMode.TRACK), album = true))
        same(-9.0, db(loud, rules(LevelMode.ALBUM)))
        same(-9.0, db(loud, rules(LevelMode.SMART), album = true))
        same(-7.0, db(loud, rules(LevelMode.SMART)))
        same(0.0, db(loud, rules(LevelMode.OFF), album = true))
        same(-7.0, db(loud.copy(albumGain = null), rules(LevelMode.ALBUM), album = true))
        same(-9.0, db(loud.copy(trackGain = null), rules(LevelMode.TRACK)))
    }

    @Test
    fun `the target, the pre-amp and another reference move it`() {
        same(-3.0, db(loud, rules(LevelMode.TRACK, target = -14f)))
        same(-4.5, db(loud, rules(LevelMode.TRACK, preamp = 2.5f)))
        same(-11.0, db(loud.copy(reference = -14f), rules(LevelMode.TRACK)))
    }

    @Test
    fun `a quiet song goes up as far as its peak allows`() {
        val quiet = SongLoudness(trackGain = 8f, trackPeak = 0.5f, reference = -18f)
        same(6.02, db(quiet, rules(LevelMode.TRACK)))
        same(8.0, db(quiet, rules(LevelMode.TRACK, prevent = false)))
        same(0.0, db(quiet.copy(trackPeak = null), rules(LevelMode.TRACK)))
        same(-4.0, db(quiet.copy(trackGain = -4f, trackPeak = null), rules(LevelMode.TRACK)))
    }

    @Test
    fun `a song nobody measured is turned down, never up`() {
        same(-6.0, db(null, rules(LevelMode.SMART)))
        same(-2.0, db(null, rules(LevelMode.SMART, target = -14f)))
        same(0.0, db(null, rules(LevelMode.SMART, target = -10f, preamp = 6f)))
        same(0.0, db(null, rules(LevelMode.OFF)))
    }

    @Test
    fun `it's part of its album beside a song from it, and never on a shuffle`() {
        fun song(album: String?) = SameAlbum.Song("track", album, "https://box/api/player/stream/track/1")
        assertTrue(SongLevels.inAlbum(null, song("5"), song("5"), shuffled = false))
        assertTrue(SongLevels.inAlbum(song("5"), song("5"), song("6"), shuffled = false))
        assertFalse(SongLevels.inAlbum(song("4"), song("5"), song("6"), shuffled = false))
        assertFalse(SongLevels.inAlbum(song("5"), song("5"), song("5"), shuffled = true))
        assertFalse(SongLevels.inAlbum(null, song(null), song(null), shuffled = false))
    }
}

/** what comes out of the speaker when two songs have levels of their own */
class LevelSinkTest {
    private val rate = 44_100
    private val desk = LevelDesk()
    private val out = OutputForTests(4_000)
    private val sink = LevelSink(SpliceSink(out.sink, MixDesk()), desk)
    private val format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_16BIT)
        .setSampleRate(rate).setChannelCount(2).build()
    private var frames = 0L

    private fun begin(offsetUs: Long, row: String) {
        sink.reads(offsetUs, row)
        sink.setOutputStreamOffsetUs(offsetUs)
        sink.handleDiscontinuity()
        sink.configure(format, 0, null)
    }

    /** [n] frames of one loudness, in pieces, each handed over until it's taken */
    private fun play(offsetUs: Long, from: Int, n: Int, value: Int) {
        var at = from
        while (at < from + n) {
            val part = minOf(1_024, from + n - at)
            val b = ByteBuffer.allocateDirect(part * 4).order(ByteOrder.nativeOrder())
            repeat(part * 2) { b.putShort(value.toShort()) }
            b.flip()
            var turns = 0
            while (!sink.handleBuffer(b, offsetUs + at * 1_000_000L / rate, 1)) {
                out.played += 512
                check(turns++ < 1_000) { "it never takes it" }
            }
            assertFalse("the player's own buffer is empty when it's taken", b.hasRemaining())
            at += part
        }
    }

    private fun heard() = out.heard.single().sound.filterIndexed { i, _ -> i % 2 == 0 }.map { it.toInt() }

    @Test
    fun `each song is at its own level from its first sample to its last`() {
        desk.lay(mapOf("a" to -6.0206f, "b" to -12.0412f))
        val b = 1_000_000L + 20_000 * 1_000_000L / rate
        // the player reads the second long before the first is over
        begin(1_000_000L, "a")
        play(1_000_000L, 0, 10_000, 10_000)
        sink.reads(b, "b")
        play(1_000_000L, 10_000, 10_000, 10_000)
        begin(b, "b")
        play(b, 0, 10_000, 10_000)
        val got = heard()
        assertEquals(List(20_000) { 5_000 }, got.take(20_000))
        assertEquals(List(got.size - 20_000) { 2_500 }, got.drop(20_000))
        assertTrue(got.size > 24_000)
    }

    @Test
    fun `a change in the middle of a song slides there without a click`() {
        begin(0, "a")
        play(0, 0, 8_000, 10_000)
        desk.lay(mapOf("a" to -6.0206f))
        play(0, 8_000, 12_000, 10_000)
        val got = heard()
        assertEquals(10_000, got[7_000])
        assertEquals(5_000, got.last())
        assertTrue("no step you could hear", got.zipWithNext().all { (x, y) -> abs(x - y) < 12 })
    }

    /** takes any sound as it is */
    private class Tape : java.lang.reflect.InvocationHandler {
        var got = ByteArray(0)
        val sink = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(androidx.media3.exoplayer.audio.AudioSink::class.java), this) as androidx.media3.exoplayer.audio.AudioSink
        override fun invoke(proxy: Any?, method: java.lang.reflect.Method, args: Array<out Any?>?): Any? {
            if (method.name != "handleBuffer") return null
            val b = args!![0] as ByteBuffer
            got += ByteArray(b.remaining()).also(b::get)
            return true
        }
    }

    @Test
    fun `a file of 24 or 32 bits or in floating point is levelled too`() {
        desk.lay(mapOf("a" to -6.0206f))
        fun through(encoding: Int, put: ByteBuffer.() -> Unit): ByteBuffer {
            val tape = Tape()
            val sink = LevelSink(tape.sink, desk)
            sink.reads(0, "a")
            sink.setOutputStreamOffsetUs(0)
            sink.configure(format.buildUpon().setPcmEncoding(encoding).build(), 0, null)
            val b = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).apply(put)
            b.flip()
            assertTrue(sink.handleBuffer(b, 0, 1))
            return ByteBuffer.wrap(tape.got).order(ByteOrder.nativeOrder())
        }
        val floats = through(C.ENCODING_PCM_FLOAT) { putFloat(0.5f).putFloat(-0.25f) }
        assertEquals(0.25f, floats.getFloat(), 1e-4f)
        assertEquals(-0.125f, floats.getFloat(), 1e-4f)
        val whole = through(C.ENCODING_PCM_32BIT) { putInt(2_000_000_000).putInt(-1_000) }
        assertEquals(1_000_000_000.0, whole.getInt().toDouble(), 5_000.0)
        assertEquals(-500, whole.getInt())
        // 0x123456 and -2, the low byte first
        val three = through(C.ENCODING_PCM_24BIT) { put(0x56).put(0x34).put(0x12).put(0xFE.toByte()).put(-1).put(-1) }
        val one = (three.get().toInt() and 255) or ((three.get().toInt() and 255) shl 8) or (three.get().toInt() shl 16)
        val two = (three.get().toInt() and 255) or ((three.get().toInt() and 255) shl 8) or (three.get().toInt() shl 16)
        assertEquals(0x123456 / 2.0, one.toDouble(), 8.0)
        assertEquals(-1, two)
    }

    @Test
    fun `at its own loudness a song's bytes are left alone, and a loud one never wraps around`() {
        begin(0, "nobody knows")
        play(0, 0, 4_000, 12_345)
        assertEquals(setOf(12_345), heard().toSet())
        desk.lay(mapOf("b" to 12f))
        begin(5_000_000L, "b")
        play(5_000_000L, 0, 8_000, 30_000)
        assertEquals(32_767, heard().last())
    }
}

/** who is asked how loud the songs are, and when */
class SongLevelBookTest {
    internal class Kept : SharedPreferences, SharedPreferences.Editor {
        val map = LinkedHashMap<String, Any?>()
        private val listeners = ArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()
        override fun getAll(): MutableMap<String, *> = map
        override fun getString(k: String?, d: String?) = map[k] as String? ?: d
        override fun getStringSet(k: String?, d: MutableSet<String>?) = d
        override fun getInt(k: String?, d: Int) = map[k] as Int? ?: d
        override fun getLong(k: String?, d: Long) = map[k] as Long? ?: d
        override fun getFloat(k: String?, d: Float) = map[k] as Float? ?: d
        override fun getBoolean(k: String?, d: Boolean) = map[k] as Boolean? ?: d
        override fun contains(k: String?) = k in map
        override fun edit(): SharedPreferences.Editor = this
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) { listeners += l }
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) { listeners -= l }
        private fun put(k: String?, v: Any?) = apply { map[k!!] = v; listeners.toList().forEach { it.onSharedPreferenceChanged(this, k) } }
        override fun putString(k: String?, v: String?) = put(k, v)
        override fun putStringSet(k: String?, v: MutableSet<String>?) = put(k, v)
        override fun putInt(k: String?, v: Int) = put(k, v)
        override fun putLong(k: String?, v: Long) = put(k, v)
        override fun putFloat(k: String?, v: Float) = put(k, v)
        override fun putBoolean(k: String?, v: Boolean) = put(k, v)
        override fun remove(k: String?) = apply { map.remove(k) }
        override fun clear() = apply { map.clear() }
        override fun commit() = true
        override fun apply() = Unit
    }

    private val prefs = Kept()
    private val kept = Kept()
    private val desk = LevelDesk()
    private val asked = ArrayList<String>()
    private var answer: (String) -> Pair<Int, String> = {
        200 to """{"success": true, "reference_lufs": -18.0, "tracks": {"1": {"track_gain": -7.0, "track_peak": 0.9, "album_gain": -9.0, "album_peak": 1.0, "reference_lufs": -18.0, "source": "tags"}, "2": {"track_gain": -2.0, "track_peak": 0.9, "album_gain": -9.0, "album_peak": 1.0, "source": "measured"}, "3": null}}"""
    }
    private val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val url = chain.request().url
        asked += "${url.host}${url.encodedPath}?${url.query}"
        val (code, body) = answer(url.toString())
        if (code == 0) throw java.io.IOException("no network")
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }).build()

    private fun book() = SongLevelBook(desk, CoroutineScope(Dispatchers.Unconfined), prefs, kept, { MusicNextClient(it, http) }, { "https://home" })
    private fun row(name: String, id: Int?, album: String?, base: String? = "https://box", type: String = "track") =
        SongLevelBook.Row(name, SameAlbum.Song(type, album, base?.let { "$it/api/player/stream/track/$id" }), id, base)

    private fun SongLevelBook.queue(vararg rows: SongLevelBook.Row, shuffled: Boolean = false) = follow(rows.toList(), 0, shuffled) { it }

    /** the answer comes on another thread */
    private fun until(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!ok()) {
            check(System.currentTimeMillis() < end) { "$what: ${asked.size} asked, a ${desk.dbOf("a")}, b ${desk.dbOf("b")}" }
            Thread.sleep(5)
        }
    }

    private fun mode(m: LevelMode) = prefs.putString("loudness_mode", m.key)

    @Test
    fun `off asks nobody and changes nothing`() {
        book().queue(row("a", 1, "5"))
        assertEquals(emptyList<String>(), asked)
        assertEquals(0f, desk.dbOf("a"), 0f)
    }

    @Test
    fun `the queue is asked about once, and an album in order plays by its album`() {
        mode(LevelMode.SMART)
        val book = book()
        val queue = arrayOf(row("a", 1, "5"), row("b", 2, "5"), row("c", 3, "6"), row("talk", 9, null, type = "podcast"), row("found", null, null))
        book.queue(*queue)
        until("levels") { desk.dbOf("a") == -9f && desk.dbOf("b") == -9f }
        assertEquals(listOf("box/api/player/loudness?ids=1,2,3"), asked.toList())
        assertEquals("not measured yet", -6f, desk.dbOf("c"), 0f)
        assertEquals("nobody can know", -6f, desk.dbOf("found"), 0f)
        assertEquals("a podcast is left alone", 0f, desk.dbOf("talk"), 0f)

        // shuffled, each song by itself. only the one that wasn't measured is asked about again
        book.queue(*queue, shuffled = true)
        assertEquals(-7f, desk.dbOf("a"), 0f)
        assertEquals(-2f, desk.dbOf("b"), 0f)
        until("asked again") { asked.size == 2 }
        assertEquals("box/api/player/loudness?ids=3", asked.last())
    }

    @Test
    fun `the setting is heard at once`() {
        mode(LevelMode.TRACK)
        val book = book()
        book.queue(row("a", 1, "5"))
        until("levels") { desk.dbOf("a") == -7f }
        prefs.putFloat("loudness_target", -14f)
        assertEquals(-3f, desk.dbOf("a"), 0f)
        mode(LevelMode.OFF)
        assertEquals(0f, desk.dbOf("a"), 0f)
    }

    @Test
    fun `a download plays at the level it had, with no server in reach`() {
        mode(LevelMode.TRACK)
        val home = row("a", 1, "5", base = null)
        book().queue(home)
        until("levels") { desk.dbOf("a") == -7f }
        assertTrue(asked.single().startsWith("home/"))

        // the app starts again in a plane
        answer = { 0 to "" }
        desk.lay(emptyMap())
        val book = book()
        book.queue(home)
        assertEquals(-7f, desk.dbOf("a"), 0f)
        // the same number on another server is another song
        book.queue(row("b", 1, "5", base = "https://other"))
        assertEquals(-6f, desk.dbOf("b"), 0f)
    }

    @Test
    fun `it asks again after the network was gone, and never an older server`() {
        mode(LevelMode.TRACK)
        answer = { 0 to "" }
        val book = book()
        book.queue(row("a", 1, "5"))
        until("asked") { asked.size == 1 }
        Thread.sleep(50)
        answer = { 404 to "{}" }
        book.queue(row("a", 1, "5"))
        until("asked again") { asked.size == 2 }
        Thread.sleep(50)
        book.queue(row("a", 1, "5"))
        Thread.sleep(50)
        assertEquals(2, asked.size)
    }
}
