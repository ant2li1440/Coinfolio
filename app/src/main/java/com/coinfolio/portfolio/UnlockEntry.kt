package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.unlocks.UnlockCalendar
import com.coinfolio.portfolio.data.unlocks.UnlockCoin
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.spaced
import com.coinfolio.portfolio.ui.others.OtherAssetsEntry
import com.coinfolio.portfolio.ui.others.OtherEntryFrame
import com.coinfolio.portfolio.ui.others.OtherEntryLook
import java.time.LocalDate

/** The row «Разлоки токенов» on the home page and on the page of a coin: what comes first. */
internal class UnlockEntry(private val kit: ViewKit, private val say: UnlockWords, private val amounts: UnlockAmounts) {
    /** The row about [coins] on [today], opening the calendar by [open]; null when nothing of them is to come. */
    fun part(coins: List<UnlockCoin>, today: LocalDate, open: Runnable): PagePart? {
        val detail = next(coins, today) ?: return null
        val look = OtherEntryLook(detail, "", kit.ink, kit.ink, kit.muted, R.string.unlocks)
        val frame = OtherEntryFrame(
            kit.lightSurface(kit.palette.card, kit.line, 1, CORNER), say.text(R.string.unlocks_said, detail), open,
        )
        return spaced(OtherAssetsEntry.part(look, frame, kit.motion()), TOP, 0)
    }

    private fun next(coins: List<UnlockCoin>, today: LocalDate): String? =
        UnlockCalendar.coming(coins, today).firstOrNull()
            ?.let { "${say.day(it.on)} · ${amounts.many(it)}" }
            ?: UnlockCalendar.drips(coins, today).firstOrNull()?.let(amounts::daily)

    private companion object {
        const val CORNER = 14
        const val TOP = 10
    }
}
