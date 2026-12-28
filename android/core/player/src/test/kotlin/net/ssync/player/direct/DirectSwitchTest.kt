package net.ssync.player.direct

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder

class DirectSwitchTest {
    private val asked = mutableListOf<String>()
    private var on = false
    private var fits = true
    private val heard = mutableListOf<Short>()

    private fun way(name: String, floats: Int) = Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, m, args ->
        asked += name + "." + m.name + if (m.name == "setVolume") " ${args[0]}" else ""
        when (m.returnType) {
            Boolean::class.javaPrimitiveType -> fits
            Int::class.javaPrimitiveType -> floats
            Long::class.javaPrimitiveType -> if (name == "usual") 1L else 2L
            else -> null
        }
    } as AudioSink

    private val visuals = object : TeeAudioProcessor.AudioBufferSink {
        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) { asked += "visuals $sampleRateHz $channelCount" }
        override fun handleBuffer(buffer: ByteBuffer) { while (buffer.remaining() >= 2) heard += buffer.getShort() }
    }
    private val sink = DirectSwitch(way("usual", 1), way("direct", 2), { on }, { asked += "let go" }, visuals)

    private fun pcm(encoding: Int) = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(encoding).setSampleRate(96_000).setChannelCount(2).build()

    private fun did(what: () -> Unit): List<String> {
        asked.clear()
        what()
        return asked.toList()
    }

    @Test
    fun theWayIsPickedWhenASoundBegins() {
        assertEquals(listOf("usual.configure"), did { sink.configure(pcm(C.ENCODING_PCM_16BIT), 0, null) })
        on = true
        assertEquals("not in the middle of one", listOf("usual.play"), did { sink.play() })
        assertEquals(listOf("usual.flush", "usual.reset", "direct.configure", "visuals 96000 2"), did { sink.configure(pcm(C.ENCODING_PCM_FLOAT), 0, null) })
        assertEquals(2L, sink.getCurrentPositionUs(false))
        assertEquals(listOf("direct.pause"), did { sink.pause() })
        on = false
        assertEquals(listOf("direct.flush", "direct.reset", "let go", "usual.configure"), did { sink.configure(pcm(C.ENCODING_PCM_16BIT), 0, null) })
    }

    @Test
    fun dolbyIsNoSongForADac() {
        on = true
        val dolby = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).setSampleRate(48_000).setChannelCount(6).build()
        assertEquals(listOf("usual.configure"), did { sink.configure(dolby, 0, null) })
        assertEquals(1, sink.getFormatSupport(dolby))
        assertEquals("floats are wanted there", 2, sink.getFormatSupport(pcm(C.ENCODING_PCM_FLOAT)))
        on = false
        assertEquals(1, sink.getFormatSupport(pcm(C.ENCODING_PCM_FLOAT)))
    }

    @Test
    fun bothKnowTheVolumeAndBothAreClosed() {
        assertEquals(listOf("usual.setVolume 0.5", "direct.setVolume 0.5"), did { sink.setVolume(0.5f) })
        assertTrue(did { sink.reset() }.containsAll(listOf("usual.reset", "direct.reset", "let go")))
        assertTrue(did { sink.release() }.containsAll(listOf("usual.release", "direct.release", "let go")))
    }

    @Test
    fun theVisualsHearEachPieceOnce() {
        on = true
        sink.configure(pcm(C.ENCODING_PCM_FLOAT), 0, null)
        val piece = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()).putFloat(0.5f).putFloat(-0.25f)
        piece.flip()
        fits = false
        repeat(3) { sink.handleBuffer(piece, 1_000, 1) }
        assertEquals(listOf<Short>(16_384, -8_192), heard)
        assertEquals("it's still all there for the dac", 8, piece.remaining())
        sink.handleBuffer(piece, 2_000, 1)
        assertEquals(4, heard.size)
        // back to the same place: it's heard again
        sink.flush()
        sink.handleBuffer(piece, 2_000, 1)
        assertEquals(6, heard.size)
    }
}
