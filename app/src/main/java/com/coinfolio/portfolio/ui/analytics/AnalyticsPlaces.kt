package com.coinfolio.portfolio.ui.analytics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.VogueTheme
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitOneLine
import com.coinfolio.portfolio.ui.kit.KitWholeWords

/** How high the bar of the places is, and the least of it a place has: a place worth little is still seen. */
private val PLACES_BAR = 12.dp
private const val SMALLEST_PART = .012f

/**
 * «Где лежит»: the portfolio's value by where it is held (AnalyticsState.places), the portfolio's own records and
 * each exchange counted in it, the largest first. One bar of the whole, a part of it a place; under it each place with
 * its value and its share; and their total, which is the portfolio's value as the home page shows it. Nothing when
 * all of the value is in one place (no exchange holds anything) or it is not known.
 */
@Composable
internal fun HeldPlaces(s: AnalyticsState, p: AuroraTheme.Palette) {
    if (s.places.isEmpty()) return
    val hues = if (p.dark) VogueTheme.DARK_SERIES else VogueTheme.LIGHT_SERIES
    val colors = s.places.indices.map { Color(hues[it % hues.size]) }
    Section(appText(R.string.places_title), p)
    Text(appText(R.string.places_note), style = VogueType.text(12.sp), color = Color(p.muted))
    Spacer(Modifier.height(12.dp))
    // The bar has no words of its own: the rows under it say what it shows.
    Row(Modifier.fillMaxWidth().height(PLACES_BAR).clip(RoundedCornerShape(4.dp))) {
        s.places.forEachIndexed { index, place ->
            if (index > 0) Spacer(Modifier.width(2.dp))
            Box(Modifier.weight(maxOf(SMALLEST_PART, (place.share / PERCENT).toFloat())).fillMaxHeight()
                .background(colors[index]))
        }
    }
    Spacer(Modifier.height(6.dp))
    s.places.forEachIndexed { index, place ->
        PlaceLine(place, hide(s, Formats.money(place.value)), colors[index], p)
        Rule(p)
    }
    PlacesTotal(hide(s, Formats.money(s.places.sumOf { it.value })), p)
}

private const val PERCENT = 100.0

/**
 * One place: its colour on the bar, its name, and its [value] as the page says it over its share of the whole. Said as
 * one thing.
 */
@Composable
private fun PlaceLine(place: AnalyticsPlace, value: String, color: Color, p: AuroraTheme.Palette) {
    val name = place.name ?: appText(R.string.places_records)
    val share = Formats.percent(place.share)
    val said = appText(R.string.places_said, name, value, share)
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).clearAndSetSemantics { contentDescription = said },
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        // Half the row each: at the largest type the amount would leave the name a letter a line.
        Box(Modifier.weight(1f).padding(start = 10.dp)) {
            KitWholeWords(name, VogueType.text(14.sp, FontWeight.SemiBold), p.text)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp), horizontalAlignment = Alignment.End) {
            val whole = Modifier.fillMaxWidth()
            KitOneLine(value, VogueType.text(15.sp, FontWeight.SemiBold), p.text, whole, TextAlign.End)
            KitOneLine(share, VogueType.text(12.sp), p.muted, whole, TextAlign.End)
        }
    }
}

/** What the places come to together ([value]): the portfolio's value, under the name the home page gives it. */
@Composable
private fun PlacesTotal(value: String, p: AuroraTheme.Palette) {
    val name = appText(R.string.portfolio_value)
    val said = "$name: $value"
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).clearAndSetSemantics { contentDescription = said },
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { KitWholeWords(name, VogueType.text(13.sp), p.muted) }
        Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterEnd) {
            KitOneLine(value, VogueType.text(15.sp, FontWeight.SemiBold), p.text, Modifier.fillMaxWidth(),
                TextAlign.End)
        }
    }
}
