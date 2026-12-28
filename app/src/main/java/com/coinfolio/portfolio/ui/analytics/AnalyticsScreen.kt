package com.coinfolio.portfolio.ui.analytics

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.listed
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.CoinfolioTheme
import com.coinfolio.portfolio.ui.kit.KitOneLine
import com.coinfolio.portfolio.ui.kit.KitWholeWords
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.Pin
import com.coinfolio.portfolio.ui.kit.Pinned
import com.coinfolio.portfolio.ui.kit.Sideways

interface AnalyticsActions {
    fun openCoin(id: String)

    /** A logo already loaded, or null. */
    fun cachedLogo(id: String): android.graphics.Bitmap? = null

    /** Loads a logo in the background; [done] runs on the main thread. */
    fun loadLogo(id: String, done: (android.graphics.Bitmap) -> Unit) {}

    /** Whether the page's parts may move by themselves (the interface's motion is on). */
    fun motion(): Boolean = true
}

/**
 * The Compose parts of the analytics tab: the row of its [tabs], its [summary] and [details], parts of the page
 * drawn as one Compose view (AnalyticsPage puts the portfolio's history between them, shown on its own tab). Each
 * part shows what belongs to the tab that is open (AnalyticsTabs) and nothing on the others, so the page is as long
 * as one tab. A tab is opened by a tap on the row, which stays in sight, or a swipe sideways over the page.
 * Figures and choices live in [model]; only the palette is the host's own. A page drawn again composes the parts
 * anew: the bars' growth is kept here ([Bars]), so they go on from where they were and do not grow again, as they
 * did not while the same views were reused.
 */
class AnalyticsHost(private val model: AnalyticsViewModel, private val actions: AnalyticsActions) {
    private val palette = mutableStateOf(AuroraTheme.light())

    /** The bars' widths, kept across the page's compositions. */
    internal val bars = Bars()
    private val with = DetailsWith(actions, bars)

    /** How many summaries are on a page now, on whichever tab: the page is on screen while one is. */
    private var placed = 0

    /** The tabs beside the one open, as a swipe sideways steps to them. */
    private val beside = object : Sideways {
        override fun has(step: Int) = model.tab + step in AnalyticsTabs.TITLES.indices

        override fun go(step: Int) = open(model.tab + step)
    }

    /** The row stays in sight as the page scrolls, and a swipe sideways over the page steps through the tabs. */
    val tabs: PagePart = object : Pinned {
        override val pin = Pin(beside, { palette.value.background }, actions::motion)

        @Composable
        override fun Content() {
            if (model.data != null) TabRow(model.tab, palette.value) { open(it) }
        }
    }

    /** Opens [tab], tapped or swiped to: it comes in from its side, seen from its start. */
    private fun open(tab: Int) {
        val step = tab - model.tab
        if (step == 0) return
        model.tab = tab
        (tabs as Pinned).pin.entered(step)
    }

    val summary: PagePart = object : PagePart {
        @Composable
        override fun Content() {
            DisposableEffect(Unit) {
                placed++
                onDispose { placed-- }
            }
            if (model.tab == AnalyticsTabs.OVERVIEW) model.data?.let { Summary(it, palette.value, model) }
        }
    }

    val details: PagePart = object : PagePart {
        @Composable
        override fun Content() {
            model.data?.let { Details(it, palette.value, model, with, model.tab) }
        }
    }

    fun update(next: AnalyticsState, colors: AuroraTheme.Palette) {
        palette.value = colors
        model.data = next
    }

    /**
     * The summary and the details of every tab in one view, for the page to be composed ahead, unseen, before it is
     * first shown (AnalyticsPage's warm-up). It is not the page: the page is not on screen while only it is.
     */
    fun ahead(context: Context): ComposeView = ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
        setContent {
            CoinfolioTheme(palette.value) {
                model.data?.let { s ->
                    Column {
                        Summary(s, palette.value, model)
                        Details(s, palette.value, model, with, null)
                    }
                }
            }
        }
    }

    val isShowing: Boolean get() = placed > 0
}

/** What the details are drawn with: what a tap on a coin does and where its logo is, and the bars' widths. */
internal class DetailsWith(val actions: AnalyticsActions, val bars: Bars)

// ------------------------------------------------------------------ summary

@Composable
internal fun Summary(s: AnalyticsState, p: AuroraTheme.Palette, m: AnalyticsViewModel) {
    val resultColor = tone(s.profit, s.percentsHidden, p)
    val animatedProfit by animateFloatAsState((s.profit ?: 0.0).toFloat(), tween(320, easing = FastOutSlowInEasing),
        label = "profit")
    Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        Overline(appText(R.string.portfolio_result), p)
        Text(
            if (s.hidden) "••••" else if (s.profit == null) appText(R.string.no_full_valuation)
            else Formats.signedMoney(animatedProfit.toDouble()),
            style = VogueType.figure(44.sp), color = resultColor, modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.height(14.dp))
        Rule(p)
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            Figure(appText(R.string.put_in), hide(s, Formats.money(s.invested)), p, Modifier.weight(1f))
            VRule(p)
            Figure(appText(R.string.now), hide(s, s.value?.let { Formats.money(it) } ?: "—"), p, Modifier.weight(1f))
        }
        Rule(p)
        // Honest profit: what the user's money earned and how the holdings themselves did.
        Row(Modifier.fillMaxWidth().clickable { m.returnsExplained = !m.returnsExplained }.padding(vertical = 12.dp)) {
            Figure(appText(R.string.money_return),
                hidePercent(s, s.profitPercent?.let { Formats.signedPercent(it) } ?: "—"), p,
                Modifier.weight(1f), tone(s.profitPercent, s.percentsHidden, p), appText(R.string.profit_over_invested))
            VRule(p)
            Figure(appText(R.string.portfolio_return),
                hidePercent(s, s.portfolioReturn?.let { Formats.signedPercent(it) } ?: "—"), p,
                Modifier.weight(1f), tone(s.portfolioReturn, s.percentsHidden, p), appText(R.string.excluding_top_ups))
        }
        Text(appText(if (m.returnsExplained) R.string.hide_explanation else R.string.whats_the_difference),
            style = VogueType.text(12.sp, FontWeight.SemiBold), color = Color(p.accent),
            modifier = Modifier.clickable { m.returnsExplained = !m.returnsExplained }.padding(bottom = 10.dp))
        AnimatedVisibility(m.returnsExplained, enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()) {
            Text(appText(R.string.returns_explained),
                style = VogueType.text(13.sp), color = Color(p.text), modifier = Modifier.padding(bottom = 12.dp))
        }
        Rule(p)
        // With the amounts hidden the percents left are the only measure.
        val inMoney = m.extremesInMoney && !s.hidden
        val extremes = if (s.percentsHidden) null else AnalyticsViewModel.extremes(s.coins, inMoney)
        if (extremes != null) {
            // Tap toggles between the best/worst by percent and by money (they can be different coins); with the
            // amounts hidden there is nothing to toggle.
            val (best, worst) = extremes
            fun shown(c: AnalyticsCoin) = c.symbol + " " +
                if (inMoney) Formats.signedMoney(c.profit!!) else Formats.signedPercent(c.profitPercent!!)
            val said = appText(R.string.best_and_worst_said)
            val toggled = if (s.hidden) Modifier else Modifier.clickable { m.extremesInMoney = !m.extremesInMoney }
                .semantics { contentDescription = said }
            Row(Modifier.fillMaxWidth().then(toggled).padding(vertical = 12.dp)) {
                val bestSaid = if (inMoney) R.string.best_in_money else R.string.best_in_percent
                val worstSaid = if (inMoney) R.string.worst_in_money else R.string.worst_in_percent
                Figure(appText(bestSaid), shown(best), p, Modifier.weight(1f),
                    tone(if (inMoney) best.profit else best.profitPercent, false, p))
                VRule(p)
                Figure(appText(worstSaid), shown(worst), p, Modifier.weight(1f),
                    tone(if (inMoney) worst.profit else worst.profitPercent, false, p))
            }
            Rule(p)
        }
        if (s.missing.isNotEmpty())
            Text(
                if (s.missing.size > 5) {
                    appText(R.string.no_quotes_and_more, s.missing.take(5).listed(), s.missing.size - 5)
                } else {
                    appText(R.string.no_quotes, s.missing.listed())
                },
                style = VogueType.text(12.sp), color = Color(p.muted), modifier = Modifier.padding(top = 8.dp))
        if (s.atTodaysRate > 0)
            Text(appText(R.string.at_todays_rate, Formats.currency, s.atTodaysRate),
                style = VogueType.text(12.sp), color = Color(p.muted), modifier = Modifier.padding(top = 8.dp))
    }
}

// ------------------------------------------------------------------ building blocks

@Composable
internal fun Section(title: String, p: AuroraTheme.Palette) {
    Text(title, style = VogueType.figure(26.sp, FontWeight.SemiBold), color = Color(p.text),
        modifier = Modifier.padding(top = 28.dp, bottom = 8.dp).semantics { heading() })
}

@Composable
internal fun Overline(text: String, p: AuroraTheme.Palette) =
    KitWholeWords(text.uppercase(Texts.locale()), VogueType.overline(), p.muted)

@Composable
internal fun Rule(p: AuroraTheme.Palette) = Box(Modifier.fillMaxWidth().height(0.75.dp).background(Color(p.border)))

@Composable
internal fun VRule(p: AuroraTheme.Palette) =
    Box(Modifier.padding(horizontal = 10.dp).width(0.75.dp).height(38.dp).background(Color(p.border)))

@Composable
internal fun Figure(label: String, value: String, p: AuroraTheme.Palette, modifier: Modifier,
                   valueColor: Color = Color(p.text), hint: String? = null) {
    Column(modifier) {
        Overline(label, p)
        KitOneLine(value, VogueType.text(17.sp, FontWeight.SemiBold), valueColor.toArgb(),
            Modifier.padding(top = 4.dp))
        if (hint != null) Text(hint, style = VogueType.text(11.sp), color = Color(p.muted))
    }
}

internal fun tone(value: Double?, hidden: Boolean, p: AuroraTheme.Palette): Color =
    Color(if (value == null || hidden) p.muted else if (value < 0) p.negativeText else p.positiveText)

internal fun hide(s: AnalyticsState, text: String) = if (s.hidden) "••••" else text

/** A percent as [hide] says an amount: hidden with the amounts, unless the eye leaves the percents. */
internal fun hidePercent(s: AnalyticsState, text: String) = if (s.percentsHidden) "••••" else text

/**
 * The widths of the contribution bars, by their place in the list, kept outside a composition: a page drawn again
 * goes on from where they were. A bar no longer shown (the list is shorter, or drawn whole after «Показать все») is
 * forgotten, and grows from 0 when it is shown again, as a remembered width did.
 */
internal class Bars {
    private val widths = HashMap<Int, Animatable<Float, AnimationVector1D>>()

    /** The width of the bar at [index]: 0 until it first grows. */
    fun at(index: Int): Animatable<Float, AnimationVector1D> = widths.getOrPut(index) { Animatable(0f) }

    /** Only the first [count] bars are shown now. */
    fun keep(count: Int) {
        widths.keys.removeAll { it >= count }
    }
}

/** Grows [anim] from 0 the first time it is shown, then follows later changes smoothly. */
@Composable
internal fun appear(target: Float, index: Int, anim: Animatable<Float, AnimationVector1D>): Float {
    LaunchedEffect(target) {
        val delay = if (anim.value == 0f) index * 25 else 0
        anim.animateTo(target, tween(340, delayMillis = delay, easing = FastOutSlowInEasing))
    }
    return anim.value
}
