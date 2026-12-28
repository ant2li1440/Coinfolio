package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.CalendarWords
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.FormLook
import com.coinfolio.portfolio.ui.kit.KitCalendar
import com.coinfolio.portfolio.ui.kit.KitCalendars
import com.coinfolio.portfolio.ui.kit.KitDate
import com.coinfolio.portfolio.ui.kit.KitDateCalendar
import com.coinfolio.portfolio.ui.kit.KitDateWords
import com.coinfolio.portfolio.ui.kit.KitFieldState
import java.time.LocalDate

/** The date of a form as the user gives it: typed in three boxes or chosen in a calendar, in the app's words. */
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

    /**
     * Opens a calendar in a dialog of [question] in [look], on the date [field] holds, or on [latest]'s month when it
     * holds none; no day after [latest] can be chosen. A tap on a day puts it in [field] and closes the calendar.
     */
    @JvmStatic
    fun pick(context: Context, question: KitDialog.Builder, look: FormLook, field: KitFieldState, latest: LocalDate) {
        var opened: KitDialog? = null
        val calendar = KitCalendar(typed(field), latest, LocalDate.now(), words(context)) { day ->
            field.fill(Portfolio.displayDate(day.toString()))
            opened?.dismiss()
        }
        opened = question.setTitle(Texts.get(context, R.string.choose_date))
            .setForm(DialogForm(context, listOf(KitCalendars.part(calendar)), look))
            .setNegativeButton(Texts.get(context, R.string.cancel), null).show()
    }

    /** The day [field] holds, or null when what it holds is not one. */
    private fun typed(field: KitFieldState): LocalDate? = try {
        LocalDate.parse(Portfolio.parseDisplayDate(field.text.trim()))
    } catch (ignored: IllegalArgumentException) {
        null
    }

    /** What a calendar says in the language the app shows. */
    internal fun words(context: Context): CalendarWords {
        fun text(id: Int) = Texts.get(context, id)
        fun list(id: Int) = Texts.resources(context).getStringArray(id).toList()
        return CalendarWords(
            list(R.array.calendar_months), list(R.array.calendar_weekdays),
            text(R.string.calendar_earlier) to text(R.string.calendar_later),
            text(R.string.date_box_month) to text(R.string.date_box_year),
            text(R.string.calendar_today), Texts.dates(context, R.string.date_long),
        )
    }
}
