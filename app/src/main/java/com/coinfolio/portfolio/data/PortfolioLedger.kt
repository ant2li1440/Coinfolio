package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.domain.Deal
import java.math.BigDecimal
import java.time.ZoneId

/**
 * The records of a portfolio's exchanges worked out from what is kept of them ([ExchangeHistory]): their trades as the
 * app records trades ([TradeMoves]), and, since trades never tell all, whatever else it takes to come to what each
 * exchange was seen to hold each time its balances were read:
 * - coins that are there and no trade brought (bought before the exchange's trades reach, moved in, earned) are a
 *   purchase at the price of the day they were first seen, an estimate;
 * - coins sold that the app had not seen come are such a purchase on the day of the sale, at the sale's own price;
 * - coins that are gone and no trade took (moved out) are a sale at the price of the day they were first missed,
 *   an estimate too.
 * A difference worth a cent or less is left for later.
 *
 * A transfer within the portfolio ([OwnMoves]) is none of these. Coins sent from one of its exchanges to another, or
 * to a wallet counted in it, stay in the records as they were bought, on the day and at the price they were; the
 * network's fee alone is recorded, as a fee. What the wallets hold of them is told in [Result.stored]. When the
 * wallets are read and hold less than came to them, what is missing is a sale at the price of that day, an estimate
 * again, of the exchange it had come from ([CoinVault]). A coin whose transfers cannot be followed so, for a price it
 * needs is not known, is counted as if none of them were the portfolio's own.
 *
 * The price of such a day is the exchange's own of that reading where it told one, else the day's ([DayPrices]).
 * While neither is known (the day is not over, or the price is still to be found) the difference is counted at the
 * last price the app knows of the coin, and the day is told in [ExchangeRecords.unpriced].
 *
 * A coin with a difference and no price known of it at all, or whose estimate the app's rules refuse, gets no
 * records: it stays known by its balance alone, as every asset of an exchange was before, and so do assets that
 * are no coin of the app's (a currency, a ticker it does not know).
 *
 * Nothing is remembered between two workings-out: the same history and prices give the same records under the same
 * ids, and more trades read or prices found give better ones. An estimate's id tells the coin and the reading of
 * balances that showed the difference (or the sale that needed the coins), so it stays as more history is read.
 */
class PortfolioLedger(
    /** The id of the coin an asset of an exchange is, by its ticker; null for one the app knows no coin for. */
    private val coin: (String) -> String?,
    private val prices: DayPrices,
    private val zone: ZoneId,
) {
    /**
     * An [exchange] counted in the portfolio: its [history], and the USD prices of its assets, by ticker, as they were
     * when its balances were last read ([latest]).
     */
    class Source(
        val exchange: String,
        val history: ExchangeHistory,
        val latest: Map<String, Double>,
        val notes: ExchangeLedger.Notes,
    )

    /**
     * The [records] of each exchange, and how much of each coin that they account for is [stored] in the portfolio's
     * wallets, by coin id.
     */
    class Result(val records: Map<String, ExchangeRecords>, val stored: Map<String, Double>)

    /** The records of the exchanges [sources], in a portfolio with the [wallets]. */
    fun of(sources: List<Source>, wallets: List<OwnAddress> = emptyList()): Result {
        val accounts = sources.map(::Account)
        val stored = HashMap<String, Double>()
        for (coin in accounts.flatMapTo(LinkedHashSet()) { it.tickers.keys }) {
            val own = Story(coin, accounts, wallets)
            own.run()
            val told = if (own.settled) own else Story(coin, accounts, emptyList(), apart = true).also { it.run() }
            for ((account, count) in told.counts) account.keep(count, if (told === own) emptySet() else own.unpriced)
            told.stored.takeIf { it.signum() > 0 }?.let { stored[coin] = it.toDouble() }
        }
        return Result(accounts.associate { it.exchange to it.records() }, stored)
    }

    /** One exchange of the portfolio, and the records its coins came to. */
    private inner class Account(source: Source) {
        val exchange = source.exchange
        private val terms = RecordTerms(exchange, coin, prices, zone)
        private val notes = source.notes
        private val made = TradeMoves(terms, notes.sold).of(source.history.trades)
        private val moves = made.moves.groupBy { it.coin }
        private val checks = Checks(source.history, source.latest)

        /** Its transfers, once they are read whole: of a part of them it could not be said what is missing. */
        private val transfers = source.history.run { if (moving.caughtUp > 0) transfers else emptyList() }
        private val counts = ArrayList<ExchangeCount>()
        private val unpriced = LinkedHashSet<Pair<Leg, String>>()

        /** The exchange's assets that are coins of the app's, by coin: every one ever held, traded, moved or paid. */
        val tickers: Map<String, List<String>> = source.history.run {
            val traded = trades.flatMap { listOfNotNull(it.base, it.quote, it.fee?.asset) }
            val moved = transfers.flatMap { listOfNotNull(it.asset, it.fee?.asset) }
            (assets() + traded + moved).distinct().filter { it !in Deal.CURRENCIES }
                .mapNotNull { ticker -> coin(ticker)?.let { it to ticker } }
                .groupBy({ it.first }, { it.second })
        }

        fun count(coin: String): ExchangeCount? = tickers[coin]?.let { ExchangeCount(terms, coin, it, notes) }

        fun moves(coin: String): List<Move> = moves[coin].orEmpty()

        fun checks(coin: String): List<Check> = checks.of(tickers.getValue(coin))

        fun transfers(coin: String): List<ExchangeTransfer> = transfers.filter { it.asset in tickers[coin].orEmpty() }

        /** The transfers whose network's fee was taken in [coin]. */
        fun fees(coin: String): List<ExchangeTransfer> =
            transfers.filter { it.fee?.asset in tickers[coin].orEmpty() }

        /** Keeps what became of a coin: its records, where they come to what the exchange holds. */
        fun keep(count: ExchangeCount, lacked: Set<Pair<Leg, String>>) {
            counts += count
            unpriced += count.unpriced
            unpriced += lacked
        }

        fun records(): ExchangeRecords {
            val settled = counts.filter { it.settled }
            return ExchangeRecords(
                settled.flatMap { it.purchases }.sortedBy { it.date },
                settled.flatMap { it.operations }.sortedBy { it.date },
                settled.flatMapTo(HashSet()) { it.estimated },
                settled.flatMapTo(LinkedHashSet()) { it.tickers },
                made.unpriced + unpriced,
            )
        }
    }

    /**
     * What happened to [coin] everywhere in the portfolio, oldest first; with the exchanges told [apart], as if the
     * portfolio were each of them alone.
     */
    private class Story(
        private val coin: String,
        accounts: List<Account>,
        wallets: List<OwnAddress>,
        apart: Boolean = false,
    ) {
        /** Something that happened at [time]; what happened at one moment is told in the order of [rank]. */
        private class Event(val time: Long, val rank: Int, val happen: () -> Unit)

        val counts: Map<Account, ExchangeCount> =
            accounts.mapNotNull { account -> account.count(coin)?.let { account to it } }.toMap()
        private val own: Map<ExchangeTransfer, OwnMove> =
            if (apart) emptyMap() else OwnMoves.of(coin, counts.keys.flatMap { it.transfers(coin) }, wallets)
        private val vault = CoinVault(
            coin,
            if (own.isEmpty()) emptyList() else wallets,
            told { it == OwnMove.ToWallet },
            told { it == OwnMove.FromWallet || it == OwnMove.Unsaid },
        )

        /** What was sent to another exchange and is not there yet, by its withdrawal. */
        private val sent = HashMap<ExchangeTransfer, BigDecimal>()

        /** Whether every exchange's records come to what it holds; it need not be so for exchanges told apart. */
        val settled: Boolean get() = own.isEmpty() || counts.values.all { it.settled }

        /** What the wallets hold of the coin that the records account for. */
        val stored: BigDecimal get() = vault.quantity

        val unpriced: Set<Pair<Leg, String>> get() = counts.values.flatMapTo(HashSet()) { it.unpriced }

        fun run() {
            val events = counts.flatMap { (account, count) ->
                account.moves(coin).map { Event(it.time, TRADED) { count.trade(it) } } +
                    account.transfers(coin).mapNotNull { sent -> own[sent]?.let { event(sent, it, count) } } +
                    account.fees(coin).filter { it in own }.map { fee(it, count) } +
                    account.checks(coin).map { Event(it.time, CHECKED) { count.check(it) } }
            }
            val read = vault.readings.map { Event(it.time, CHECKED) { look(it) } }
            (events + read).sortedWith(compareBy({ it.time }, { it.rank })).forEach { it.happen() }
        }

        /** The transfers whose move is as asked for, each when its exchange told of it. */
        private fun told(asked: (OwnMove) -> Boolean): List<OnTheWay> =
            own.filterValues(asked).keys.map { OnTheWay(it.time, quantity(it)) }

        private fun event(transfer: ExchangeTransfer, move: OwnMove, count: ExchangeCount): Event {
            val quantity = quantity(transfer)
            val time = transfer.time
            return when (move) {
                OwnMove.ToWallet -> Event(time, SENT) { vault.take(count.leave(quantity), count, time) }
                is OwnMove.ToExchange -> Event(time, SENT) { sent[transfer] = count.leave(quantity) }
                is OwnMove.FromExchange -> maxOf(time, move.pair.time).let { later ->
                    Event(later, CAME) { count.enter(sent.remove(move.pair)?.min(quantity) ?: BigDecimal.ZERO, later) }
                }
                OwnMove.FromWallet -> Event(time, CAME) { count.enter(vault.give(quantity), time) }
                OwnMove.Unsaid -> Event(time, CAME) { count.enter(vault.giveShort(quantity, time), time) }
            }
        }

        private fun fee(transfer: ExchangeTransfer, count: ExchangeCount): Event {
            val taken = BigDecimal.valueOf(transfer.fee?.quantity ?: 0.0)
            return Event(transfer.time, PAID) { count.fee(taken, transfer.time, transfer.id) }
        }

        /** The wallets were read: what is not there any more is looked for. */
        private fun look(reading: VaultReading) {
            val any = counts.values.first()
            val gone = vault.missing(reading) { any.prices.small(it, reading.time) }
            for ((count, quantity) in gone) count.missed(quantity, reading.time)
        }

        private fun quantity(transfer: ExchangeTransfer) = BigDecimal.valueOf(transfer.quantity)

        private companion object {
            /** A trade before a transfer of what it bought, and what came before the balance that shows it. */
            const val TRADED = 0
            const val SENT = 1
            const val PAID = 2
            const val CAME = 3
            const val CHECKED = 4
        }
    }
}
