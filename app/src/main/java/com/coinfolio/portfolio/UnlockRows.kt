package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.unlocks.Drip
import com.coinfolio.portfolio.data.unlocks.Unlock
import com.coinfolio.portfolio.data.unlocks.UnlockCalendar
import com.coinfolio.portfolio.data.unlocks.UnlockCoin
import com.coinfolio.portfolio.ui.unlocks.UnlockDate
import com.coinfolio.portfolio.ui.unlocks.UnlockGroupRows
import com.coinfolio.portfolio.ui.unlocks.UnlockRow
import java.time.LocalDate

/** The rows of the calendar: the releases of each month, then what is released every day. A tap runs [open]. */
internal class UnlockRows(
    private val shelf: UnlockShelf,
    private val say: UnlockWords,
    private val amounts: UnlockAmounts,
    private val open: (UnlockCoin) -> Unit,
) {
    /** [unlocks] by their months. */
    fun months(unlocks: List<Unlock>, today: LocalDate): List<UnlockGroupRows> =
        unlocks.groupBy { it.on.day.withDayOfMonth(1) }
            .map { (month, those) -> UnlockGroupRows(say.month(month), those.map { release(it, today) }) }

    /** What is released of [coins] a little every day; nothing when there is no such coin. */
    fun everyDay(coins: List<UnlockCoin>, today: LocalDate): List<UnlockGroupRows> {
        val drips = UnlockCalendar.drips(coins, today).ifEmpty { return emptyList() }
        return listOf(UnlockGroupRows(say.text(R.string.unlocks_daily), drips.map(::drip)))
    }

    private fun release(unlock: Unlock, today: LocalDate): UnlockRow {
        val coin = unlock.coin
        val on = unlock.on.day
        val date = if (unlock.on.wholeMonth) UnlockDate(UNKNOWN, "")
        else UnlockDate("${on.dayOfMonth}", say.weekday(on))
        val left = say.left(unlock.on, today)
        val words = listOfNotNull(
            coin.name, left, if (unlock.relocked) say.text(R.string.unlock_relocked) else null,
        )
        val figures = shelf.figures(coin)
        val parts = listOfNotNull(amounts.share(unlock.amount, figures), amounts.worth(unlock.amount, figures))
        val amount = listOf(amounts.many(unlock))
        val spoken = (listOf(coin.name, say.day(unlock.on)) + words.drop(1) + amount + parts).joinToString(", ")
        return UnlockRow(date, words, amount + line(parts), spoken) { open(coin) }
    }

    private fun drip(drip: Drip): UnlockRow {
        val words = listOf(drip.coin.name, say.text(R.string.unlock_until, say.day(drip.until)))
        val parts = listOfNotNull(amounts.worth(drip.perDay, shelf.figures(drip.coin)))
        val amount = listOf(amounts.daily(drip))
        val spoken = (words + amount + parts).joinToString(", ")
        return UnlockRow(null, words, amount + line(parts), spoken) { open(drip.coin) }
    }

    /** [parts] in one line; none when there are none. */
    private fun line(parts: List<String>): List<String> =
        if (parts.isEmpty()) emptyList() else listOf(parts.joinToString(" · "))

    private companion object {
        /** In the place of a day the project has not named. */
        const val UNKNOWN = "—"
    }
}
