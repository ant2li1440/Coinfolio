package com.coinfolio.portfolio.data.wallets.connect

import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.Decoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The code drawn for a wallet on another phone says the link it was made of. */
class QrCodeTest {
    @Test fun theCodeSaysItsText() {
        val link = TonConnect(ConnectionKeys.fresh())
            .request("https://app.tonkeeper.com/ton-connect", "https://example.com/manifest.json", null)
        val code = QrCode.of(link)
        val seen = BitMatrix(code.size)
        for (y in 0 until code.size) for (x in 0 until code.size) if (code.dark(x, y)) seen.set(x, y)
        assertEquals(link, Decoder().decode(seen).text)
        assertTrue("Still coarse enough for a camera: ${code.size}", code.size <= 85)
    }

    /** One square of every code is dark whatever it says, and the one mirrored to it is not. */
    @Test fun theCodeIsNotMirrored() {
        val codes = (1..20).map { QrCode.of("code $it") }
        assertTrue(codes.all { it.dark(8, it.size - 8) })
        assertFalse(codes.all { it.dark(it.size - 8, 8) })
    }
}
