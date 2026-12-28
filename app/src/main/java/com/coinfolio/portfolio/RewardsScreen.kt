package com.coinfolio.portfolio

import android.app.Activity
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.PaidReward
import com.coinfolio.portfolio.data.RewardBook
import com.coinfolio.portfolio.data.RewardReading
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.staking.StakeFigure
import com.coinfolio.portfolio.ui.staking.StakeGroup
import com.coinfolio.portfolio.ui.staking.StakeRow
import com.coinfolio.portfolio.ui.staking.StakingView
import com.coinfolio.portfolio.ui.staking.stakingPart
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * «История наград»: what the earn products of the exchanges counted in the open portfolio brought in the last days,
 * exchange by exchange and day by day, at the prices of now. It is asked for when the page is shown ([RewardBook]). The
 * rewards are told of only: they are in the balances of the exchanges already.
 */
internal class RewardsScreen(private val activity: Activity, private val kit: ViewKit, private val host: StakingHost) {
    private val say = StakingWords(activity, host::amountsHidden)
    private val book: RewardBook get() = AppContainer.of(activity).rewards
    private var reading: Job? = null

    /** The connected exchanges of the open portfolio, those that tell their rewards one by one first. */
    private fun exchanges(): Pair<List<String>, List<String>> =
        Exchanges.ALL.filter { Exchanges.countedIn(activity, it, host.book()) }.partition(RewardBook::tells)

    /** Whether there is an exchange to ask at all: without one no button leads here. */
    fun any(): Boolean = exchanges().first.isNotEmpty()

    /** The page under its heading; what was not asked for lately is asked for first. */
    fun part(): PagePart {
        val (telling, silent) = exchanges()
        if (reading?.isActive != true && book.stale(telling)) read(telling)
        val known = book.state.value.filterKeys { it in telling }
        val busy = reading?.isActive == true
        val paid = known.map { (exchange, told) -> Priced(exchange, told) }
        val none = paid.all { it.days.isEmpty() }
        val note = when {
            busy && known.size < telling.size -> say.text(R.string.rewards_reading)
            none -> say.text(R.string.rewards_none, RewardBook.DAYS)
            else -> {
                val missing = paid.flatMap { of -> of.told.paid.map { it.asset }.filter { of.price(it) == null } }
                listOfNotNull(say.text(R.string.rewards_counted, RewardBook.DAYS), unpriced(missing)).joinToString("\n")
            }
        }
        val untold = silent.joinToString(", ") { Exchanges.title(it) }
        val footer = listOfNotNull(
            if (untold.isEmpty()) null else say.text(R.string.rewards_untold, untold),
            say.text(R.string.rewards_footer),
        )
        val again = PageAction(ButtonLabel(say.text(R.string.rewards_again), null), kit.pageButtonLook(0), !busy) {
            book.again(telling)
            read(telling)
            host.redraw()
        }
        val view = StakingView(
            total = if (none) null else say.money(paid.sumOf { it.value }), note = note, figures = figures(paid),
            groups = paid.filter { it.days.isNotEmpty() || it.told.silent.isNotEmpty() }.map(::group),
            actions = listOf(again), footer = footer.joinToString("\n\n"),
        )
        return stakingPart(view, host.look())
    }

    private fun read(exchanges: List<String>) {
        reading = host.scope().launch {
            book.read(exchanges)
            reading = null
            host.redraw()
        }
    }

    /** What [exchange] told of ([told]), at the prices of now. */
    private inner class Priced(val exchange: String, val told: RewardReading) {
        /** By the coin; a price of another connected exchange will do where this one holds none of it. */
        private val prices = (Exchanges.ALL.toList() - exchange + exchange)
            .flatMap { Exchanges.last(activity, it)?.balances.orEmpty() }
            .mapNotNull { held -> held.price?.let { held.asset to it } }.toMap()

        /** The rewards of each day, the last first. */
        val days: List<List<PaidReward>> = told.paid
            .groupBy { Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).toLocalDate() }.values.toList()

        val value: Double get() = value(told.paid) ?: 0.0

        /** What [of] are worth together; null when none of their coins has a price. */
        fun value(of: List<PaidReward>): Double? =
            of.mapNotNull { paid -> price(paid.asset)?.times(paid.amount) }.takeIf { it.isNotEmpty() }?.sum()

        /** The coin's price on the exchanges, or, when none of it is left there, that of the portfolio. */
        fun price(asset: String): Double? = prices[asset] ?: host.coins().of(asset)?.let(host::price)

        /** That some coins of [among] have no price and are in no sum; null when each has one. */
        fun unpriced(among: List<PaidReward>): String? = unpriced(among.map { it.asset }.filter { price(it) == null })
    }

    private fun unpriced(assets: List<String>): String? =
        assets.distinct().joinToString(", ").ifEmpty { null }?.let { say.text(R.string.rewards_unpriced, it) }

    /** How much of each coin came in all, the dearest first. */
    private fun figures(paid: List<Priced>): List<StakeFigure> {
        val coins = paid.flatMap { of -> of.told.paid.map { it to of.price(it.asset)?.times(it.amount) } }
            .groupBy { it.first.asset }
        return coins.mapValues { (_, all) -> all.sumOf { it.first.amount } to all.mapNotNull { it.second }.sum() }
            .toList().sortedByDescending { it.second.second }.map { (asset, sum) ->
                val worth = if (sum.second > 0) listOf(say.money(sum.second)) else emptyList()
                StakeFigure(asset, (listOf(say.quantity(sum.first)) + worth).joinToString(DOT))
            }
    }

    private fun group(of: Priced): StakeGroup {
        val exchange = of.exchange
        val late = of.told.from > of.told.at - RewardBook.DAYS * DAY_MILLIS
        val silent = of.told.silent.joinToString(", ") { EarnNotes.product(exchange, it) }
        val notes = listOfNotNull(
            if (silent.isEmpty()) null else say.text(R.string.rewards_silent, silent),
            if (late) say.text(R.string.rewards_from, say.day(of.told.from)) else null,
        )
        return StakeGroup(
            Holders.title(activity, exchange), Holders.brand(activity, exchange),
            if (of.days.isEmpty()) "" else say.money(of.value), notes.joinToString("\n").ifEmpty { null },
            of.days.map { day(of, it) },
        ) { host.open(Holders.page(exchange)) }
    }

    /** The row of a day: how much of each coin came, and what it is worth. */
    private fun day(of: Priced, paid: List<PaidReward>): StakeRow {
        val day = say.day(paid.first().at)
        val coins = paid.groupBy { it.asset }
            .map { (asset, all) -> say.quantity(all.sumOf { it.amount }) + " " + asset }.joinToString(", ")
        val worth = of.value(paid)
        val value = worth?.let(say::money) ?: say.text(R.string.no_price)
        val lines = listOfNotNull(coins, if (worth == null) null else of.unpriced(paid))
        return StakeRow(day, lines, value, null, (listOf(day, value) + lines).joinToString(". "), null)
    }

    private companion object {
        const val DOT = " · "
        const val DAY_MILLIS = 24 * 60 * 60_000L
    }
}
