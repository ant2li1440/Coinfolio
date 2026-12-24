package com.coinfolio.portfolio.domain

import java.util.Locale

/**
 * What an exchange holds of one asset, as the exchange names and prices it: [ticker] is the exchange's own (ETH; read
 * in any case, kept upper-case), [price] is in USD for one and is taken only when it is one, finite and above zero.
 */
class ExchangeBalance(val exchange: String, ticker: String, val quantity: Double, price: Double?) {
    val ticker: String = ticker.trim().uppercase(Locale.ROOT)

    val price: Double? = price?.takeIf { it.isFinite() && it > 0 }

    /** What it is worth in USD; null without a price, and when it cannot be counted. */
    val value: Double? = this.price?.let { it * quantity }?.takeIf { it.isFinite() }

    /** Something is held: a quantity above zero. */
    internal val counts: Boolean get() = quantity.isFinite() && quantity > 0
}

/** The coin an exchange's ticker is: its CoinGecko id, or null when it is no coin the app knows for sure. */
fun interface CoinOfTicker {
    fun of(ticker: String): String?
}

/**
 * One asset of the list: a coin the portfolio records, an asset the exchanges hold, or both when that asset is the
 * coin. [coin] is its CoinGecko id, null for an asset of an exchange that is no coin the app knows; [recorded] is what
 * the portfolio records of it (purchases, sales, operations), null when it records none; [held] is what each exchange
 * holds of it, in the order given.
 */
class AssetLine internal constructor(
    val coin: String?,
    val recorded: PortfolioAnalytics.Row?,
    val held: List<ExchangeBalance>,
    val marketRank: Int?,
) {
    /** The exchanges' ticker of the asset; null for a coin they do not hold. */
    val ticker: String? = held.firstOrNull()?.ticker

    /** What tells the line from the others: the coin, or, for an asset that is no known coin, its ticker. */
    val key: String = coin ?: (AssetList.TICKER_KEY + ticker)

    /** How much the exchanges hold of it. */
    val heldQuantity: Double = held.sumOf { it.quantity }

    /** The exchanges that hold it, each once, in the order given. */
    val exchanges: List<String> = held.map { it.exchange }.distinct()

    /**
     * USD value of what the exchanges hold of it, by their own prices: 0 when they hold none, null when they hold
     * some and price none of it. A balance without a price counts as nothing next to a priced one.
     */
    val heldValue: Double? = when {
        held.isEmpty() -> 0.0
        held.all { it.value == null } -> null
        else -> held.sumOf { it.value ?: 0.0 }
    }

    /**
     * What the exchanges price one of it at, in USD: the value of what they price over how much that is, so two
     * exchanges with two prices give the price between them by how much each holds. Null when none prices it.
     */
    val heldPrice: Double? = held.filter { it.value != null }.let { priced ->
        (priced.sumOf { it.value ?: 0.0 } / priced.sumOf { it.quantity }).takeIf { it.isFinite() && it > 0 }
    }

    /**
     * USD value of the line: what is recorded at the coin's quote and what the exchanges hold at their prices, added
     * up. Null while what is recorded has no value (no quote, a broken balance), and for an asset only held that no
     * exchange prices.
     */
    val value: Double? = if (recorded == null) heldValue else recorded.value?.let { it + (heldValue ?: 0.0) }

    /** The portfolio records the coin as sold out: no quantity is left of what was bought. */
    val soldOut: Boolean
        get() = recorded?.holding?.let { it.balanceValid && it.quantity == 0.0 && it.purchasedQuantity > 0 } == true
}

/**
 * The assets of a portfolio with what the connected exchanges hold: each coin once, whoever holds it, so that 5 ETH
 * on one exchange, 10 ETH on another and 2 ETH recorded as purchases are one line of 17 ETH.
 *
 * The exchanges add to the value only. What they hold has no purchase price, so what is invested and the result stay
 * the portfolio's own ([recorded]), counted from its records as before; nothing here changes them.
 */
class AssetList private constructor(val recorded: PortfolioAnalytics.Snapshot, val lines: List<AssetLine>) {
    /** USD value of everything the exchanges hold and price. */
    val heldValue: Double = lines.sumOf { it.heldValue ?: 0.0 }

    /** The tickers an exchange holds without a price: they count as nothing. */
    val unpriced: List<String> =
        lines.flatMap { line -> line.held.filter { it.value == null }.map { it.ticker } }.distinct()

    /** An exchange holds something. */
    val held: Boolean get() = lines.any { it.held.isNotEmpty() }

    /**
     * What the portfolio is worth with what the exchanges hold, in USD; null while the value of what is recorded is
     * not known (a coin without a quote, a broken balance), as on the home page.
     */
    val value: Double? = recorded.totalValue
        ?.takeIf { recorded.complete }
        ?.let { it + heldValue }
        ?.takeIf { it.isFinite() }

    /**
     * The lines in the order of [mode], as [PortfolioAnalytics.sorted] orders the portfolio's own rows: by value, the
     * largest first ([PortfolioAnalytics.SORT_SHARE]), or by market rank ([PortfolioAnalytics.SORT_RANK]); a line
     * without the figure goes last, and equal lines go by their [AssetLine.key].
     */
    fun sorted(mode: String): List<AssetLine> {
        val order = if (mode == PortfolioAnalytics.SORT_RANK) {
            compareBy<AssetLine, Int?>(nullsLast()) { it.marketRank }
        } else {
            compareBy<AssetLine, Double?>(nullsLast(reverseOrder())) { it.value }
        }
        return lines.sortedWith(order.thenBy { it.key })
    }

    companion object {
        /** Before the ticker in the [AssetLine.key] of an asset that is no known coin; no coin id has a colon. */
        const val TICKER_KEY = "exchange:"

        /**
         * [recorded] with [balances]: a balance joins the row of the coin its ticker is ([coins]), balances of one
         * coin or of one unknown ticker make one line, and a balance of nothing (zero, less, not a number) is left
         * out. The recorded rows come first, in their order; then what only the exchanges hold, as first met. [ranks]
         * are the market ranks by coin id, for the coins only held.
         */
        @JvmStatic
        fun of(
            recorded: PortfolioAnalytics.Snapshot,
            balances: List<ExchangeBalance>,
            coins: CoinOfTicker,
            ranks: Map<String, Int>,
        ): AssetList {
            val held = LinkedHashMap<String, MutableList<ExchangeBalance>>()
            val coinOf = HashMap<String, String>()
            for (balance in balances) {
                if (!balance.counts) continue
                val coin = coins.of(balance.ticker)?.takeIf { Portfolio.validCoinId(it) }
                val key = coin ?: (TICKER_KEY + balance.ticker)
                held.getOrPut(key) { ArrayList() }.add(balance)
                if (coin != null) coinOf[key] = coin
            }
            val lines = ArrayList<AssetLine>()
            for (row in recorded.rows) {
                lines.add(AssetLine(row.coin, row, held.remove(row.coin).orEmpty(), row.marketRank))
            }
            for ((key, list) in held) {
                val coin = coinOf[key]
                lines.add(AssetLine(coin, null, list, coin?.let { ranks[it] }?.takeIf { it > 0 }))
            }
            return AssetList(recorded, lines)
        }
    }
}
