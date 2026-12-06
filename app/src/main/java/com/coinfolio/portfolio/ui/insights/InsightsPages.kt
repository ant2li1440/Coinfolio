package com.coinfolio.portfolio.ui.insights

import android.content.Context
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.Insights
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.kitLineSpaced
import com.coinfolio.portfolio.ui.kit.kitMuted
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitSpoken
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
) {
    companion object {
        @JvmStatic fun from(p: AuroraTheme.Palette) = InsightsColors(
            ink = p.text, muted = kitMuted(p.dark, p.muted), line = p.border, page = p.background,
            accent = p.accent, pressed = p.raised, positive = p.positiveText, negative = p.negativeText,
            gold = p.gold, dark = p.dark,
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
 * yesterday's prices are known), how many coins the portfolio holds, and whether amounts are hidden.
 */
data class TodayState(val today: Insights.Today?, val coinCount: Int, val hidden: Boolean)

/**
 * The «Что произошло сегодня» page and the «Анализ портфеля» page in Compose. They only draw: the
 * figures come ready from Insights. Each call makes the page's view for the activity's content column.
 */
class InsightsPages(private val context: Context, private val actions: InsightsActions) {
    /** [press] shrinks a row while it is held (the app's motion setting). */
    fun today(state: TodayState, colors: InsightsColors, press: Boolean): View =
        ComposeView(context).apply { setContent { TodayPage(state, colors, press, actions) } }

    /** The risk score with its scale, then the report's paragraphs; [animate] the first time it opens. */
    fun analysis(report: Insights.Report, animate: Boolean, colors: InsightsColors): View =
        ComposeView(context).apply { setContent { AnalysisPage(report, animate, colors) } }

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

/** The rows of the coins that moved the portfolio today, as the View version wrote them. */
fun moverLines(state: TodayState, c: InsightsColors, names: (String) -> String): List<MoverLine> {
    val today = state.today ?: return emptyList()
    return today.movers.map { coin ->
        val amount = signed(state, coin.changeToday, Formats::signedMoney)
        val price = signed(state, coin.changeTodayPercent ?: 0.0, Formats::signedPercent)
        val name = names(coin.id)
        MoverLine(
            coin.id, coin.symbol, name, amount, "цена " + price, tone(state, coin.changeToday ?: 0.0, c),
            name + ": " + amount + ", цена " + price + ". Открыть монету",
        )
    }
}

private fun signed(state: TodayState, value: Double?, format: (Double) -> String) =
    if (state.hidden) InsightsPages.PRIVATE_VALUE else value?.let(format) ?: "—"

/** Signed amounts turn muted while amounts are hidden, as ViewKit.text did. */
private fun tone(state: TodayState, value: Double, c: InsightsColors) =
    if (state.hidden) c.muted else if (value < 0) c.negative else c.positive

/** The closing note; [missing] coins have no price from yesterday. */
fun todayNote(missing: Int): String {
    val gaps = if (missing > 0) {
        " Без вчерашней цены: " + missing + " " + Formats.plural(missing, "монета", "монеты", "монет") + "."
    } else {
        ""
    }
    return "Считается движение цены на монеты, которые у вас есть сейчас: " +
        "покупки и продажи за сутки не выдаются за рост или падение." + gaps
}

@Composable
fun TodayPage(state: TodayState, c: InsightsColors, press: Boolean, actions: InsightsActions) {
    Column(Modifier.fillMaxWidth()) {
        val today = state.today
        if (today == null) {
            KitSpaced("Ждём вчерашние котировки. Потяните главный экран вниз, чтобы обновить цены.", 14.sp, c.muted)
            return@Column
        }
        KitOverline("Изменение за 24 часа", c.muted)
        KitLabel(signed(state, today.change, Formats::signedMoney), kitType(38.sp), tone(state, today.change, c))
        if (today.percent != null) {
            KitSpaced(signed(state, today.percent, Formats::signedPercent) + " к стоимости сутки назад", 13.sp, c.muted)
        }
        KitSpaced(Insights.todayStory(today), 14.sp, c.ink)
        Spacer(Modifier.height(14.dp))
        KitHairline(c.line)
        for (line in moverLines(state, c, actions::assetName)) MoverRow(line, c, press) { actions.openAsset(line.coin) }
        KitSpaced(todayNote(state.coinCount - today.movers.size), 12.sp, c.muted)
    }
}

@Composable
fun AnalysisPage(report: Insights.Report, animate: Boolean, c: InsightsColors) {
    Column(Modifier.fillMaxWidth()) {
        KitOverline("Составлено по вашим данным", c.muted)
        Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp)) {
            KitLabel(report.score.toString() + " / 100", kitType(34.sp), c.ink)
            KitSpaced("Профиль риска: " + report.level, 13.sp, c.muted)
            RiskScale(report.score, c, Modifier.padding(top = 8.dp).fillMaxWidth().height(18.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
                KitLabel("консервативный", kitType(11.sp), c.muted, Modifier.weight(1f))
                KitLabel("агрессивный", kitType(11.sp), c.muted, Modifier.weight(1f), TextAlign.End)
            }
        }
        KitHairline(c.line)
        report.paragraphs.forEachIndexed { index, paragraph -> Paragraph(paragraph, index, animate, c) }
    }
}

/** How the report's paragraphs appear the first time (AuroraMotion.sequence): rise and fade in, in turn. */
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
        KitLabel(p.text, style, if (note) c.muted else c.ink, Modifier.padding(top = 4.dp))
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
    val description = "Риск " + score + " из 100"
    Canvas(modifier.semantics { contentDescription = kitSpoken(description) }) {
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

/** A held row shrinks a little (AuroraMotion.press) and shows the raised surface with an accent edge. */
private const val PRESSED_SCALE = .97f
private const val PRESS_MILLIS = 120
private const val RELEASE_MILLIS = 150

/** A tappable two-line row followed by a rule (ViewKit.ledgerRow). */
@Composable
private fun MoverRow(line: MoverLine, c: InsightsColors, press: Boolean, open: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        if (press && pressed) PRESSED_SCALE else 1f,
        tween(if (pressed) PRESS_MILLIS else RELEASE_MILLIS),
        label = "press",
    )
    val shape = RoundedCornerShape(14.dp)
    val edge = with(LocalDensity.current) { max(1, 0.75.dp.toPx().roundToInt()).toDp() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(if (pressed) Color(c.pressed) else Color.Transparent, shape)
            .border(edge, if (pressed || focused) Color(c.accent) else Color.Transparent, shape)
            .clickable(interaction, indication = null, onClick = open)
            .semantics { contentDescription = kitSpoken(line.description) }
            .padding(vertical = 10.dp),
        verticalAlignment = KitCenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            KitLabel(line.symbol, kitType(14.sp, bold = true), c.ink)
            KitLabel(line.name, kitType(12.sp), c.muted)
        }
        // As wide as its widest line (a wrap_content LinearLayout), each line aligned to the end.
        Column(Modifier.width(IntrinsicSize.Max), horizontalAlignment = Alignment.End) {
            KitLabel(line.amount, kitType(14.sp, bold = true), line.tone, align = TextAlign.End)
            if (line.detail.isNotEmpty()) KitLabel(line.detail, kitType(12.sp), c.muted, align = TextAlign.End)
        }
    }
    KitHairline(c.line)
}
