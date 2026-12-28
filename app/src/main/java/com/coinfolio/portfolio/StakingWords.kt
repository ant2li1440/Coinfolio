package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.EarnKind
import com.coinfolio.portfolio.data.EarnRate
import com.coinfolio.portfolio.data.EarnTerms
import java.time.ZoneId

/** How «Стейкинг» says its rates, days and amounts; the amounts as dots while they are [hidden]. */
internal class StakingWords(private val context: Context, private val hidden: () -> Boolean) {
    /** When the coins come back; null when the exchange does not tell. */
    fun term(kind: EarnKind, terms: EarnTerms): String? {
        val until = terms.until
        return when {
            until == null -> if (kind == EarnKind.FLEXIBLE) text(R.string.stake_open) else null
            terms.renews == true -> text(R.string.stake_renews, day(until))
            until < System.currentTimeMillis() -> text(R.string.stake_ended, day(until))
            else -> text(R.string.stake_until, day(until))
        }
    }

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
