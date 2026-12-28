package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.domain.Portfolio.BalanceOperation
import com.coinfolio.portfolio.domain.Portfolio.Purchase
import java.time.ZoneId

/**
 * What an exchange's history comes to as records of a portfolio: [purchases] and [operations] (sales) that, counted
 * as the app counts any records, leave of each coin what the exchange holds of it.
 */
class ExchangeRecords(
    val purchases: List<Purchase>,
    val operations: List<BalanceOperation>,
    /** The ids of the records that are the app's estimates: coins that came or went without a trade it knows. */
    val estimated: Set<String>,
    /** The exchange's assets, by ticker, that the records account for; the others it knows by their balance alone. */
    val covered: Set<String>,
    /** The USD prices, by coin or currency and day, that would let more be recorded once they are known. */
    val unpriced: Set<Pair<Leg, String>>,
    /** What the app's estimate was of each record that the user has corrected ([with]), by the record's id. */
    val corrected: Map<String, Estimate> = emptyMap(),
) {
    /**
     * These records with the estimates among them as [corrections] say they were, by the estimate's id. A corrected
     * record is no estimate any more, and [corrected] tells what the estimate was. A correction of no estimate here
     * (its coins are explained since, or it is another exchange's) changes nothing, and neither does one that the
     * app's rules refuse: that estimate stays the app's.
     */
    fun with(corrections: Map<String, Correction>): ExchangeRecords {
        val was = HashMap<String, Estimate>()
        fun <T> said(id: String, date: String, price: Double, record: T, correct: Correction.(T) -> T): T {
            val correction = corrections[id]?.takeIf { id in estimated } ?: return record
            return try {
                correction.correct(record).also { was[id] = Estimate(date, price) }
            } catch (ignored: IllegalArgumentException) {
                record
            }
        }
        val bought = purchases.map { said(it.id, it.date, it.price, it, Correction::of) }
        val moved = operations.map { said(it.id, it.date, it.price, it, Correction::of) }
        return if (was.isEmpty()) this else ExchangeRecords(bought.sortedBy { it.date }, moved,
            estimated - was.keys, covered, unpriced, was)
    }
}

/**
 * The records of one exchange worked out from what is kept of it, with no other place of its owner known: see
 * [PortfolioLedger].
 */
class ExchangeLedger(
    private val exchange: String,
    coin: (String) -> String?,
    prices: DayPrices,
    zone: ZoneId,
    private val notes: Notes,
) {
    /** What is written on a sale made on the exchange ([sold]) and on one for coins that left it ([left]). */
    class Notes(val sold: String, val left: String)

    private val portfolio = PortfolioLedger(coin, prices, zone)

    /**
     * The records of [history]. [latest] are the USD prices of the exchange's assets, by ticker, as they were when
     * its balances were last read.
     */
    fun of(history: ExchangeHistory, latest: Map<String, Double>): ExchangeRecords =
        portfolio.of(listOf(PortfolioLedger.Source(exchange, history, latest, notes))).records.getValue(exchange)
}
