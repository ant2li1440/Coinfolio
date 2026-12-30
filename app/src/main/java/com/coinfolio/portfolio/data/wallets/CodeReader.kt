package com.coinfolio.portfolio.data.wallets

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** Finds a QR code in a camera's picture, on this phone: neither the picture nor what the code says goes anywhere. */
object CodeReader {
    private val HINTS = mapOf(DecodeHintType.TRY_HARDER to true)

    /**
     * What the code in a picture of [width] × [height] says; null when none is read. [light] is how light each point
     * is, a byte each, in rows of [stride] bytes. Light codes on dark, as wallets draw them in a dark theme, are read
     * too.
     */
    fun read(light: ByteArray, stride: Int, width: Int, height: Int): String? {
        val picture = PlanarYUVLuminanceSource(light, stride, height, 0, 0, width, height, false)
        return decoded(picture) ?: decoded(picture.invert())
    }

    private fun decoded(picture: LuminanceSource): String? = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(picture)), HINTS).text
    } catch (_: ReaderException) {
        null
    }
}
