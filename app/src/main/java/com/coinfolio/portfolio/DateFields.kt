package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.ui.kit.KitDate
import com.coinfolio.portfolio.ui.kit.KitDateCalendar
import com.coinfolio.portfolio.ui.kit.KitDateWords
import com.coinfolio.portfolio.ui.kit.KitFieldState
import java.time.LocalDate

/** The date of a form as the user types it: three boxes and the button of the calendar, in the app's words. */
internal object DateFields {
    /** The boxes of the date the form keeps in [state], none of whose years is later than [latest]'s. */
    @JvmStatic
    fun boxes(context: Context, state: KitFieldState, latest: LocalDate): KitDate {
        fun words(vararg ids: Int) = ids.map { Texts.get(context, it) }
        val hints = words(R.string.date_box_day_hint, R.string.date_box_month_hint, R.string.date_box_year_hint)
        val spoken = words(R.string.date_box_day, R.string.date_box_month, R.string.date_box_year)
        return KitDate(state, latest.year, KitDateWords(hints, spoken))
    }

    /** The button that opens the calendar by [open]. */
    @JvmStatic
    fun calendar(context: Context, open: Runnable): KitDateCalendar =
        KitDateCalendar(Texts.get(context, R.string.choose_date), open)
}
