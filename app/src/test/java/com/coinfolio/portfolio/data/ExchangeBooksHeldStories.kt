package com.coinfolio.portfolio.data

import android.content.Context
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.domain.Portfolio
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import org.junit.After
import org.junit.Before
import org.robolectric.RuntimeEnvironment

/**
 * What the tests of the exchanges' records in a portfolio set their phone up with: connected exchanges, the
 * portfolio each is counted in, what each was seen to hold and the trades read from it, all kept as the app keeps
 * them; and how they say the records they expect.
 */
abstract class ExchangeBooksHeldStories {
    protected val context: Context = RuntimeEnvironment.getApplication()
    protected var now = at("2024-06-01")
    protected val eth = Leg.Coin("ethereum", "ETH")

    @Before fun aPhoneOfItsOwn() {
        AppLanguage.use(false)
        ExchangeHistories.clock = { now }
        ExchangeDayPrices.clock = { now }
    }

    @After fun nothingLeft() {
        ExchangeHistories.clock = System::currentTimeMillis
        ExchangeDayPrices.clock = System::currentTimeMillis
        for (exchange in Exchanges.ALL) Exchanges.disconnect(context, exchange)
        File(context.filesDir, "exchange-history/day-prices.json").delete()
    }

    protected fun at(day: String, hour: Int = 12) =
        LocalDate.parse(day).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    /** [exchange] connected (a key as the tests keep one) and counted in the portfolio [book]. */
    protected fun connect(exchange: String, book: String? = null) {
        context.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(exchange, "sealed").commit()
        Exchanges.setBook(context, exchange, book)
    }

    /** A reading of [exchange]'s balances at [time]: "BTC 0.5 at 60000", or "ETH 2" where it told no price. */
    protected fun sees(exchange: String, time: Long, vararg held: String) {
        Exchanges.keep(context, Exchanges.Snapshot(exchange, time, held.map {
            val words = it.split(' ')
            Exchanges.Balance(words[0], words[1].toDouble(), words.getOrNull(3)?.toDouble())
        }))
    }

    /** A reading of [exchange]'s trades that gives [trades], and leaves [more] to read or has caught up. */
    protected fun reads(exchange: String, vararg trades: ExchangeTrade, more: Boolean = false) {
        ExchangeHistories.readTrades(context, exchange) {
            object : TradeSource {
                override fun trades(cursor: String, held: Set<String>) = TradePage(trades.toList(), "next", more)
            }
        }
    }

    /** A reading of [exchange]'s transfers that gives [transfers] and has caught up. */
    protected fun moves(exchange: String, vararg transfers: ExchangeTransfer) {
        ExchangeHistories.readTransfers(context, exchange) {
            object : TransferSource {
                override fun transfers(cursor: String, now: Long) = TransferPage(transfers.toList(), "next", false)
            }
        }
    }

    protected fun buy(pair: String, time: Long, quantity: Double, price: Double) =
        ExchangeTrade("$pair:$time", time, pair.substringBefore('-'), pair.substringAfter('-'),
            TradeFill(true, quantity, price), null)

    /** A source of past prices that has [prices], and remembers what it was asked for. */
    protected class Source(private val prices: Map<Pair<Leg, String>, Double> = emptyMap()) :
        ExchangeDayPrices.Finder {
        val asked = ArrayList<Set<Pair<Leg, String>>>()

        override suspend fun find(needed: Set<Pair<Leg, String>>): DayPrices {
            asked += needed
            return DayPrices { leg, date -> prices[leg to date] }
        }
    }

    protected fun held(book: String? = null, own: List<Portfolio.Asset> = emptyList()) =
        ExchangeBooks.held(context, book, own, ZoneOffset.UTC)

    private fun coins(quantity: Double) = BigDecimal.valueOf(quantity).stripTrailingZeros().toPlainString()

    private fun money(amount: Double) = String.format(Locale.ROOT, "%.2f", amount)

    /** The records, oldest first, purchases before sales within a day; an estimate ends with a tilde. */
    protected fun said(records: HeldRecords): List<String> {
        val bought = records.purchases.map {
            Triple(it.date, 0, "${it.date} bought ${coins(it.quantity)} ${it.coin} for ${money(it.invested)}") to it.id
        }
        val sold = records.operations.map {
            val text = "${it.date} sold ${coins(it.soldQuantity())} ${it.coin} for ${money(it.proceeds)} (${it.note})"
            Triple(it.date, 1, text) to it.id
        }
        return (bought + sold).sortedWith(compareBy({ it.first.first }, { it.first.second }, { it.first.third }))
            .map { (line, id) -> line.third + if (id in records.estimated) " ~" else "" }
    }
}
