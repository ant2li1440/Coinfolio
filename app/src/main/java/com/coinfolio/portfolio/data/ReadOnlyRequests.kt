package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.Exchanges.BINANCE
import com.coinfolio.portfolio.data.Exchanges.BYBIT
import com.coinfolio.portfolio.data.Exchanges.COINBASE
import com.coinfolio.portfolio.data.Exchanges.KRAKEN
import com.coinfolio.portfolio.data.Exchanges.OKX
import java.net.URI

/**
 * Every request the app may send an exchange, and no other: each only reads. The method alone does not tell that (one
 * GET of Binance's changes the account, and Kraken reads by POST), so they are listed one by one; what is not here
 * never leaves the phone, whatever the code asks for.
 */
internal object ReadOnlyRequests {
    private val HOSTS = mapOf(
        BINANCE to "api.binance.com", OKX to "www.okx.com", BYBIT to "api.bybit.com",
        COINBASE to "api.coinbase.com", KRAKEN to "api.kraken.com",
    )

    /** Kraken's trial order, by which a key that may trade is known: it leaves only as a check, never as an order. */
    private const val TRIAL = "POST /0/private/AddOrder"

    private val ALLOWED = mapOf(
        BINANCE to setOf(
            "GET /api/v3/time", "GET /api/v3/ticker/price", "GET /api/v3/account", "GET /api/v3/myTrades",
            "GET /sapi/v1/account/apiRestrictions", "POST /sapi/v1/asset/get-funding-asset",
            "GET /sapi/v1/simple-earn/flexible/position", "GET /sapi/v1/simple-earn/locked/position",
            "GET /sapi/v1/onchain-yields/locked/position", "GET /sapi/v1/soft-staking/list",
            "GET /sapi/v2/eth-staking/account", "GET /sapi/v1/eth-staking/eth/history/rateHistory",
            "GET /sapi/v1/sol-staking/account", "GET /sapi/v1/sol-staking/sol/history/rateHistory",
            "GET /sapi/v1/capital/deposit/hisrec", "GET /sapi/v1/capital/withdraw/history",
            "GET /sapi/v1/simple-earn/flexible/history/rewardsRecord",
            "GET /sapi/v1/simple-earn/locked/history/rewardsRecord",
            "GET /sapi/v1/onchain-yields/locked/history/rewardsRecord",
            "GET /sapi/v1/soft-staking/history/rewardsRecord",
            "GET /sapi/v1/eth-staking/eth/history/wbethRewardsHistory",
            "GET /sapi/v1/sol-staking/sol/history/bnsolRewardsHistory",
        ),
        OKX to setOf(
            "GET /api/v5/account/config", "GET /api/v5/account/balance", "GET /api/v5/asset/balances",
            "GET /api/v5/finance/savings/balance", "GET /api/v5/market/tickers", "GET /api/v5/trade/fills-history",
            "GET /api/v5/asset/deposit-history", "GET /api/v5/asset/withdrawal-history",
            "GET /api/v5/finance/savings/lending-history",
            "GET /api/v5/finance/savings/lending-rate-history", "GET /api/v5/finance/staking-defi/orders-active",
            "GET /api/v5/finance/staking-defi/eth/balance", "GET /api/v5/finance/staking-defi/eth/apy-history",
            "GET /api/v5/finance/staking-defi/sol/balance", "GET /api/v5/finance/staking-defi/sol/apy-history",
        ),
        BYBIT to setOf(
            "GET /v5/market/time", "GET /v5/market/tickers", "GET /v5/user/query-api", "GET /v5/account/wallet-balance",
            "GET /v5/asset/transfer/query-account-coins-balance", "GET /v5/earn/position", "GET /v5/earn/product",
            "GET /v5/earn/fixed-term/position", "GET /v5/earn/yield",
        ),
        COINBASE to setOf(
            "GET /api/v3/brokerage/time", "GET /api/v3/brokerage/key_permissions", "GET /api/v3/brokerage/accounts",
            "GET /api/v3/brokerage/market/products",
        ),
        KRAKEN to setOf(
            "GET /0/public/Assets", "GET /0/public/AssetPairs", "GET /0/public/Ticker", "POST /0/private/Balance",
            "POST /0/private/GetApiKeyInfo", "POST /0/private/WithdrawInfo", "POST /0/private/Earn/Allocations",
            "POST /0/private/Earn/Strategies", TRIAL,
        ),
    )

    /** Fails unless the request of [url] by [method] with the form [body] is one the app may send [exchange]. */
    fun check(exchange: String, method: String, url: String, body: String) {
        val uri = URI(url.substringBefore('?'))
        val request = "$method ${uri.path}"
        check(uri.scheme == "https" && uri.host == HOSTS[exchange] && request in ALLOWED[exchange].orEmpty()) {
            "Not a request that only reads: $exchange $request"
        }
        check(request != TRIAL || "validate=true" in body.split('&')) { "Kraken's trial order must be a trial" }
    }
}
