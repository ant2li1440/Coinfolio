package com.coinfolio.portfolio.ui.kit

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.util.function.BooleanSupplier

/** The calendar is at least this wide; its heading, the days' names and each week are this high. */
private const val CALENDAR_DP = 280
private const val HEADING_DP = 48
private const val WEEKDAYS_DP = 28
private const val WEEK_DP = 44

/** Side by side, this many months and years; a row of years is this high. */
private const val MONTHS_ACROSS = 3
private const val YEARS_ACROSS = 4
private const val YEARS_DP = 48

private const val PLACE_SP = 15
private const val WEEKDAY_SP = 12
private const val PLACE_EDGE_DP = 2
private const val PLACE_CORNER_DP = 12

/** What cannot be chosen is this much of the muted colour. */
private const val OFF_ALPHA = 0.45f

/** A place of the calendar: what it shows and [said], whether it is the one chosen, and whether it can be. */
private class Place(
    val text: String,
    val said: String,
    val chosen: Boolean = false,
    val allowed: Boolean = true,
    val today: String? = null,
)

/**
 * A place with [place] in it, a tap giving it to [tap]: filled when it is chosen, edged when it is today, pale and
 * dead when it cannot be chosen. Held, it shrinks a little while [motion] is on.
 */
@Composable
private fun CalendarPlace(place: Place, look: FormLook, motion: BooleanSupplier, modifier: Modifier, tap: () -> Unit) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pressScale(motion.asBoolean, pressed)
    val shape = RoundedCornerShape(kitPixels(PLACE_CORNER_DP))
    val color = when {
        place.chosen -> look.options.chosenText
        place.allowed -> look.ink
        else -> Color(look.muted).copy(alpha = OFF_ALPHA).toArgb()
    }
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .padding(kitPixels(PLACE_EDGE_DP))
            .then(if (place.chosen) Modifier.background(Color(look.options.fill), shape) else Modifier)
            .then(if (place.today == null) Modifier else Modifier.border(kitPixels(1), Color(look.accent), shape))
            .clickable(interaction, indication = null, enabled = place.allowed, role = Role.Button) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                tap()
            }
            .semantics {
                contentDescription = place.said
                selected = place.chosen
                place.today?.let { stateDescription = it }
            },
        contentAlignment = KitCenter,
    ) { KitOneLine(place.text, kitType(PLACE_SP.sp, bold = place.chosen), color) }
}

/** The arrow [icon] to [month], which a screen reader calls [said]; an empty place when there is no such month. */
@Composable
private fun Arrow(icon: String, said: String, month: YearMonth?, calendar: KitCalendar, draw: CalendarDraw) {
    if (month == null || calendar.side != CalendarSide.DAYS) return Spacer(Modifier.size(kitPixels(HEADING_DP)))
    KitIconButton(IconLook(icon, draw.look.accent, draw.look.raised), said, draw.motion) { calendar.open(month) }
}

/** How the calendar is drawn: in the form's look, moving while [motion] is on. */
private class CalendarDraw(val look: FormLook, val motion: BooleanSupplier)

/** The month and the year shown, each opening its choice, between the arrows to the months beside. */
@Composable
private fun CalendarHeading(calendar: KitCalendar, draw: CalendarDraw) {
    val words = calendar.words
    Row(Modifier.fillMaxWidth().height(kitPixels(HEADING_DP)), verticalAlignment = KitCenterVertically) {
        Arrow("chevronLeft", words.arrows.first, calendar.beside(-1), calendar, draw)
        val month = words.months[calendar.month.monthValue - 1]
        HeadingChoice(month, words.heading.first, CalendarSide.MONTHS, calendar, draw)
        HeadingChoice(calendar.month.year.toString(), words.heading.second, CalendarSide.YEARS, calendar, draw)
        Arrow("chevron", words.arrows.second, calendar.beside(1), calendar, draw)
    }
}

/** «Май ▾» in the heading: a tap opens [side], or the days again; a screen reader hears what it is ([name]) first. */
@Composable
private fun RowScope.HeadingChoice(
    text: String,
    name: String,
    side: CalendarSide,
    calendar: KitCalendar,
    draw: CalendarDraw,
) {
    val shown = calendar.side == side
    val mark = if (shown) "▴" else "▾"
    val place = Place("$text $mark", "$name: $text", chosen = shown)
    CalendarPlace(place, draw.look, draw.motion, Modifier.weight(1f).height(kitPixels(HEADING_DP))) {
        calendar.turn(side)
    }
}

/** [places] in rows of [across], each row [high] dp; a tap on one gives its index to [tap]. */
@Composable
private fun Places(places: List<Place?>, across: Int, high: Int, draw: CalendarDraw, tap: (Int) -> Unit) {
    places.chunked(across).forEachIndexed { row, inRow ->
        Row(Modifier.fillMaxWidth().height(kitPixels(high))) {
            for (at in 0 until across) {
                val place = inRow.getOrNull(at)
                val modifier = Modifier.weight(1f).height(kitPixels(high))
                if (place == null) {
                    Spacer(modifier)
                } else {
                    CalendarPlace(place, draw.look, draw.motion, modifier) { tap(row * across + at) }
                }
            }
        }
    }
}

/** The names of the days of the week, over the weeks; a screen reader hears each day's whole date instead. */
@Composable
private fun Weekdays(calendar: KitCalendar, look: FormLook) {
    Row(Modifier.fillMaxWidth().height(kitPixels(WEEKDAYS_DP)).clearAndSetSemantics {}) {
        for (name in calendar.words.weekdays) {
            Box(Modifier.weight(1f).height(kitPixels(WEEKDAYS_DP)), KitCenter) {
                KitOneLine(name, kitType(WEEKDAY_SP.sp), look.muted, Modifier, TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Days(calendar: KitCalendar, draw: CalendarDraw) {
    val days = calendar.weeks().flatten()
    fun place(day: LocalDate) = Place(day.dayOfMonth.toString(), calendar.words.say(day), day == calendar.chosen,
        calendar.allows(day), calendar.words.today.takeIf { day == calendar.today })
    Weekdays(calendar, draw.look)
    Places(days.map { it?.let(::place) }, KitCalendar.WEEK, WEEK_DP, draw) { days[it]?.let(calendar::pick) }
}

@Composable
private fun Months(calendar: KitCalendar, draw: CalendarDraw) {
    val places = calendar.words.months.mapIndexed { at, name ->
        Place(name, name, at + 1 == calendar.month.monthValue, calendar.allowsMonth(at + 1))
    }
    Places(places, MONTHS_ACROSS, panelDp() / (places.size / MONTHS_ACROSS), draw) {
        calendar.open(calendar.month.withMonth(it + 1))
    }
}

@Composable
private fun Years(calendar: KitCalendar, draw: CalendarDraw) {
    val places = calendar.years.map { Place(it.toString(), it.toString(), it == calendar.month.year) }
    Places(places, YEARS_ACROSS, YEARS_DP, draw) { calendar.open(calendar.month.withYear(calendar.years[it])) }
}

/** What is under the heading is this high, whatever it shows (higher once there are more years than rows for them). */
private fun panelDp() = WEEKDAYS_DP + KitCalendar.WEEKS * WEEK_DP

/** The calendar as a part of a form ([KitForm]). */
object KitCalendars {
    /** [calendar]: its heading and, under it, the days, the months or the years; as high whatever it shows. */
    @JvmStatic
    fun part(calendar: KitCalendar): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) {
            val draw = CalendarDraw(look, motion)
            Column(Modifier.widthIn(min = kitPixels(CALENDAR_DP)).fillMaxWidth()) {
                CalendarHeading(calendar, draw)
                Column(Modifier.fillMaxWidth().heightIn(min = kitPixels(panelDp()))) {
                    when (calendar.side) {
                        CalendarSide.DAYS -> Days(calendar, draw)
                        CalendarSide.MONTHS -> Months(calendar, draw)
                        CalendarSide.YEARS -> Years(calendar, draw)
                    }
                }
            }
        }
    }
}
