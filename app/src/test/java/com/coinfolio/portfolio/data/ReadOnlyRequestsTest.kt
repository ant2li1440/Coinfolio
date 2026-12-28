package com.coinfolio.portfolio.data

import org.junit.Assert.assertThrows
import org.junit.Test

/** What may leave the phone for an exchange: only the requests the app knows to read. */
class ReadOnlyRequestsTest {
    private fun allowed(exchange: String, method: String, url: String, body: String = "") =
        ReadOnlyRequests.check(exchange, method, url, body)

    private fun refused(exchange: String, method: String, url: String, body: String = "") {
        assertThrows("$method $url", IllegalStateException::class.java) { allowed(exchange, method, url, body) }
    }

    @Test fun whatReadsMayLeave() {
        allowed("binance", "GET", "https://api.binance.com/api/v3/account?timestamp=1&signature=2")
        allowed("binance", "POST", "https://api.binance.com/sapi/v1/asset/get-funding-asset?timestamp=1")
        allowed("okx", "GET", "https://www.okx.com/api/v5/asset/balances")
        allowed("kraken", "POST", "https://api.kraken.com/0/private/Balance", "nonce=1")
    }

    @Test fun whatTradesOrMovesMayNot() {
        refused("binance", "POST", "https://api.binance.com/api/v3/order?symbol=BTCUSDT")
        refused("binance", "POST", "https://api.binance.com/api/v3/account")
        refused("binance", "POST", "https://api.binance.com/sapi/v1/capital/withdraw/apply?coin=BTC")
        // A GET by its method, and yet it changes the account.
        refused("binance", "GET", "https://api.binance.com/sapi/v1/soft-staking/set?softStaking=true")
        refused("okx", "POST", "https://www.okx.com/api/v5/asset/withdrawal")
        refused("bybit", "POST", "https://api.bybit.com/v5/order/create")
        refused("coinbase", "POST", "https://api.coinbase.com/api/v3/brokerage/orders")
        refused("kraken", "POST", "https://api.kraken.com/0/private/Withdraw", "nonce=1")
        refused("somewhere", "GET", "https://api.binance.com/api/v3/time")
    }

    @Test fun aKeyGoesToItsOwnExchangeAloneAndEncrypted() {
        refused("binance", "GET", "http://api.binance.com/api/v3/account")
        refused("binance", "GET", "https://api.binance.com.example.org/api/v3/account")
        refused("okx", "GET", "https://api.binance.com/api/v3/account")
    }

    @Test fun krakensTrialOrderLeavesOnlyAsATrial() {
        val order = "nonce=1&ordertype=limit&type=buy"
        allowed("kraken", "POST", "https://api.kraken.com/0/private/AddOrder", "$order&validate=true")
        refused("kraken", "POST", "https://api.kraken.com/0/private/AddOrder", order)
        refused("kraken", "POST", "https://api.kraken.com/0/private/AddOrder", "$order&validate=false")
        refused("kraken", "POST", "https://api.kraken.com/0/private/AddOrder", "$order&note=validate%3Dtrue")
    }
}
