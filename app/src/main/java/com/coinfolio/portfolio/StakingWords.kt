package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.EarnKind
import com.coinfolio.portfolio.data.EarnRate
import com.coinfolio.portfolio.data.EarnTerms
import java.time.ZoneId

/** How «Стейкинг» says its rates, days and amounts; the amounts as dots while they are [hidden]. */
internal class StakingWords(private val context: Context, private val hidden: () -> Boolean) {
    /** How the coins stand and when they come back; null when there is nothing to tell of it. */
    fun term(kind: EarnKind, terms: EarnTerms): String? {
        val until = terms.until
        val over = until != null && until < System.currentTimeMillis()
        val stands = stands(kind, over)
        return when {
            stands != null -> listOfNotNull(text(stands), until?.takeIf { !over }?.let(::back)).joinToString(", ")
            until == null -> if (kind == EarnKind.FLEXIBLE) text(R.string.stake_open) else null
            terms.renews == true -> text(R.string.stake_renews, day(until))
            over -> text(R.string.stake_ended, day(until))
            else -> back(until)
        }
    }

    /** How coins staked on a network stand, those on their way back being there once it is [over]; null at work. */
    private fun stands(kind: EarnKind, over: Boolean): Int? = when (kind) {
        EarnKind.STARTING -> R.string.stake_starting
        EarnKind.ENDING -> if (over) R.string.stake_returned else R.string.stake_ending
        EarnKind.RETURNED -> R.string.stake_returned
        else -> null
    }

    private fun back(until: Long): String = text(R.string.stake_until, day(until))

    fun yearly(rate: EarnRate): String {
        val low = percent(rate.yearly)
        return rate.upTo?.let { text(R.string.stake_rate_between, low, percent(it)) } ?: text(R.string.stake_rate, low)
    }

    /** A [share] (0.05) as «5%». */
    fun percent(share: Double): String = Formats.percent(share * PERCENT)

    fun count(positions: Int): String = Texts.plural(context, R.plurals.stakes_count, positions, positions)

    fun day(at: Long): String = Texts.date(context, R.string.date_day, at, ZoneId.systemDefault())

    fun money(value: Double): String = if (hidden()) HomePage.PRIVATE_VALUE else Formats.money(value)

    fun quantity(value: Double): String = if (hidden()) HomePage.PRIVATE_VALUE else Formats.quantity(value)

    fun text(id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    private companion object {
        const val PERCENT = 100
    }
}
