package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.OwnStake
import com.coinfolio.portfolio.data.Stake
import com.coinfolio.portfolio.data.StakePlace
import com.coinfolio.portfolio.data.Stakes
import com.coinfolio.portfolio.ui.nav.PageRoute
import com.coinfolio.portfolio.ui.staking.StakeGroup
import com.coinfolio.portfolio.ui.staking.StakeRow

/** What of the open portfolio is staked: as its exchanges tell, and as the user has marked. */
internal class StakingPlaces(private val context: Context, private val host: StakingHost) {
    /** What the exchanges counted in the open portfolio tell of. */
    fun told(): List<StakePlace> = Stakes.of(context, host.book())

    fun marked(): List<OwnStake> = AppContainer.of(context).ownStakes.of(host.book())

    fun place(stake: OwnStake): StakePlace = stake.place(host.price(stake.coin))

    /**
     * How much of [coin] the open portfolio holds over what is known as staked, by its exchanges and by the marks but
     * the one with the id [but]; less than nothing when some of what was marked has left the portfolio.
     */
    fun free(coin: String, but: String?): Double {
        val coins = host.coins()
        val told = told().flatMap { it.stakes }.map { it.position }.filter { coins.of(it.asset) == coin }
        val marks = marked().filter { it.coin == coin && it.id != but }
        return (host.held()[coin] ?: 0.0) - told.sumOf { it.amount } - marks.sumOf { it.amount }
    }
}

/** The groups of the page «Стейкинг» and their rows, in the words of [say]. */
internal class StakingRows(
    private val context: Context,
    private val host: StakingHost,
    private val places: StakingPlaces,
    private val say: StakingWords,
) {
    /** What one exchange tells of; its title opens its page. */
    fun group(place: StakePlace) = StakeGroup(
        Exchanges.title(place.exchange), BrandLogos.exchange(place.exchange),
        if (place.stakes.isEmpty()) "" else say.money(place.value),
        EarnNotes.saidOfPositions(context, place.exchange, place.readings),
        place.stakes.map { row(place.exchange, it) },
    ) { host.open(PageRoute.exchange(place.exchange)) }

    /** What the user has marked: each opens its form. */
    fun own(marks: List<OwnStake>): StakeGroup {
        val stakes = marks.map { places.place(it).stakes.single() }
        val rows = marks.zip(stakes) { mark, stake ->
            val short = host.ledgerReady() && places.free(mark.coin, null) < -mark.amount * SAME
            val note = if (short) say.text(R.string.own_stake_short, held(mark.coin), mark.symbol) else null
            row(stake, mark.terms.place, note, R.string.own_stake_edit) {
                host.ownStakes().show(mark.coin, mark)
            }
        }
        val total = say.money(stakes.sumOf { it.value ?: 0.0 })
        return StakeGroup(say.text(R.string.own_stakes), null, total, null, rows, null)
    }

    private fun held(coin: String) = say.quantity(host.held()[coin] ?: 0.0)

    private fun row(exchange: String, stake: Stake): StakeRow {
        val where = listOfNotNull(EarnNotes.product(exchange, stake.source), stake.position.terms.product)
        val coin = host.coins().of(stake.position.asset)
        return row(stake, where.joinToString(DOT), null, R.string.open_asset_said, coin?.let { { host.openAsset(it) } })
    }

    /** The row of [stake]: [where] it is, its conditions, rewards and [note]; a tap does [open], said as [opens]. */
    private fun row(stake: Stake, where: String, note: String?, opens: Int, open: (() -> Unit)?): StakeRow {
        val position = stake.position
        val conditions = listOfNotNull(position.terms.rate?.let(say::yearly), say.term(position.kind, position.terms))
        val rewards = position.rewards.joinToString(", ") { say.quantity(it.amount) + " " + it.asset }
        val lines = listOfNotNull(
            where.ifEmpty { null },
            conditions.joinToString(DOT).ifEmpty { null },
            if (rewards.isEmpty()) null else say.text(R.string.stake_rewards, rewards),
            note,
        )
        val value = stake.value?.let(say::money) ?: say.text(R.string.no_price)
        val held = say.quantity(position.amount)
        val spoken = listOf(position.asset + ": " + value, held) + lines +
            if (open == null) emptyList() else listOf(say.text(opens))
        return StakeRow(position.asset, lines, value, held, spoken.joinToString(". "), open?.let { Runnable(it) })
    }

    private companion object {
        /** Two quantities this near, as a part of the larger, are one. */
        const val SAME = 1e-9
        const val DOT = " · "
    }
}
