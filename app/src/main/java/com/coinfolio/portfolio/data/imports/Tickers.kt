package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.data.BinanceHistoryClient
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.Portfolio
import java.util.Locale

/** What a ticker in an exchange's file is in the app. */
sealed class Ticker {
    /** Dollars, a currency or one coin. */
    data class Known(val leg: Leg) : Ticker()

    /** One of several coins the user keeps under this symbol: the user says which. */
    data class Ambiguous(val symbol: String, val coins: List<Leg.Coin>) : Ticker()

    /** No coin the app knows by this symbol: the user says which coin it is, or leaves its trades out. */
    data class Unknown(val symbol: String) : Ticker()
}

/**
 * Tickers of exchanges' files matched to the app's coins, in this order:
 * - dollars and the coins pegged to them (USDT, USDC…, as the exchanges' balances count them): dollars;
 * - the currencies a purchase may be paid in (EUR, RUB…): that currency;
 * - the coins the user keeps ([own]) by their symbol; two or more under one symbol are for the user to choose from;
 * - the coins whose Binance ticker has been checked against CoinGecko, and the app's own list of coins.
 *
 * A symbol is never looked up by a coin search: tokens share symbols, and a wrong guess would count another coin's
 * prices. What is not matched here is for the user to say.
 */
class Tickers(own: List<Portfolio.Asset>) {
    private val owned: Map<String, List<Leg.Coin>> = own
        .groupBy { it.symbol.uppercase(Locale.ROOT) }
        .mapValues { (symbol, assets) -> assets.distinctBy { it.id }.map { Leg.Coin(it.id, symbol) } }

    /** What [ticker] (in any case, spaces around it dropped) is. */
    fun of(ticker: String): Ticker {
        val symbol = ticker.trim().uppercase(Locale.ROOT)
        val coins = owned[symbol].orEmpty()
        val known = catalog(symbol)
        return when {
            symbol in Exchanges.STABLE -> Ticker.Known(Leg.Usd)
            symbol in Deal.CURRENCIES -> Ticker.Known(Leg.Money(symbol))
            coins.size > 1 -> Ticker.Ambiguous(symbol, coins)
            coins.size == 1 -> Ticker.Known(coins.single())
            known != null -> Ticker.Known(Leg.Coin(known, symbol))
            else -> Ticker.Unknown(symbol)
        }
    }

    /**
     * The coin a balance of [ticker] on an exchange is counted under: the one coin the user keeps under this symbol,
     * else the checked or listed coin of it; null when the user keeps several under it, and when no coin is known by
     * it. Unlike [of], a coin pegged to dollars is that coin (USDT is Tether): here it is held, not paid with.
     */
    fun coin(ticker: String): String? {
        val symbol = ticker.trim().uppercase(Locale.ROOT)
        val coins = owned[symbol].orEmpty()
        return when (coins.size) {
            0 -> catalog(symbol)
            1 -> coins.single().id
            else -> null
        }
    }

    private fun catalog(symbol: String): String? = BinanceHistoryClient.coinOf(symbol)
        ?: Portfolio.ASSETS.firstOrNull { it.symbol == symbol }?.id

    companion object {
        /** What a pair may be quoted in: dollars and their coins, currencies, and the coins exchanges quote in. */
        private val QUOTES: List<String> = (Exchanges.STABLE + Deal.CURRENCIES + COIN_QUOTES)
            .sortedByDescending { it.length }

        private val SEPARATOR = Regex("[-/_ ]")

        /**
         * [pair] split into its base and quote tickers: at a dash, slash, underscore or space (BTC-USDT, BTC/USDT),
         * or, written together (BTCUSDT), before the longest quote it ends with. Null when it cannot be split.
         */
        @JvmStatic
        fun split(pair: String): Pair<String, String>? {
            val text = pair.trim().uppercase(Locale.ROOT)
            val parts = text.split(SEPARATOR).filter { it.isNotEmpty() }
            return when {
                parts.size == 2 -> parts[0] to parts[1]
                parts.size > 1 -> null
                else -> QUOTES.firstOrNull { text.length > it.length && text.endsWith(it) }
                    ?.let { quote -> text.removeSuffix(quote) to quote }
            }
        }
    }
}

/** Coins exchanges quote pairs in, besides dollars' coins: Binance's markets in them (ETHBTC, SOLBNB…). */
private val COIN_QUOTES = listOf("BTC", "ETH", "BNB", "SOL", "XRP", "TRX", "DOGE", "DOT")
