package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.unlocks.Drip
import com.coinfolio.portfolio.data.unlocks.Unlock
import com.coinfolio.portfolio.data.unlocks.UnlockCoin
import com.coinfolio.portfolio.data.unlocks.UnlockFigures
import com.coinfolio.portfolio.data.unlocks.UnlockNote

/** How the calendar of unlocks says how many tokens there are and what they are worth. */
internal class UnlockAmounts(private val context: Context) {
    /** «92,6M ARB». */
    fun many(amount: Double, coin: UnlockCoin): String = "${Formats.compactCount(amount)}$NO_BREAK${coin.ticker}"

    /** How many tokens [unlock] releases: «92,6M ARB», or «до 127M STRK» when the project names only the most. */
    fun many(unlock: Unlock): String {
        val many = many(unlock.amount, unlock.coin)
        return if (UnlockNote.UP_TO in unlock.coin.notes) Texts.get(context, R.string.unlock_up_to, many) else many
    }

    /** «92 645 833 ARB». */
    fun whole(amount: Double, coin: UnlockCoin): String = "${Formats.quantity(amount)}$NO_BREAK${coin.ticker}"

    /** «183K TIA в день». */
    fun daily(drip: Drip): String = Texts.get(context, R.string.unlock_a_day, many(drip.perDay, drip.coin))

    /** How much of what circulates [amount] is («1,6%»); null when nobody tells how many do. */
    fun share(amount: Double, figures: UnlockFigures?): String? =
        figures?.supply?.let { Formats.percent(amount / it * PERCENT) }

    /** What [amount] is worth now, short; null without a price. */
    fun worth(amount: Double, figures: UnlockFigures?): String? =
        figures?.price?.let { "≈$NO_BREAK${Formats.compact(amount * it)}" }

    /** The same in full. */
    fun worthInFull(amount: Double, figures: UnlockFigures?): String? =
        figures?.price?.let { Formats.money(amount * it) }

    private companion object {
        const val PERCENT = 100

        /** Between a number and what it counts: a line never breaks there. */
        const val NO_BREAK = "\u00A0"
    }
}
