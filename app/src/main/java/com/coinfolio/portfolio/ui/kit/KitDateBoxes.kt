package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.sp
import java.util.function.BooleanSupplier

/** The boxes are this far apart, and the year's is so much wider than the day's and the month's. */
private const val BOX_GAP_DP = 6
private const val YEAR_WEIGHT = 1.5f

/** The label above the boxes, as a field's ([KitFormField]). */
private const val DATE_LABEL_SP = 13
private const val DATE_LABEL_ENDS_DP = 5
private const val DATE_GAP_DP = 3

/** What a date's boxes say: their hints while they are empty, and what a screen reader calls each of them. */
class KitDateWords(val hints: List<String>, val spoken: List<String>)

/**
 * A date typed in three boxes, the day's, the month's and the year's, no dashes: what the form reads and hears is
 * [whole], the date in one text (DD-MM-YYYY, empty while the boxes are), which each box changes and which, filled by
 * the form, fills them. No year later than [lastYear] can be typed. A box full of its digits gives the cursor to the
 * next one; a box that gets the cursor has all of it chosen, so what is typed takes its place.
 */
class KitDate(internal val whole: KitFieldState, private val lastYear: Int, val words: KitDateWords) {
    internal val boxes: List<KitFieldState> = DatePart.entries.map { part ->
        KitFieldState("").also { box -> box.typing = { next -> typed(part, box, next) } }
    }

    /**
     * Set while [whole] is filled from the boxes, which it does not fill then, and while the cursor goes from a box to
     * another: the box it leaves says then what it held before the frame being drawn, not what was typed since.
     */
    private var filling = false

    init {
        show(whole.text)
        whole.hear { if (!filling) show(it) }
    }

    /** Gives the day's box the cursor, all of it chosen. */
    fun takeCursor() = boxes.first().takeCursorAtEnd()

    /** Fills the boxes with the date [text] (DD-MM-YYYY, or as much of it as there is). */
    private fun show(text: String) {
        val parts = text.split('-')
        boxes.forEachIndexed { at, box -> box.fill(parts.getOrElse(at) { "" }) }
    }

    private fun typed(part: DatePart, box: KitFieldState, next: TextFieldValue) {
        if (filling) return
        val now = box.value
        pastedDate(now, next)?.let { return paste(it) }
        val kept = datePartEdited(part, lastYear, now, next)
        box.edit(kept)
        gather()
        val digits = typedDigits(now, next)
        val ended = digits.isNotEmpty() && kept.selection.end == kept.text.length && part.whole(kept.text)
        if (ended || endsPart(now, next)) goOn(part, if (kept == now) digits else "")
    }

    /** Gives the box after [part]'s the cursor, and the [digits] that [part]'s, whole before them, had no place for. */
    private fun goOn(part: DatePart, digits: String) {
        val after = DatePart.entries.getOrNull(part.ordinal + 1) ?: return
        val box = boxes[after.ordinal]
        move(box)
        if (digits.isNotEmpty()) typed(after, box, TextFieldValue(digits, TextRange(digits.length)))
    }

    /** A whole date pasted: each box takes its part, or nothing where it cannot hold it; the cursor after the year. */
    private fun paste(parts: List<String>) {
        DatePart.entries.forEachIndexed { at, part ->
            val padded = part.padded(parts[at])
            val shown = if (part.allows(padded, lastYear)) padded else ""
            boxes[at].edit(TextFieldValue(shown, TextRange(shown.length)))
        }
        gather()
        if (boxes.any { it.hasCursor }) move(boxes.last())
    }

    /** Gives [box] the cursor, all of it chosen. */
    private fun move(box: KitFieldState) = quietly { box.takeCursorAtEnd() }

    /** Puts what the boxes hold in [whole]. */
    private fun gather() {
        val parts = DatePart.entries.map { it.padded(boxes[it.ordinal].text) }
        quietly { whole.fill(if (parts.all(String::isEmpty)) "" else parts.joinToString("-")) }
    }

    /** Runs [act], nothing it does taken as typed ([filling]). */
    private fun quietly(act: () -> Unit) {
        filling = true
        try {
            act()
        } finally {
            filling = false
        }
    }
}

/** The three boxes of [date] side by side in [look], sharing the place they are given. */
@Composable
internal fun KitDateBoxes(date: KitDate, look: KitFieldLook, modifier: Modifier = Modifier) {
    Row(modifier, Arrangement.spacedBy(kitPixels(BOX_GAP_DP))) {
        date.boxes.forEachIndexed { at, box ->
            val words = KitFieldWords(date.words.hints[at], date.words.spoken[at])
            val weight = if (at == date.boxes.lastIndex) YEAR_WEIGHT else 1f
            KitField(box, words, look, Modifier.weight(weight), KitKeyboard.DIGITS)
        }
    }
}

/**
 * A date of a form: [label] above it as above a field ([KitFormField]), its three boxes and, after them, the icon
 * button that opens the calendar ([calendar], drawn as [icon]), which a screen reader calls by its description.
 */
@Composable
private fun KitFormDate(
    label: String,
    date: KitDate,
    calendar: KitDateCalendar,
    look: FormLook,
    motion: BooleanSupplier,
) {
    Column(Modifier.width(IntrinsicSize.Max)) {
        val type = kitType(DATE_LABEL_SP.sp).copy(fontSize = kitViewSize(DATE_LABEL_SP))
        KitLabel(label, type, look.field.muted, Modifier.padding(vertical = kitPixels(DATE_LABEL_ENDS_DP)))
        Spacer(Modifier.height(kitPixels(DATE_GAP_DP)))
        Row(verticalAlignment = KitCenterVertically) {
            KitDateBoxes(date, look.date.field, Modifier.weight(1f))
            Spacer(Modifier.width(kitPixels(BOX_GAP_DP)))
            KitIconButton(IconLook("calendar", look.accent, look.raised), calendar.description, motion) {
                calendar.open.run()
            }
        }
    }
}

/** The button of a date that opens its calendar: what a screen reader calls it, and what a tap on it does. */
class KitDateCalendar(val description: String, val open: Runnable)

/** The date as a part of a form ([KitForm]). */
object KitDates {
    /**
     * The [date] with [label] above it: its three boxes and the button that opens its [calendar] ([KitFormDate]),
     * as far above what follows as a field.
     */
    @JvmStatic
    fun part(label: String, date: KitDate, calendar: KitDateCalendar): FormPart =
        object : FormPart(0, FIELD_BELOW_DP, typed = true) {
            @Composable
            override fun Content(look: FormLook, motion: BooleanSupplier) =
                KitFormDate(label, date, calendar, look, motion)
        }
}
