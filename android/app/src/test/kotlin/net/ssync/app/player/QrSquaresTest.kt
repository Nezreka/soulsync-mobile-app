package net.ssync.app.player

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrSquaresTest {
    /** as [QrCode] draws it: whole squares, white around */
    private fun read(code: QrSquares, cell: Int = 6): String {
        val side = (code.size + 8) * cell
        val pixels = IntArray(side * side) { i ->
            val x = i % side / cell - 4
            val y = i / side / cell - 4
            if (x in 0 until code.size && y in 0 until code.size && code.at(x, y)) 0x000000 else 0xFFFFFF
        }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))).text
    }

    @Test
    fun aCameraReadsTheLinkBack() {
        val link = "https://music.example.net:8443/share/" + "aZ09-_".repeat(8)
        assertEquals(link, read(QrSquares.of(link)!!))
    }

    @Test
    fun whatIsTooLongIsNoCode() = assertNull(QrSquares.of("x".repeat(5000)))
}
