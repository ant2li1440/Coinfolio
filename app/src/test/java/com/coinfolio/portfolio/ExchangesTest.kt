package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.Exchanges
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExchangesTest {
    @Test fun binanceSignatureMatchesTheDocumentedExample() {
        assertEquals("c8db56825ae71d6d79447849e617115f4a920fa2acdcab2b053c4b2838bd6b71",
            Exchanges.binanceSignature(
                "symbol=LTCBTC&side=BUY&type=LIMIT&timeInForce=GTC&quantity=1&price=0.1&recvWindow=5000" +
                    "&timestamp=1499827319559",
                "NhqPtmdSJYdKjVHjA7PZj4Mge3R5YNiP1e3UZjInClVN65XAbvqqM6A7H5fATj0j"))
    }

    @Test fun okxSignatureIsBase64HmacOfTimeMethodPathBody() {
        assertEquals("HiZhvSfMtWJA3uUIVXV3a/bSXNPCWvYFXoGCVS8V4zY=",
            Exchanges.okxSignature("2020-12-08T09:08:57.715Z", "GET", "/api/v5/account/balance?ccy=BTC", "",
                "22582BD0CFF14C41EDBF1AB98506286D"))
    }

    @Test fun onlyReadOnlyBinanceKeysAreAccepted() {
        assertTrue(Exchanges.binanceReadOnly(JSONObject("""{"ipRestrict":false,"enableReading":true,
            "enableWithdrawals":false,"enableSpotAndMarginTrading":false,"enableInternalTransfer":false,"enableMargin":false,"enableFutures":false,
            "permitsUniversalTransfer":false,"enableVanillaOptions":false}""")))
        assertFalse(
            Exchanges.binanceReadOnly(JSONObject("""{"enableReading":true,"enableSpotAndMarginTrading":true}""")))
        assertFalse(
            Exchanges.binanceReadOnly(JSONObject("""{"enableReading":true,"enableWithdrawals":true}""")))
        assertFalse(Exchanges.binanceReadOnly(JSONObject("""{"enableReading":true,"permitsUniversalTransfer":true}""")))
        assertFalse(Exchanges.binanceReadOnly(JSONObject("""{"enableReading":false}""")))
    }

    @Test fun onlyReadOnlyOkxKeysAreAccepted() {
        assertTrue(Exchanges.okxReadOnly("read_only"))
        assertFalse(Exchanges.okxReadOnly("read_only,trade"))
        assertFalse(Exchanges.okxReadOnly("read_only,withdraw"))
        assertFalse(Exchanges.okxReadOnly(""))
    }

    @Test fun snapshotTotalsOnlyPricedBalances() {
        val s = Exchanges.Snapshot("binance", 0, listOf(Exchanges.Balance("BTC", 0.5, 60000.0),
            Exchanges.Balance("USDT", 120.0, 1.0), Exchanges.Balance("XYZ", 10.0, null)))
        assertEquals(30120.0, s.total, 1e-9)
        assertEquals(listOf("XYZ"), s.unpriced)
    }
}
