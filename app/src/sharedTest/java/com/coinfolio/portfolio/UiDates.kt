package com.coinfolio.portfolio

import android.view.View
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * The dates of a form as its tests read and type them: each is typed in three boxes, the day's, the month's and the
 * year's, and stands here as one field.
 */
object UiDates {
    private val DAY = setOf("День", "Day")
    private const val BOXES = 3

    /** What a form says of a date not typed whole. */
    const val NO_DATE = "Укажите дату: день, месяц и год."

    /** Where each box starts in DD-MM-YYYY. */
    private val STARTS = listOf("", "DD-", "DD-MM-").map { it.length }

    /**
     * Tomorrow, as it is typed, with what a form says of it: that it is [late], or on the last day of a year, when
     * tomorrow's year cannot be typed, that there is no date.
     */
    @JvmStatic
    fun tomorrow(late: String): Pair<String, String> {
        val today = LocalDate.now()
        val day = today.plusDays(1)
        return day.format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) to if (day.year == today.year) late else NO_DATE
    }

    /** The text fields under [root] ([UiFields.all]), the three boxes of each date as one field. */
    @JvmStatic fun fields(root: View): List<UiFields.Field> = whole(UiFields.all(root))

    /** [fields] with the three boxes of each date in them as one field ([joined]). */
    @JvmStatic
    fun whole(fields: List<UiFields.Field>): List<UiFields.Field> {
        val out = mutableListOf<UiFields.Field>()
        var at = 0
        while (at < fields.size) {
            val boxes = if (fields[at].description in DAY) BOXES else 1
            out += if (boxes == 1) fields[at] else joined(fields.subList(at, at + boxes))
            at += boxes
        }
        return out
    }

    /**
     * A date's [boxes] as one field: what they hold (nothing while all are empty) and their hints with dashes between
     * them, the cursor where it is in that text; where the day's box is on screen. Typing in it pastes a whole date
     * into the day's box (or empties all three), as a person may.
     */
    private fun joined(boxes: List<UiFields.Field>): UiFields.Field {
        val empty = boxes.all { it.text.isEmpty() }
        val focused = boxes.indexOfFirst { it.focused }
        return UiFields.Field(
            text = if (empty) "" else boxes.joinToString("-") { it.text },
            hint = if (empty) boxes.joinToString("-") { it.hint } else "",
            description = "",
            hidden = false,
            cursor = if (focused < 0) null else STARTS[focused] + (boxes[focused].cursor ?: 0),
            bounds = boxes[0].bounds,
            hands = object : UiFields.Hands {
                override fun type(value: String) =
                    if (value.isEmpty()) boxes.forEach { it.type("") } else boxes[0].type(value)

                override fun place(at: Int) {
                    val box = STARTS.indexOfLast { it <= at }
                    boxes[box].place(at - STARTS[box])
                }
            },
        )
    }
}
