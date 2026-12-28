package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.domain.Portfolio
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/**
 * What the tests of [ExchangeLedger] tell their stories with: each is a small life of an exchange account (money
 * put in, coins bought and sold, moved in and out) as trades and readings of balances, and each expectation says
 * the records, coins to the last digit and money to the cent, then what the app's own sums make of them: for every
 * coin what is held, what it cost and the profit taken. No Android here.
 */
abstract class ExchangeLedgerStories {
    protected val coins = mapOf("BTC" to "bitcoin", "ETH" to "ethereum", "BNB" to "binancecoin", "SOL" to "solana",
        "USDT" to "tether", "USDC" to "usd-coin", "DAI" to "dai", "EUR" to "a-coin-called-eur")
    protected val btc = Leg.Coin("bitcoin", "BTC")
    protected val eth = Leg.Coin("ethereum", "ETH")
    protected val bnb = Leg.Coin("binancecoin", "BNB")
    protected val sol = Leg.Coin("solana", "SOL")
    protected val eur = Leg.Money("EUR")

    /** Prices by coin or currency and day; what is not here is not known. */
    protected val prices = HashMap<Pair<Leg, String>, Double>()
    protected val ledger = ExchangeLedger("binance", coins::get, { leg, day -> prices[leg to day] }, ZoneOffset.UTC,
        ExchangeLedger.Notes("Binance", "Ушло с Binance"))

    protected fun at(day: String, hour: Int = 12) =
        LocalDate.parse(day).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun trade(pair: String, time: Long, fill: TradeFill, fee: TradeFee?) =
        ExchangeTrade("$pair:$time", time, pair.substringBefore('-'), pair.substringAfter('-'), fill, fee)

    protected fun buy(pair: String, time: Long, quantity: Double, price: Double, fee: TradeFee? = null) =
        trade(pair, time, TradeFill(true, quantity, price), fee)

    protected fun sell(pair: String, time: Long, quantity: Double, price: Double, fee: TradeFee? = null) =
        trade(pair, time, TradeFill(false, quantity, price), fee)

    /** A sighting of what changed: "BTC 0.5 at 60000", or "PEPE 9" for an asset the exchange told no price of. */
    protected fun saw(time: Long, vararg changed: String) = Sighting(time, changed.associate {
        val words = it.split(' ')
        words[0] to SeenBalance(words[1].toDouble(), words.getOrNull(3)?.toDouble())
    })

    protected fun history(trades: List<ExchangeTrade>, sightings: List<Sighting>, seenAt: Long = sightings.last().at) =
        ExchangeHistory(trades, TradeReading(), sightings, seenAt)

    private fun coins(quantity: Double) = BigDecimal.valueOf(quantity).stripTrailingZeros().toPlainString()

    private fun money(amount: Double) = String.format(Locale.ROOT, "%.2f", amount)

    /** The records, oldest first, purchases before sales within a day; an estimate ends with a tilde. */
    protected fun said(records: ExchangeRecords): List<String> {
        val purchases = records.purchases
        val sales = records.operations
        assertEquals("Each purchase has an id of its own", purchases.size, purchases.distinctBy { it.id }.size)
        assertEquals("Each sale has an id of its own", sales.size, sales.distinctBy { it.id }.size)
        val bought = records.purchases.map {
            Portfolio.validate(it)
            val paid = it.deal?.let { deal -> " paid ${money(deal.amount)} ${deal.currency}" }.orEmpty()
            val text = "${it.date} bought ${coins(it.quantity)} ${it.coin} for ${money(it.invested)}$paid"
            Triple(it.date, 0, text) to it.id
        }
        val sold = records.operations.map {
            Portfolio.validate(it)
            val sale = "sold ${coins(it.soldQuantity())} ${it.coin} for ${money(it.proceeds)}"
            val fee = "paid the network ${coins(-it.quantity)} ${it.coin}"
            val text = "${it.date} ${if (it.type == Portfolio.FEE) fee else sale} (${it.note})"
            Triple(it.date, 1, text) to it.id
        }
        return (bought + sold).sortedWith(compareBy({ it.first.first }, { it.first.second }, { it.first.third }))
            .map { (line, id) -> line.third + if (id in records.estimated) " ~" else "" }
    }

    /** What the app's sums make of the records: for each coin what is held, its cost and the profit taken. */
    protected fun sums(records: ExchangeRecords): List<String> =
        Portfolio.holdings(records.purchases, records.operations).map {
            assertTrue("${it.coin} is never below nothing", it.balanceValid)
            "${it.coin} ${coins(it.quantity)} cost ${money(it.cost)} taken ${money(it.realized)}"
        }.sorted()
}
