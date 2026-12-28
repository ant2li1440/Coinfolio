package com.coinfolio.portfolio

import android.app.Activity
import com.coinfolio.portfolio.data.EarnRate
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.StakeSums
import com.coinfolio.portfolio.domain.CoinOfTicker
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.spaced
import com.coinfolio.portfolio.ui.others.OtherAssetsEntry
import com.coinfolio.portfolio.ui.others.OtherEntryFrame
import com.coinfolio.portfolio.ui.others.OtherEntryLook
import com.coinfolio.portfolio.ui.staking.StakeFigure
import com.coinfolio.portfolio.ui.staking.StakingView
import com.coinfolio.portfolio.ui.staking.stakingPart
import com.coinfolio.portfolio.ui.wallets.WalletsLook
import kotlinx.coroutines.CoroutineScope

/** What a page that asks for something when it is shown needs of the app. */
internal interface AskingHost {
    /** Where it is asked for: ends with the account's session. */
    fun scope(): CoroutineScope

    /** The answer has come: the page is drawn again if it is on display. */
    fun redraw()
}

/** What «Стейкинг» needs of the app: the open portfolio, how its pages look and where its rows lead. */
internal interface StakingHost : AskingHost {
    fun amountsHidden(): Boolean

    /** The records of the open portfolio are loaded. */
    fun ledgerReady(): Boolean

    /** The open portfolio: its id, null for the main one. */
    fun book(): String?
    fun look(): WalletsLook
    fun coins(): CoinOfTicker
    fun openAsset(coin: String)

    /** What one of [coin] is worth in USD; null without a quote. */
    fun price(coin: String): Double?

    /** How much the open portfolio holds of each coin. */
    fun held(): Map<String, Double>
    fun ownStakes(): OwnStakeForm

    /** Opens [section] («staking», the page of an exchange, …) over the page on display. */
    fun open(section: String)
}

/**
 * «Стейкинг»: the coins of the open portfolio that earn on its exchanges or are staked in its wallets, with the rates,
 * the days they come back and the rewards the exchanges and the networks tell of, those the user has marked as staked
 * elsewhere, and the row on the home page that opens it. All of these coins are in the portfolio's value already; the
 * page only tells of them, and nothing here moves them.
 */
internal class StakingScreen(private val activity: Activity, private val kit: ViewKit, private val host: StakingHost) {
    private val say = StakingWords(activity, host::amountsHidden)
    private val places = StakingPlaces(activity, host)
    private val rows = StakingRows(activity, host, places, say)

    /** «История наград», the page a button of this one opens. */
    val rewards = RewardsScreen(activity, kit, host)

    /** The home page's row, 10dp under what is over it; null while the records load and with no position. */
    fun entry(): PagePart? {
        val shown = if (host.ledgerReady()) places.told() + places.marked().map(places::place) else emptyList()
        val sums = StakeSums(shown, System.currentTimeMillis())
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

    /** How much of [coin] can still be marked as staked, the mark [but] aside (StakingPlaces.free). */
    fun free(coin: String, but: String?): Double = places.free(coin, but)

    /** The page under its heading. */
    fun part(): PagePart {
        val told = places.told()
        val marks = places.marked()
        val sums = StakeSums(told + marks.map(places::place), System.currentTimeMillis())
        val none = sums.count == 0
        val other = places.elsewhere()
        val loose = places.uncounted()
        val footer = listOfNotNull(
            if (other == 0) null else Texts.plural(activity, R.plurals.staking_elsewhere, other, other),
            if (loose == 0) null else Texts.plural(activity, R.plurals.staking_uncounted, loose, loose),
            if (none) null else say.text(R.string.staking_footer),
        )
        val view = StakingView(
            total = if (none) null else say.money(sums.value),
            note = say.text(if (none) R.string.staking_none else R.string.staking_counted, say.count(sums.count)),
            figures = figures(sums),
            groups = told.map(rows::group) + listOfNotNull(if (marks.isEmpty()) null else rows.own(marks)),
            actions = actions(),
            footer = footer.takeIf { it.isNotEmpty() }?.joinToString("\n\n"),
        )
        return stakingPart(view, host.look())
    }

    /** The buttons under the positions: the rewards, a mark, and an exchange to connect when none is. */
    private fun actions(): List<PageAction> {
        fun action(label: Int, run: Runnable) =
            PageAction(ButtonLabel(say.text(label), null), kit.pageButtonLook(0), true, run)
        val connected = Exchanges.ALL.any { Exchanges.connected(activity, it) }
        return listOfNotNull(
            if (rewards.any()) action(R.string.rewards_title) { host.open("rewards") } else null,
            action(R.string.own_stake_add) { host.ownStakes().choose() },
            if (connected) null else action(R.string.connect_an_exchange) { host.open("exchanges") },
        )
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

    private companion object {
        const val CORNER = 14
        const val ENTRY_TOP = 10
        const val DOT = " · "
    }
}
