package com.coinfolio.portfolio

import android.app.Activity
import com.coinfolio.portfolio.data.EarnRate
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.Stake
import com.coinfolio.portfolio.data.StakePlace
import com.coinfolio.portfolio.data.StakeSums
import com.coinfolio.portfolio.data.Stakes
import com.coinfolio.portfolio.domain.CoinOfTicker
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.spaced
import com.coinfolio.portfolio.ui.nav.PageRoute
import com.coinfolio.portfolio.ui.others.OtherAssetsEntry
import com.coinfolio.portfolio.ui.others.OtherEntryFrame
import com.coinfolio.portfolio.ui.others.OtherEntryLook
import com.coinfolio.portfolio.ui.staking.StakeFigure
import com.coinfolio.portfolio.ui.staking.StakeGroup
import com.coinfolio.portfolio.ui.staking.StakeRow
import com.coinfolio.portfolio.ui.staking.StakingView
import com.coinfolio.portfolio.ui.staking.stakingPart
import com.coinfolio.portfolio.ui.wallets.WalletsLook

/** What «Стейкинг» needs of the app: the open portfolio, how its pages look and where its rows lead. */
internal interface StakingHost {
    fun amountsHidden(): Boolean

    /** The records of the open portfolio are loaded. */
    fun ledgerReady(): Boolean

    /** The open portfolio: its id, null for the main one. */
    fun book(): String?
    fun look(): WalletsLook
    fun coins(): CoinOfTicker
    fun openAsset(coin: String)

    /** Opens [section] («staking», the page of an exchange, …) over the page on display. */
    fun open(section: String)
}

/**
 * «Стейкинг»: the coins of the open portfolio that earn on its exchanges, with the rates, the days they come back and
 * the rewards the exchanges tell of, and the row on the home page that opens it. All of these coins are in the
 * portfolio's value already; the page only tells of them, and nothing here moves them.
 */
internal class StakingScreen(private val activity: Activity, private val kit: ViewKit, private val host: StakingHost) {
    private val say = StakingWords(activity, host::amountsHidden)

    /** The home page's row, 10dp under what is over it; null while the records load and with no position. */
    fun entry(): PagePart? {
        val places = if (host.ledgerReady()) Stakes.of(activity, host.book()) else emptyList()
        val sums = StakeSums(places, System.currentTimeMillis())
        if (sums.count == 0) return null
        val total = say.money(sums.value)
        val rate = sums.rate?.let { say.yearly(EarnRate(it)) }
        val detail = listOfNotNull(say.count(sums.count), rate).joinToString(DOT)
        val look = OtherEntryLook(detail, total, kit.ink, kit.ink, kit.muted, R.string.staking)
        val frame = OtherEntryFrame(
            kit.lightSurface(kit.palette.card, kit.line, 1, CORNER), say.text(R.string.staking_said, total),
        ) { host.open("staking") }
        return spaced(OtherAssetsEntry.part(look, frame, kit.motion()), ENTRY_TOP, 0)
    }

    /** The page under its heading. */
    fun part(): PagePart {
        val places = Stakes.of(activity, host.book())
        val sums = StakeSums(places, System.currentTimeMillis())
        val none = sums.count == 0
        val connected = Exchanges.ALL.any { Exchanges.connected(activity, it) }
        val connect = PageAction(
            ButtonLabel(say.text(R.string.connect_an_exchange), null), kit.pageButtonLook(0), true,
        ) { host.open("exchanges") }
        val other = Stakes.elsewhere(activity, host.book())
        val footer = listOfNotNull(
            if (other == 0) null else Texts.plural(activity, R.plurals.staking_elsewhere, other, other),
            if (none) null else say.text(R.string.staking_footer),
        )
        val view = StakingView(
            total = if (none) null else say.money(sums.value),
            note = say.text(if (none) R.string.staking_none else R.string.staking_counted, say.count(sums.count)),
            figures = figures(sums),
            groups = places.map(::group),
            connect = if (connected) null else connect,
            footer = footer.takeIf { it.isNotEmpty() }?.joinToString("\n\n"),
        )
        return stakingPart(view, host.look())
    }

    private fun figures(sums: StakeSums): List<StakeFigure> {
        val rewards = listOfNotNull(sums.rewarded?.let(say::money)) + sums.unpriced
        return listOfNotNull(
            sums.rate?.let { StakeFigure(say.text(R.string.staking_rate), say.percent(it)) },
            sums.yearly?.let { StakeFigure(say.text(R.string.staking_yearly), say.money(it)) },
            if (rewards.isEmpty()) null
            else StakeFigure(say.text(R.string.staking_rewards), rewards.joinToString(" + ")),
            sums.next?.let { StakeFigure(say.text(R.string.staking_next), say.day(it)) },
        )
    }

    private fun group(place: StakePlace) = StakeGroup(
        Exchanges.title(place.exchange), BrandLogos.exchange(place.exchange),
        if (place.stakes.isEmpty()) "" else say.money(place.value),
        EarnNotes.saidOfPositions(activity, place.exchange, place.readings),
        place.stakes.map { row(place.exchange, it) },
    ) { host.open(PageRoute.exchange(place.exchange)) }

    private fun row(exchange: String, stake: Stake): StakeRow {
        val position = stake.position
        val terms = position.terms
        val coin = host.coins().of(position.asset)
        val rewards = position.rewards.joinToString(", ") { say.quantity(it.amount) + " " + it.asset }
        val conditions = listOfNotNull(terms.rate?.let(say::yearly), say.term(position.kind, terms))
        val lines = listOfNotNull(
            listOfNotNull(EarnNotes.product(exchange, stake.source), terms.product).joinToString(DOT),
            conditions.joinToString(DOT).ifEmpty { null },
            if (rewards.isEmpty()) null else say.text(R.string.stake_rewards, rewards),
        )
        val value = stake.value?.let(say::money) ?: say.text(R.string.no_price)
        val held = say.quantity(position.amount)
        val opens = if (coin == null) emptyList() else listOf(say.text(R.string.open_asset_said))
        return StakeRow(
            position.asset, lines, value, held,
            (listOf(position.asset + ": " + value, held) + lines + opens).joinToString(". "),
            coin?.let { Runnable { host.openAsset(it) } },
        )
    }

    private companion object {
        const val CORNER = 14
        const val ENTRY_TOP = 10
        const val DOT = " · "
    }
}
