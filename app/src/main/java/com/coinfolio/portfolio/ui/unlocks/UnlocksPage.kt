package com.coinfolio.portfolio.ui.unlocks

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.analytics.Segmented
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitLine
import com.coinfolio.portfolio.ui.kit.KitNotedSwitch
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSides
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.NotedSwitch
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitRowTap
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.wallets.WalletsLook

/*
 * «Разлоки токенов» and the page of one coin's schedule, drawn by Compose. It only draws: UnlocksScreen works out
 * what is shown.
 */

/** Space over a month and over a button, and the least width of the day before a row (dp). */
private const val MONTH_DP = 20
private const val BUTTON_DP = 9
private const val DAY_DP = 44

/** The day a row begins with: its [number] over the day of the week ([under]). */
class UnlockDate(val number: String, val under: String)

/**
 * A release: its [date] (none for what is released every day), its coin and when it comes ([words]), how much it is
 * ([amounts]). A screen reader hears it as one, by [spoken]. A tap runs [open].
 */
class UnlockRow(
    val date: UnlockDate?,
    val words: List<String>,
    val amounts: List<String>,
    val spoken: String,
    val open: Runnable,
)

/** The releases of a month, or those of every day, under a [title]. */
class UnlockGroupRows(val title: String, val rows: List<UnlockRow>)

/** Whether the page tells of the user's coins or of all ([all]); a choice runs [choose]. */
class UnlockTabs(val all: Boolean, val palette: AuroraTheme.Palette, val choose: (Boolean) -> Unit)

/** What is over the releases: the [notes], the reminder's [switch] and the choice of the coins ([tabs]). */
class UnlocksTop(val notes: List<String>, val switch: NotedSwitch?, val tabs: UnlockTabs?)

/** The calendar: its [top], the [groups] of releases, the button that shows more ([more]) and the [footer]. */
class UnlocksView(
    val top: UnlocksTop,
    val groups: List<UnlockGroupRows>,
    val more: PageAction?,
    val footer: List<String>,
)

/** [view] under its heading, as a part of the page. */
fun unlocksPart(view: UnlocksView, look: WalletsLook): PagePart = object : PagePart {
    @Composable
    override fun Content() {
        val c = look.text
        Column(Modifier.fillMaxWidth()) {
            for (note in view.top.notes) KitSpaced(note, 13.sp, c.muted)
            view.top.switch?.let { KitNotedSwitch(it, c) }
            view.top.tabs?.let { Tabs(it) }
            for (group in view.groups) {
                KitOverline(group.title, c.muted, Modifier.padding(top = kitPixels(MONTH_DP)))
                KitHairline(c.line)
                for (row in group.rows) Release(row, look)
            }
            view.more?.let { KitPageAction(it, look.motion, Modifier.padding(top = kitPixels(BUTTON_DP))) }
            for (line in view.footer) KitSpaced(line, 12.sp, c.muted)
        }
    }
}

@Composable
private fun Tabs(tabs: UnlockTabs) {
    val labels = listOf(appText(R.string.unlocks_mine), appText(R.string.unlocks_all))
    Box(Modifier.padding(top = kitPixels(BUTTON_DP))) {
        Segmented(labels, if (tabs.all) 1 else 0, tabs.palette) { tabs.choose(it == 1) }
    }
}

@Composable
private fun Release(row: UnlockRow, look: WalletsLook) {
    val c = look.text
    val touch = Modifier.kitRowTap(look.rows, look.motion.asBoolean) { row.open.run() }
        .semantics { contentDescription = row.spoken }
    Row(touch.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        row.date?.let { date ->
            Column(Modifier.widthIn(min = DAY_DP.dp).width(IntrinsicSize.Max).padding(end = BUTTON_DP.dp)) {
                KitLabel(date.number, kitType(20.sp), c.ink)
                KitLabel(date.under, kitType(11.sp), c.muted)
            }
        }
        KitSides(lines(row.words, look), lines(row.amounts, look), Modifier.weight(1f))
    }
    KitHairline(c.line)
}

/** The first of [texts] stands out, the others are muted under it. */
@Composable
private fun lines(texts: List<String>, look: WalletsLook): List<KitLine> = texts.mapIndexed { at, text ->
    if (at == 0) KitLine(text, kitType(14.sp, bold = true), look.text.ink)
    else KitLine(text, kitType(12.sp), look.text.muted)
}
