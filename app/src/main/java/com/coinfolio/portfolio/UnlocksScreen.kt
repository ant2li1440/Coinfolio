package com.coinfolio.portfolio

import android.app.Activity
import com.coinfolio.portfolio.data.unlocks.Unlock
import com.coinfolio.portfolio.data.unlocks.UnlockCalendar
import com.coinfolio.portfolio.data.unlocks.UnlockCoin
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.NotedSwitch
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.unlocks.UnlockTabs
import com.coinfolio.portfolio.ui.unlocks.UnlocksTop
import com.coinfolio.portfolio.ui.unlocks.UnlocksView
import com.coinfolio.portfolio.ui.unlocks.unlocksPart
import com.coinfolio.portfolio.ui.wallets.WalletsLook
import java.time.LocalDate

/** What the calendar of unlocks needs of the app: the open portfolio's coins, how its pages look and lead. */
internal interface UnlocksHost : AskingHost {
    fun look(): WalletsLook

    /** The coins the open portfolio holds, by their ids. */
    fun held(): Set<String>

    /** Opens [section] («unlocks» or «unlock») over the page on display. */
    fun open(section: String)

    /** Opens [address], a page of a project, in the phone's browser. */
    fun browse(address: String)

    /** Asks the phone's owner to let the app notify, when that was not allowed yet. */
    fun askNotifications()
}

/** What is open in the calendar; kept when the screen is created again. */
internal class UnlockMemory {
    /** The coin whose schedule is on display, by its id. */
    var coin: String? = null

    /** Every coin of the calendar is shown, not the user's alone. */
    var all = false

    /** How many months ahead are shown. */
    var months = MONTHS

    /** What was open before the screen was created again. */
    fun restore(coin: String?, all: Boolean, months: Int) {
        this.coin = coin
        this.all = all
        this.months = maxOf(months, MONTHS)
    }

    companion object {
        /** The months shown first and added by a tap. */
        const val MONTHS = 3
    }
}

/**
 * «Разлоки токенов»: when the tokens the projects keep locked are released, by the schedules the projects themselves
 * have published ([UnlockShelf]), the user's coins first; the page of one coin and the rows that open both. The figures
 * are asked for when the page is shown, always for every coin of the calendar.
 */
internal class UnlocksScreen(
    private val activity: Activity,
    private val kit: ViewKit,
    private val host: UnlocksHost,
    private val memory: UnlockMemory,
) {
    private val say = UnlockWords(activity)
    private val amounts = UnlockAmounts(activity)
    private val shelf = UnlockShelf(activity, host)
    private val rows = UnlockRows(shelf, say, amounts, ::open)
    private val row = UnlockEntry(kit, say, amounts)
    private val page = UnlockCoinPage(kit, host, say, amounts)
    private val settings get() = AppContainer.of(activity).settings

    /** The home page's row; null when no coin of the portfolio is in the calendar. */
    fun entry(): PagePart? = row.part(shelf.mine, shelf.today) { host.open("unlocks") }

    /** The row on the page of [coin]; null when it is not in the calendar or has nothing more to release. */
    fun entryOf(coin: String): PagePart? = shelf.coin(coin)?.let { row.part(listOf(it), shelf.today) { open(it) } }

    /** The calendar under its heading; what was not asked for lately is asked for first. */
    fun part(): PagePart {
        shelf.ask()
        val mine = shelf.mine
        val coins = if (memory.all || mine.isEmpty()) shelf.all else mine
        val today = shelf.today
        val coming = UnlockCalendar.coming(coins, today)
        val shown = coming.takeWhile { it.on.day < end(coming, today) }
        val groups = rows.months(shown, today) + rows.everyDay(coins, today)
        val more = if (shown.size == coming.size) null else more()
        val known = shelf.all.size
        val footer = say.plural(R.plurals.unlocks_footer, known, known, say.day(shelf.checked))
        val top = if (mine.isEmpty()) withoutMine() else top()
        val view = UnlocksView(top, groups, more, listOf(say.text(R.string.unlocks_figures), footer))
        return unlocksPart(view, host.look())
    }

    /** The page of the coin opened last. */
    fun coin(): PagePart {
        shelf.ask()
        val coin = shelf.coin(memory.coin)
        return page.part(coin, coin?.let(shelf::figures), shelf.today)
    }

    /** The first day not shown: so many months from [today], or after the first release when it is later. */
    private fun end(coming: List<Unlock>, today: LocalDate): LocalDate {
        val months = memory.months.toLong()
        val start = coming.firstOrNull()?.on?.day?.takeIf { it > today.plusMonths(months) } ?: today
        return start.withDayOfMonth(1).plusMonths(months)
    }

    /** With no coin of the user's there is nothing to choose or to remind of. */
    private fun withoutMine() =
        UnlocksTop(listOf(say.text(R.string.unlocks_note), say.text(R.string.unlocks_none_mine)), null, null)

    private fun top(): UnlocksTop {
        val tabs = UnlockTabs(memory.all, kit.palette) {
            memory.all = it
            host.redraw()
        }
        return UnlocksTop(listOf(say.text(R.string.unlocks_note)), reminder(), tabs)
    }

    private fun reminder(): NotedSwitch {
        val on = settings.unlockReminders()
        val refused = on && !DailySummary.permitted(activity)
        val note = say.text(if (refused) R.string.unlocks_remind_refused else R.string.unlocks_remind_note)
        return NotedSwitch(say.text(R.string.unlocks_remind), on, note) {
            settings.setUnlockReminders(it)
            UnlockWork.schedule(activity)
            if (it) host.askNotifications()
            host.redraw()
        }
    }

    private fun more() =
        PageAction(ButtonLabel(say.text(R.string.unlocks_more), null), kit.pageButtonLook(0), true) {
            memory.months += UnlockMemory.MONTHS
            host.redraw()
        }

    private fun open(coin: UnlockCoin) {
        memory.coin = coin.id
        host.open("unlock")
    }
}
