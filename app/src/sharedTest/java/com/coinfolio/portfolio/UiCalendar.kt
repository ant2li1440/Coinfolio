package com.coinfolio.portfolio

import android.app.Dialog
import android.view.View
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The calendar a form's date is chosen in ([com.coinfolio.portfolio.ui.kit.KitCalendar]), as a user finds it. */
object UiCalendar {
    private val WHOLE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ru"))
    private val DAY = Regex("\\d{1,2} \\p{L}+ \\d{4}")

    private fun root(dialog: Dialog): View = dialog.window!!.decorView

    private fun days(dialog: Dialog) = UiNodes.all(root(dialog)).filter { DAY.matches(it.description) }

    private fun iso(said: String): String = LocalDate.parse(said, WHOLE).toString()

    /** The day chosen in the month shown, or null. */
    @JvmStatic
    fun chosen(dialog: Dialog): String? = days(dialog).singleOrNull { it.selected }?.let { iso(it.description) }

    /** The last day of the month shown that can be chosen. */
    @JvmStatic
    fun last(dialog: Dialog): String = iso(days(dialog).last { it.enabled }.description)

    /** Chooses the day [iso]: its year, its month, the day itself, [settle] run after each tap. */
    @JvmStatic
    fun pick(dialog: Dialog, iso: String, settle: Runnable) {
        val day = LocalDate.parse(iso)
        val month = Texts.resources(dialog.context).getStringArray(R.array.calendar_months)[day.monthValue - 1]
        for (tap in listOf("Год: ", day.year.toString(), "Месяц: ", month, WHOLE.format(day))) {
            val node = UiNodes.all(root(dialog)).first { it.description.startsWith(tap) }
            check(node.click()) { "$tap cannot be tapped" }
            settle.run()
        }
    }
}
