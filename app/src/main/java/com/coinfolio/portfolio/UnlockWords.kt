package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.unlocks.UnlockDay
import com.coinfolio.portfolio.data.unlocks.UnlockNote
import com.coinfolio.portfolio.data.unlocks.UnlockParty
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** How the calendar of unlocks says its days and people. */
internal class UnlockWords(private val context: Context) {
    /** «16 января 2027», or «январь 2027» when the project names the month alone. */
    fun day(on: UnlockDay): String = date(if (on.wholeMonth) R.string.date_month_year else R.string.date_long, on.day)

    fun day(on: LocalDate): String = date(R.string.date_long, on)

    fun month(on: LocalDate): String = date(R.string.date_month_year, on)

    fun weekday(on: LocalDate): String = date(R.string.date_weekday, on)

    /** How long until [on]: «завтра», «через 19 дней»; for a month, that its day is not named. */
    fun left(on: UnlockDay, today: LocalDate): String {
        val days = ChronoUnit.DAYS.between(today, on.day).toInt()
        return when {
            on.wholeMonth -> text(R.string.unlock_month_only)
            days <= 0 -> text(R.string.unlock_today)
            days == 1 -> text(R.string.unlock_tomorrow)
            else -> Texts.plural(context, R.plurals.unlock_in_days, days, days)
        }
    }

    fun people(parties: List<UnlockParty>): String = parties.joinToString(", ") { text(PEOPLE.getValue(it)) }

    fun note(note: UnlockNote): String = text(NOTES.getValue(note))

    fun text(id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    fun plural(id: Int, count: Int, vararg args: Any): String = Texts.plural(context, id, count, *args)

    private fun date(pattern: Int, on: LocalDate) = Texts.dates(context, pattern).format(on).replace(' ', NO_BREAK)

    private companion object {
        /** A line never breaks inside a date. */
        const val NO_BREAK = '\u00A0'

        val PEOPLE = mapOf(
            UnlockParty.TEAM to R.string.unlock_to_team,
            UnlockParty.INVESTORS to R.string.unlock_to_investors,
            UnlockParty.FOUNDATION to R.string.unlock_to_foundation,
            UnlockParty.ECOSYSTEM to R.string.unlock_to_ecosystem,
            UnlockParty.COMMUNITY to R.string.unlock_to_community,
            UnlockParty.VALIDATORS to R.string.unlock_to_validators,
            UnlockParty.PARTNERS to R.string.unlock_to_partners,
            UnlockParty.CREATORS to R.string.unlock_to_creators,
            UnlockParty.COMPANY to R.string.unlock_to_company,
            UnlockParty.OTHERS to R.string.unlock_to_others,
        )

        val NOTES = mapOf(
            UnlockNote.RELOCKED to R.string.unlock_note_relocked,
            UnlockNote.UP_TO to R.string.unlock_note_up_to,
            UnlockNote.CONDITIONAL to R.string.unlock_note_conditional,
            UnlockNote.START_ELSEWHERE to R.string.unlock_note_start,
            UnlockNote.OTHERS_TOO to R.string.unlock_note_others,
        )
    }
}
