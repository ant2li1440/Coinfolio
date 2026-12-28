package com.coinfolio.portfolio.data.wallets.connect

import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** A text as a QR code: [size] squares a side, the empty margin around it not counted, and which are [dark]. */
class QrCode private constructor(val size: Int, private val squares: BooleanArray) {
    /** Whether the square in the column [x] and the row [y] is dark. */
    fun dark(x: Int, y: Int): Boolean = squares[y * size + x]

    companion object {
        /** The empty margin a camera needs around the code, in its squares. */
        const val MARGIN = 4

        /** The code that says [text]: it is still read with a seventh of it spoilt. */
        fun of(text: String): QrCode {
            val drawn = Encoder.encode(text, ErrorCorrectionLevel.M).matrix
            val size = drawn.width
            return QrCode(size, BooleanArray(size * size) { drawn[it % size, it / size].toInt() == 1 })
        }
    }
}
