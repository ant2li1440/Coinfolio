package com.coinfolio.portfolio.ui.insights

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.Insights
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.ui.UiText
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitLedgerRow
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.LedgerLine
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitLineSpaced
import com.coinfolio.portfolio.ui.kit.kitMuted
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Colours of the two pages: the ones ViewKit gave the View version (ViewKit.setPalette). */
data class InsightsColors(
    val ink: Int,
    val muted: Int,
    val line: Int,
    val page: Int,
    val accent: Int,
    val pressed: Int,
    val positive: Int,
    val negative: Int,
    val gold: Int,
    val dark: Boolean,
    /** The rows' own colours (ViewKit.ledgerRow). */
    val kit: KitColors,
) {
    companion object {
        @JvmStatic fun from(p: AuroraTheme.Palette) = InsightsColors(
            ink = p.text, muted = kitMuted(p.dark, p.muted), line = p.border, page = p.background,
            accent = p.accent, pressed = p.raised, positive = p.positiveText, negative = p.negativeText,
            gold = p.gold, dark = p.dark, kit = KitColors.from(p),
        )
    }
}

/** What the «Сегодня» page needs from the activity. */
interface InsightsActions {
    fun assetName(coin: String): String
    fun openAsset(coin: String)
}

/**
 * What the «Сегодня» page shows: the day's change and the coins that moved it ([today] is null until
 * yesterday's prices are known), how many coins the portfolio holds, and whether amounts are hidden, and the percents
 * with them.
 */
data class TodayState(
    val today: Insights.Today?,
    val coinCount: Int,
    val hidden: Boolean,
    val percentsHidden: Boolean = hidden,
)

/**
 * The «Что произошло сегодня» page and the «Анализ портфеля» page in Compose. They only draw: the
 * figures come ready from Insights. Each call makes the page's part under its heading, for the page's Compose view.
 */
class InsightsPages(private val actions: InsightsActions) {
    /** [press] shrinks a row while it is held (the app's motion setting). */
    fun today(state: TodayState, colors: InsightsColors, press: Boolean): PagePart = part {
        TodayPage(state, colors, press, actions)
    }

    /** The risk score with its scale, then the report's paragraphs; [animate] the first time it opens. */
    fun analysis(report: Insights.Report, animate: Boolean, colors: InsightsColors): PagePart = part {
        AnalysisPage(report, animate, colors)
    }

    /**
     * The note either page shows in place of its figures: the portfolio still loading, the amounts hidden, or why
     * the portfolio could not be counted ([failed]), in the negative tone unless the amounts are [hidden] (ViewKit.text
     * muted a signed colour while they were).
     */
    fun note(text: UiText, failed: Boolean, hidden: Boolean, colors: InsightsColors): PagePart {
        val tone = if (failed && !hidden) colors.negative else colors.muted
        return part { NotePage(text.said(LocalContext.current), tone) }
    }

    private fun part(content: @Composable () -> Unit) = object : PagePart {
        @Composable
        override fun Content() = content()
    }

    companion object {
        const val PRIVATE_VALUE = "••••"
    }
}

/** A mover's row: symbol and name left, amount and price change right; read out as [description]. */
data class MoverLine(
    val coin: String,
    val symbol: String,
    val name: String,
    val amount: String,
    val detail: String,
    val tone: Int,
    val description: String,
)

/** The rows of the coins that moved the portfolio today, as the View version wrote them, in [context]'s language. */
fun moverLines(context: Context, state: TodayState, c: InsightsColors, names: (String) -> String): List<MoverLine> {
    val today = state.today ?: return emptyList()
    return today.movers.map { coin ->
        val amount = signed(state.hidden, coin.changeToday, Formats::signedMoney)
        val price = signed(state.percentsHidden, coin.changeTodayPercent ?: 0.0, Formats::signedPercent)
        val name = names(coin.id)
        MoverLine(
            coin.id, coin.symbol, name, amount, Texts.get(context, R.string.price_change, price),
            tone(state, coin.changeToday ?: 0.0, c), Texts.get(context, R.string.mover_said, name, amount, price),
        )
    }
}

private fun signed(hidden: Boolean, value: Double?, format: (Double) -> String) =
    if (hidden) InsightsPages.PRIVATE_VALUE else value?.let(format) ?: "—"

/** Signed amounts turn muted while the percents are hidden, as ViewKit.text did. */
private fun tone(state: TodayState, value: Double, c: InsightsColors) =
    if (state.percentsHidden) c.muted else if (value < 0) c.negative else c.positive

/** The closing note, in [context]'s language; [missing] coins have no price from yesterday. */
fun todayNote(context: Context, missing: Int): String {
    val note = Texts.get(context, R.string.today_note)
    if (missing <= 0) return note
    return note + " " + Texts.plural(context, R.plurals.coins_without_yesterday_price, missing, missing)
}

@Composable
fun TodayPage(state: TodayState, c: InsightsColors, press: Boolean, actions: InsightsActions) {
    Column(Modifier.fillMaxWidth()) {
        val today = state.today
        if (today == null) {
            KitSpaced(appText(R.string.waiting_for_yesterday), 14.sp, c.muted)
            return@Column
        }
        KitOverline(appText(R.string.change_in_24_hours), c.muted)
        KitLabel(signed(state.hidden, today.change, Formats::signedMoney), kitType(38.sp), tone(state, today.change, c))
        if (today.percent != null) {
            val percent = signed(state.percentsHidden, today.percent, Formats::signedPercent)
            KitSpaced(appText(R.string.vs_value_day_ago, percent), 13.sp, c.muted)
        }
        val context = LocalContext.current
        KitSpaced(Insights.todayStory(context, today), 14.sp, c.ink)
        Spacer(Modifier.height(14.dp))
        KitHairline(c.line)
        for (line in moverLines(context, state, c, actions::assetName)) {
            MoverRow(line, c, press) { actions.openAsset(line.coin) }
        }
        KitSpaced(todayNote(context, state.coinCount - today.movers.size), 12.sp, c.muted)
    }
}

/** A page's note in place of its figures, in [tone] (as ViewKit.addNote adds one, at 14sp). */
@Composable
fun NotePage(text: String, tone: Int) {
    Column(Modifier.fillMaxWidth()) { KitSpaced(text, 14.sp, tone) }
}

@Composable
fun AnalysisPage(report: Insights.Report, animate: Boolean, c: InsightsColors) {
    Column(Modifier.fillMaxWidth()) {
        KitOverline(appText(R.string.built_from_your_data), c.muted)
        Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp)) {
            KitLabel(report.score.toString() + " / 100", kitType(34.sp), c.ink)
            KitSpaced(appText(R.string.risk_profile, report.level), 13.sp, c.muted)
            RiskScale(report.score, c, Modifier.padding(top = 8.dp).fillMaxWidth().height(18.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
                KitLabel(appText(R.string.conservative), kitType(11.sp), c.muted, Modifier.weight(1f))
                KitLabel(appText(R.string.aggressive), kitType(11.sp), c.muted, Modifier.weight(1f), TextAlign.End)
            }
        }
        KitHairline(c.line)
        report.paragraphs.forEachIndexed { index, paragraph -> Paragraph(paragraph, index, animate, c) }
    }
}

/** How the report's paragraphs appear the first time, as paragraphs of Views did: rise 8dp and fade in, in turn. */
private const val REVEAL_MILLIS = 300
private const val REVEAL_DELAY_MILLIS = 260
private const val REVEAL_STEP_MILLIS = 150

/** AuroraMotion.EASE. */
private val EASE = CubicBezierEasing(a = .2f, b = 0f, c = 0f, d = 1f)

/** A paragraph of the report: a tone mark and a title (none for the closing note), then the text. */
@Composable
private fun Paragraph(p: Insights.Paragraph, index: Int, animate: Boolean, c: InsightsColors) {
    val shown = remember { Animatable(if (animate) 0f else 1f) }
    if (animate) {
        LaunchedEffect(Unit) {
            val delay = REVEAL_DELAY_MILLIS + index * REVEAL_STEP_MILLIS
            shown.animateTo(1f, tween(REVEAL_MILLIS, delayMillis = delay, easing = EASE))
        }
    }
    val rise = with(LocalDensity.current) { 8.dp.toPx() }
    val note = p.title.isEmpty()
    Column(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                alpha = shown.value
                translationY = (1 - shown.value) * rise
            }
            .padding(top = 14.dp, bottom = 2.dp),
    ) {
        if (!note) {
            val tone = if (p.tone < 0) c.negative else if (p.tone > 0) c.positive else c.gold
            Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
                Box(Modifier.padding(end = 10.dp).width(14.dp).height(kitPixels(1)).background(Color(tone)))
                KitLabel(p.title, kitType(20.sp), c.ink, Modifier.weight(1f))
            }
        }
        val style = kitLineSpaced(kitType(if (note) 12.sp else 14.sp), 3.dp)
        KitLabel(joinSigns(p.text), style, if (note) c.muted else c.ink, Modifier.padding(top = 4.dp))
    }
}

/** The risk scale: three zones (calm, middle, risky), a 3dp track and a 5dp marker at the score. */
private const val MIDDLE_FROM = .3f
private const val RISKY_FROM = .6f
private const val TRACK_DP = 3
private const val ZONE_GAP_DP = 2
private const val MARKER_DP = 5
private const val MARKER_HOLE_DP = 2
private const val ZONE_ALPHA_DARK = 110
private const val ZONE_ALPHA_LIGHT = 90
private const val OPAQUE = 255f
private const val FULL_SCORE = 100f

/** A thin three-zone scale with a marker at the risk score. */
@Composable
private fun RiskScale(score: Int, c: InsightsColors, modifier: Modifier) {
    val description = appText(R.string.risk_score_said, score)
    Canvas(modifier.semantics { contentDescription = description }) {
        fun px(dp: Int) = (dp * density).roundToInt().toFloat()
        val w = size.width
        val y = size.height / 2f
        val t = max(2f, px(TRACK_DP))
        val zones = intArrayOf(c.positive, c.gold, c.negative)
        val bounds = floatArrayOf(0f, MIDDLE_FROM, RISKY_FROM, 1f)
        val alpha = (if (c.dark) ZONE_ALPHA_DARK else ZONE_ALPHA_LIGHT) / OPAQUE
        for (i in zones.indices) {
            val from = w * bounds[i] + if (i == 0) 0f else px(ZONE_GAP_DP)
            val to = w * bounds[i + 1]
            drawRoundRect(
                Color(zones[i]).copy(alpha = alpha),
                topLeft = Offset(from, y - t / 2),
                size = Size(to - from, t),
                cornerRadius = CornerRadius(t / 2, t / 2),
            )
        }
        val x = max(px(MARKER_DP), min(w - px(MARKER_DP), w * score / FULL_SCORE))
        drawCircle(Color(c.ink), px(MARKER_DP), Offset(x, y))
        drawCircle(Color(c.page), px(MARKER_HOLE_DP), Offset(x, y))
    }
}

/** A mover's row: ViewKit.ledgerRow with the coin's symbol and name, its amount and price change. */
@Composable
private fun MoverRow(line: MoverLine, c: InsightsColors, press: Boolean, open: () -> Unit) = KitLedgerRow(
    LedgerLine(line.symbol, line.name, line.amount, line.detail, line.tone, line.description),
    c.kit,
    press,
    open = open,
)
