package com.coinfolio.portfolio.data

import android.content.Context
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.data.imports.Tickers
import com.coinfolio.portfolio.domain.Portfolio
import java.time.ZoneId

/**
 * What the exchanges counted in a portfolio add to its records: the [purchases] and [operations] (sales) their
 * histories come to ([PortfolioLedger]), one exchange after another, with the estimates among them as the user has
 * corrected them ([ExchangeCorrections]). They are worked out, never stored: no part of the portfolio's records in
 * the cloud, of a backup or of an export.
 */
@Suppress("LongParameterList") // the records, and what each of them is
class HeldRecords(
    val purchases: List<Portfolio.Purchase> = emptyList(),
    val operations: List<Portfolio.BalanceOperation> = emptyList(),
    /** The ids of the records that are the app's estimates: coins that came or went without a trade it knows. */
    val estimated: Set<String> = emptySet(),
    /**
     * The assets, by exchange and ticker, that the records account for. What else an exchange holds is known by
     * its balance alone, and is added to the portfolio's value as before.
     */
    val covered: Map<String, Set<String>> = emptyMap(),
    /**
     * What one of each coin the records account for was worth in USD when its exchange's balances were last read,
     * by coin id, where the exchange told a price: the first exchange's that holds it. It prices the coin while the
     * app has no quote of its own.
     */
    val quotes: Map<String, Double> = emptyMap(),
    /** The exchange each of the records is worked out of, by the record's id. */
    val sources: Map<String, String> = emptyMap(),
    /** What the app's estimate was of each record that the user has corrected, by the record's id. */
    val corrected: Map<String, Estimate> = emptyMap(),
    /**
     * How much of each coin that the records account for is in the portfolio's wallets, by coin id: it was sent there
     * from the exchanges.
     */
    val stored: Map<String, Double> = emptyMap(),
) {
    /** The coins with an estimate among their records. */
    private val guessed: Set<String> by lazy {
        purchases.filter { it.id in estimated }.mapTo(HashSet()) { it.coin }
            .also { coins -> operations.filter { it.id in estimated }.mapTo(coins) { it.coin } }
    }

    /** All that the records say, to tell one working-out from another. */
    private val said: List<Any> by lazy {
        purchases.map { listOf(it.id, it.coin, it.quantity, it.price, it.invested, it.date) } +
            operations.map { listOf(it.id, it.coin, it.type, it.quantity, it.price, it.proceeds, it.date, it.note) } +
            listOf(estimated, covered, quotes, stored)
    }

    /** Whether these are the records [other] is: a portfolio counted with either comes to the same. */
    fun same(other: HeldRecords): Boolean = said == other.said

    /** The exchange the record [id] is worked out of; null for a record that is none of these. */
    fun source(id: String): String? = sources[id]

    /** Whether the record [id] is the app's estimate: of coins that came or went without a trade it knows. */
    fun estimate(id: String): Boolean = id in estimated

    /** What the app's estimate was of the record [id], which the user has corrected; null for any other record. */
    fun was(id: String): Estimate? = corrected[id]

    /** Whether a record of [coin] is the app's estimate. */
    fun estimates(coin: String): Boolean = coin in guessed

    /** Whether [exchange]'s balance of [ticker] is accounted for by the records. */
    fun covers(exchange: String, ticker: String): Boolean = covered[exchange]?.contains(ticker) == true

    companion object {
        /** No exchange adds anything. */
        @JvmField val NONE = HeldRecords()
    }
}

/** A working-out of [records], and the USD prices, by coin or currency and day, that would make it better. */
class HeldReading(val records: HeldRecords, val unpriced: Set<Pair<Leg, String>>)

/** The records of the exchanges counted in a portfolio, from what the phone keeps of each. */
object ExchangeBooks {
    /**
     * What the exchanges counted in the portfolio [book] (null is the main one) add to its records, where the
     * user keeps the coins [own] (an exchange's ticker is such a coin before any other of the symbol), with days
     * told in [zone]. What went to an address of [wallets], those counted in the portfolio, is there still. An
     * exchange whose trades the app reads adds nothing until they have been read through once: a history read
     * half-way would count as come from elsewhere what a trade yet to be read bought. Reads files: not for the main
     * thread.
     */
    @JvmStatic @JvmOverloads
    fun held(
        c: Context,
        book: String?,
        own: List<Portfolio.Asset>,
        zone: ZoneId = ZoneId.systemDefault(),
        wallets: List<OwnAddress> = emptyList(),
    ): HeldReading {
        val tickers = Tickers(own)
        val sources = counted(c, book).mapNotNull { source(c, it) }
        val told = PortfolioLedger(tickers::coin, ExchangeDayPrices.book(c), zone).of(sources, wallets)
        val quotes = LinkedHashMap<String, Double>()
        val worked = sources.map { source ->
            val records = told.records.getValue(source.exchange).with(ExchangeCorrections.of(c, source.exchange))
            for (ticker in records.covered) {
                val coin = tickers.coin(ticker)
                val price = source.latest[ticker]?.takeIf(::told)
                if (coin != null && price != null) quotes.putIfAbsent(coin, price)
            }
            source.exchange to records
        }
        val records = HeldRecords(
            worked.flatMap { it.second.purchases },
            worked.flatMap { it.second.operations },
            worked.flatMapTo(HashSet()) { it.second.estimated },
            worked.filter { it.second.covered.isNotEmpty() }.associate { it.first to it.second.covered },
            quotes,
            sources(worked),
            worked.fold(emptyMap()) { all, (_, records) -> all + records.corrected },
            told.stored,
        )
        return HeldReading(records, worked.flatMapTo(LinkedHashSet()) { it.second.unpriced })
    }

    /** What the phone keeps of [exchange], for the ledger; null until its trades have been read through once. */
    private fun source(c: Context, exchange: String): PortfolioLedger.Source? {
        val history = ExchangeHistories.of(c, exchange)
        if (readsTrades(exchange) && history.reading.caughtUp == 0L) return null
        val title = Exchanges.title(exchange)
        val notes = ExchangeLedger.Notes(title, Texts.get(c, R.string.exchange_left, title))
        return PortfolioLedger.Source(exchange, history, latest(c, exchange), notes)
    }

    /** The exchange of each record of [worked], by the record's id. */
    private fun sources(worked: List<Pair<String, ExchangeRecords>>): Map<String, String> {
        val sources = HashMap<String, String>()
        for ((exchange, records) in worked) {
            records.purchases.forEach { sources[it.id] = exchange }
            records.operations.forEach { sources[it.id] = exchange }
        }
        return sources
    }

    /** The connected exchanges counted in the portfolio [book] (null is the main one). Reads no file. */
    @JvmStatic fun counted(c: Context, book: String?): List<String> =
        Exchanges.ALL.filter { Exchanges.countedIn(c, it, book) }

    /** The USD prices [exchange] told of its assets when its balances were last read. */
    private fun latest(c: Context, exchange: String): Map<String, Double> =
        Exchanges.last(c, exchange)?.balances.orEmpty()
            .mapNotNull { balance -> balance.price?.let { balance.asset to it } }.toMap()
}
