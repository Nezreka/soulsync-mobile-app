package net.ssync.app.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import kotlin.math.floor

/** the dark squares of a code, row by row */
internal class QrSquares(val size: Int, private val dark: BooleanArray) {
    fun at(x: Int, y: Int) = dark[y * size + x]

    companion object {
        /** null: too long to be one */
        fun of(text: String): QrSquares? = runCatching {
            val m = Encoder.encode(text, ErrorCorrectionLevel.M).matrix
            QrSquares(m.width, BooleanArray(m.width * m.height) { m.get(it % m.width, it / m.width).toInt() == 1 })
        }.getOrNull()
    }
}

/** a code to scan. dark on white whatever the theme, with room around it, or a camera can't read it */
@Composable
internal fun QrCode(text: String, says: String, modifier: Modifier = Modifier) {
    val code = remember(text) { QrSquares.of(text) } ?: return
    Canvas(
        modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White)
            .semantics {
                contentDescription = says
                role = Role.Image
            },
    ) {
        // whole pixels: a line of light between two squares is a code that won't scan
        val cell = floor(size.minDimension / (code.size + 2 * QUIET)).coerceAtLeast(1f)
        val from = floor((size.minDimension - cell * code.size) / 2)
        for (y in 0 until code.size) for (x in 0 until code.size) {
            if (code.at(x, y)) drawRect(Color.Black, Offset(from + x * cell, from + y * cell), Size(cell, cell))
        }
    }
}

private const val QUIET = 4
