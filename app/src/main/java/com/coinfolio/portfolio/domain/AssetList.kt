package com.coinfolio.portfolio.domain

import java.util.Locale
import kotlin.math.max

/**
 * What an exchange holds of one asset, as the exchange names and prices it: [ticker] is the exchange's own (ETH; read
 * in any case, kept upper-case), [price] is in USD for one and is taken only when it is one, finite and above zero.
 *
 * A wallet connected on this phone holds coins as an exchange does: [exchange] is then the wallet
 * (ConnectedWallet.holder), and all that is said of the exchanges here is said of the wallets too. A wallet knows
 * which [coin] it holds, a CoinGecko id, by its network and contract; an exchange gives a ticker alone, and null here.
 *
 * [inRecords] says the portfolio's records account for it already: they hold the purchases and sales worked out of
 * the exchange's history, which come to this balance. Such a balance tells where the coins are and adds nothing to
 * them.
 */
class ExchangeBalance @JvmOverloads constructor(
    val exchange: String,
    ticker: String,
    val quantity: Double,
    price: Double?,
    val inRecords: Boolean = false,
    val coin: String? = null,
) {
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
 * holds of it, in the order given. Some of what is recorded may be with none of them for now ([away]): coins on their
 * way from an exchange to a wallet.
 */
class AssetLine internal constructor(
    val coin: String?,
    val recorded: PortfolioAnalytics.Row?,
    val held: List<ExchangeBalance>,
    val marketRank: Int?,
    away: Double = 0.0,
) {
    /** The exchanges' ticker of the asset; null for a coin they do not hold. */
    val ticker: String? = held.firstOrNull()?.ticker

    /** What tells the line from the others: the coin, or, for an asset that is no known coin, its ticker. */
    val key: String = coin ?: (AssetList.TICKER_KEY + ticker)

    /**
     * What the exchanges hold of it over what is recorded: all of it, but the balances the records account for
     * already ([ExchangeBalance.inRecords]). Without a record of the coin nothing accounts for any.
     */
    val added: List<ExchangeBalance> = if (recorded == null) held else held.filter { !it.inRecords }

    /** How much the exchanges hold of it. */
    val heldQuantity: Double = held.sumOf { it.quantity }

    /** How much of it the exchanges hold over what is recorded. */
    val addedQuantity: Double = added.sumOf { it.quantity }

    /** How much of what is recorded the exchanges hold: the balances the records account for. */
    private val countedQuantity: Double = if (added.size == held.size) 0.0 else heldQuantity - addedQuantity

    /** The exchanges that hold it, each once, in the order given. */
    val exchanges: List<String> = held.map { it.exchange }.distinct()

    /**
     * USD value of what the exchanges hold of it over what is recorded ([added]), by their own prices: 0 when they
     * hold none, null when they hold some and price none of it. A balance without a price counts as nothing next to
     * a priced one.
     */
    val heldValue: Double? = when {
        added.isEmpty() -> 0.0
        added.all { it.value == null } -> null
        else -> added.sumOf { it.value ?: 0.0 }
    }

    /** How much is recorded of it; less than nothing when its records do not add up. */
    private val ownQuantity: Double = recorded?.holding?.quantity ?: 0.0

    /** How much of it there is: what is recorded and what the exchanges hold over that. */
    val quantity: Double get() = ownQuantity + addedQuantity

    /**
     * The part of what is recorded that the exchanges hold ([countedQuantity]): all of it at most, and all of it
     * when the two differ no more than sums of the same amounts made in another order do.
     */
    private val countedPart: Double = part(countedQuantity)

    /** The records account for some of what the exchanges hold of it. */
    val inRecords: Boolean get() = countedPart > 0

    /**
     * USD value of what is recorded that the exchanges hold: that part ([countedPart]) of the recorded value. 0 when
     * there is none, and while what is recorded has no value.
     */
    val countedValue: Double = recorded?.value?.let { it * countedPart } ?: 0.0

    /** USD value of what is recorded besides what the exchanges hold of it; 0 while it has no value. */
    val besideValue: Double = recorded?.value?.let { it - countedValue } ?: 0.0

    /**
     * What [balance], one of [held], is worth in USD in the line's value: by the exchange's own price when it is
     * held over what is recorded, and its part of [countedValue] by its quantity when the records account for it.
     * Null for a balance that counts as nothing.
     */
    fun worth(balance: ExchangeBalance): Double? =
        if (balance in added) balance.value else (countedValue * balance.quantity / countedQuantity).takeIf { it > 0 }

    /**
     * The same coins may be counted twice: the exchanges hold the coin, and the records hold some of it that they
     * did not take from the exchanges' histories, which may be those very coins written down by hand.
     */
    val twice: Boolean = held.isNotEmpty() && ownQuantity > 0 && part(countedQuantity + away) < 1.0

    /**
     * What the exchanges price one of it at, in USD: the value of what they price over how much that is, so two
     * exchanges with two prices give the price between them by how much each holds. Null when none prices it.
     */
    val heldPrice: Double? = held.filter { it.value != null }.let { priced ->
        (priced.sumOf { it.value ?: 0.0 } / priced.sumOf { it.quantity }).takeIf { it.isFinite() && it > 0 }
    }

    /**
     * USD value of the line: what is recorded at the coin's quote and what the exchanges hold over that at their
     * prices, added up. Null while what is recorded has no value (no quote, a broken balance), and for an asset only
     * held that no exchange prices.
     */
    val value: Double? = if (recorded == null) heldValue else recorded.value?.let { it + (heldValue ?: 0.0) }

    /** The portfolio records the coin as sold out: no quantity is left of what was bought. */
    val soldOut: Boolean
        get() = recorded?.holding?.let { it.balanceValid && it.quantity == 0.0 && it.purchasedQuantity > 0 } == true

    /** What part of what is recorded [quantity] is, 1 at most. */
    private fun part(quantity: Double): Double = when {
        quantity <= 0 -> 0.0
        ownQuantity - quantity > max(ownQuantity, quantity) * SAME_QUANTITY -> quantity / ownQuantity
        else -> 1.0
    }

    private companion object {
        /** Two quantities this near, as a part of the larger, are one: sums of the same amounts in another order. */
        const val SAME_QUANTITY = 1e-9
    }
}

/**
 * The assets of a portfolio with what the connected exchanges hold: each coin once, whoever holds it, so that 5 ETH
 * on one exchange, 10 ETH on another and 2 ETH recorded as purchases are one line of 17 ETH.
 *
 * What the exchanges hold over the records adds to the value only: it has no purchase price, so what is invested and
 * the result stay those of the records ([recorded]); nothing here changes them. A balance the records account for
 * already ([ExchangeBalance.inRecords]) is in all of those figures through the records, and is not added again.
 */
class AssetList private constructor(val recorded: PortfolioAnalytics.Snapshot, val lines: List<AssetLine>) {
    /** USD value of everything the exchanges hold over the records and price. */
    val heldValue: Double = lines.sumOf { it.heldValue ?: 0.0 }

    /** The part of [heldValue] of those holders whose id begins with [prefix], as the ids of the wallets do. */
    fun heldValue(prefix: String): Double =
        lines.flatMap { it.added }.filter { it.exchange.startsWith(prefix) }.sumOf { it.value ?: 0.0 }

    /** The tickers an exchange holds over the records without a price: they count as nothing. */
    val unpriced: List<String> =
        lines.flatMap { line -> line.added.filter { it.value == null }.map { it.ticker } }.distinct()

    /** The exchanges and the wallets that hold something over the records, each once. */
    val holders: Set<String> = lines.flatMap { line -> line.added.map { it.exchange } }.toSet()

    /** An exchange holds something over the records. */
    val held: Boolean get() = holders.isNotEmpty()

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
         * [recorded] with [balances]: a balance joins the row of its coin, or, when it names none, of the coin its
         * ticker is ([coins]); balances of one coin or of one unknown ticker make one line, and a balance of nothing
         * (zero, less, not a number) is left out. The recorded rows come first, in their order; then what only the
         * exchanges hold, as first met. [ranks] are the market ranks by coin id, for the coins only held; [away] is how
         * much of each coin the records account for that is on its way to a wallet.
         */
        @JvmStatic @JvmOverloads
        fun of(
            recorded: PortfolioAnalytics.Snapshot,
            balances: List<ExchangeBalance>,
            coins: CoinOfTicker,
            ranks: Map<String, Int>,
            away: Map<String, Double> = emptyMap(),
        ): AssetList {
            val held = LinkedHashMap<String, MutableList<ExchangeBalance>>()
            val coinOf = HashMap<String, String>()
            for (balance in balances) {
                if (!balance.counts) continue
                val coin = (balance.coin ?: coins.of(balance.ticker))?.takeIf { Portfolio.validCoinId(it) }
                val key = coin ?: (TICKER_KEY + balance.ticker)
                held.getOrPut(key) { ArrayList() }.add(balance)
                if (coin != null) coinOf[key] = coin
            }
            val lines = ArrayList<AssetLine>()
            for (row in recorded.rows) {
                val holders = held.remove(row.coin).orEmpty()
                lines.add(AssetLine(row.coin, row, holders, row.marketRank, away[row.coin] ?: 0.0))
            }
            for ((key, list) in held) {
                val coin = coinOf[key]
                lines.add(AssetLine(coin, null, list, coin?.let { ranks[it] }?.takeIf { it > 0 }))
            }
            return AssetList(recorded, lines)
        }
    }
}
