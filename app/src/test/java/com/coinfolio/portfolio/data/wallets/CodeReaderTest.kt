package com.coinfolio.portfolio.data.wallets

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** QR codes read in pictures as a camera gives them: a part of the picture, turned, light on dark, in longer rows. */
class CodeReaderTest {
    /** A picture of a code that says [text], [side] wide, turned by [turn] radians, its squares [dark] on [light]. */
    private fun picture(text: String, side: Int, turn: Double = 0.0, dark: Int = 30, light: Int = 220): ByteArray {
        val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, side, side)
        val picture = ByteArray(ROW * HEIGHT) { light.toByte() }
        for (y in 0 until HEIGHT) {
            for (x in 0 until WIDTH) {
                val (across, down) = x - WIDTH / 2.0 to y - HEIGHT / 2.0
                val codeX = (across * cos(turn) + down * sin(turn) + side / 2.0).toInt()
                val codeY = (down * cos(turn) - across * sin(turn) + side / 2.0).toInt()
                val on = codeX in 0 until side && codeY in 0 until side && code[codeX, codeY]
                if (on) picture[y * ROW + x] = dark.toByte()
            }
        }
        return picture
    }

    private fun read(picture: ByteArray) = CodeReader.read(picture, ROW, WIDTH, HEIGHT)

    @Test fun aCodeIsReadInThePicture() {
        assertEquals(ADDRESS, read(picture(ADDRESS, 300)))
        assertEquals("Upside down", ADDRESS, read(picture(ADDRESS, 300, Math.PI)))
        assertEquals("Turned a little", ADDRESS, read(picture(ADDRESS, 400, 0.2)))
        assertEquals("An account's key", KEY, read(picture(KEY, 500)))
    }

    @Test fun aLightCodeOnDarkIsRead() = assertEquals(ADDRESS, read(picture(ADDRESS, 300, dark = 230, light = 20)))

    @Test fun aPictureWithoutACodeSaysNothing() {
        assertNull(read(ByteArray(ROW * HEIGHT)))
        assertNull(read(ByteArray(ROW * HEIGHT) { (it * 31 % 251).toByte() }))
    }

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
        const val ROW = 1344
        const val ADDRESS = "ethereum:0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
        val KEY = "xpub" + "6BiVtCpG9fQPxnPmHXG8PhtzQdWC2Su4qWu6XW9tpWFYhxydCLJGrWBJZ".repeat(2).take(107)
    }
}
