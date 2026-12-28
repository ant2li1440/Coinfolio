package com.coinfolio.portfolio.data

import java.time.ZoneOffset

/**
 * What the tests of [PortfolioLedger] tell their stories with, beside [ExchangeLedgerStories]: Binance and OKX in one
 * portfolio with wallets of its owner's, and the coins sent between them. An address and a transaction are told by a
 * word each.
 */
abstract class PortfolioLedgerStories : ExchangeLedgerStories() {
    private val portfolio = PortfolioLedger(coins::get, { leg, day -> prices[leg to day] }, ZoneOffset.UTC)

    /** What most of the stories begin with. */
    protected val bought = buy("BTC-USDT", at("2023-01-10"), 1.0, 20_000.0)

    /** The dollars the bitcoin was bought with are no part of these stories. */
    protected fun ofBitcoin(lines: List<String>) = lines.filter { "bitcoin" in it }

    /** Coins the exchange took out at [time], [what] is "BTC 0.5", over [fee] of the same asset. */
    protected fun out(time: Long, what: String, to: String? = null, tx: String? = null, fee: Double? = null) =
        transfer(false, time, what, TransferMark(to, tx), fee)

    /** Coins that came to the exchange at [time]. */
    protected fun into(time: Long, what: String, from: String? = null, tx: String? = null) =
        transfer(true, time, what, TransferMark(from, tx), null)

    private fun transfer(
        incoming: Boolean,
        time: Long,
        what: String,
        mark: TransferMark,
        fee: Double?,
    ): ExchangeTransfer {
        val (asset, quantity) = what.split(' ')
        val id = listOf(if (incoming) "in" else "out", time, mark.tx).joinToString(":")
        return ExchangeTransfer(id, time, incoming, asset, quantity.toDouble(), mark, fee?.let { TradeFee(it, asset) })
    }

    protected fun history(
        trades: List<ExchangeTrade>,
        transfers: List<ExchangeTransfer>,
        sightings: List<Sighting>,
        seenAt: Long = sightings.last().at,
    ) = ExchangeHistory(trades, TradeReading(), sightings, seenAt, transfers, TradeReading(caughtUp = 1))

    protected fun binance(history: ExchangeHistory, latest: Map<String, Double> = emptyMap()) =
        PortfolioLedger.Source("binance", history, latest, ExchangeLedger.Notes("Binance", "Ушло с Binance"))

    protected fun okx(history: ExchangeHistory, latest: Map<String, Double> = emptyMap()) =
        PortfolioLedger.Source("okx", history, latest, ExchangeLedger.Notes("OKX", "Ушло с OKX"))

    /** The address [mark] of a wallet, as it was seen: a sighting names coins by their ids. */
    protected fun address(mark: String, vararg seen: Sighting, left: String? = null) =
        OwnAddress(setOf(mark), setOfNotNull(left), ExchangeHistory(sightings = seen.toList(), seenAt = seen.last().at))

    /** The records of each source, then what is stored in the wallets of the coins they account for. */
    protected fun told(sources: List<PortfolioLedger.Source>, vararg wallets: OwnAddress): List<String> {
        val result = portfolio.of(sources, wallets.toList())
        val records = sources.flatMap { source ->
            val lines = said(result.records.getValue(source.exchange))
            if (sources.size == 1) lines else lines.map { "${source.exchange}: $it" }
        }
        return records + result.stored.toSortedMap().map { (coin, quantity) -> "stored $quantity $coin" }
    }

    protected fun told(history: ExchangeHistory, vararg wallets: OwnAddress) = told(listOf(binance(history)), *wallets)

    /** What the app's sums make of all the records of [sources] together. */
    protected fun together(sources: List<PortfolioLedger.Source>, vararg wallets: OwnAddress): List<String> {
        val records = portfolio.of(sources, wallets.toList()).records.values
        return sums(ExchangeRecords(records.flatMap { it.purchases }, records.flatMap { it.operations }, emptySet(),
            emptySet(), emptySet()))
    }

    /** The days whose price would make the records of [sources] better. */
    protected fun unpriced(sources: List<PortfolioLedger.Source>, vararg wallets: OwnAddress): Set<String> =
        portfolio.of(sources, wallets.toList()).records.values.flatMap { it.unpriced }.mapTo(HashSet()) { it.second }

    protected fun records(history: ExchangeHistory, vararg wallets: OwnAddress) =
        portfolio.of(listOf(binance(history)), wallets.toList()).records.getValue("binance")
}
