package com.coinfolio.portfolio.ui.analytics

import android.content.Context
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.VogueType

interface AnalyticsActions {
    fun openCoin(id: String)
    fun bindLogo(image: ImageView, fallback: TextView, id: String, glyph: String)

    /** A logo already loaded, or null. */
    fun cachedLogo(id: String): android.graphics.Bitmap? = null

    /** Loads a logo in the background; [done] runs on the main thread. */
    fun loadLogo(id: String, done: (android.graphics.Bitmap) -> Unit) {}
}

/**
 * Hosts the Compose parts of the analytics tab. The same views are reused across
 * screen rebuilds, so updates animate from the previous values instead of restarting.
 * Figures and choices live in [model]; only the palette is the host's own.
 */
class AnalyticsHost(context: Context, private val model: AnalyticsViewModel, private val actions: AnalyticsActions) {
    private val palette = mutableStateOf(AuroraTheme.light())

    val summary: ComposeView = host(context) { s, p -> Summary(s, p, model) }
    val details: ComposeView = host(context) { s, p -> Details(s, p, model, actions) }

    private fun host(context: Context, body: @Composable (AnalyticsState, AuroraTheme.Palette) -> Unit) =
        ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { model.data?.let { body(it, palette.value) } }
        }

    fun update(next: AnalyticsState, colors: AuroraTheme.Palette) {
        palette.value = colors
        model.data = next
    }

    /** Detaches both views from the previous screen before they join a new one. */
    fun detach() {
        (summary.parent as? ViewGroup)?.removeView(summary)
        (details.parent as? ViewGroup)?.removeView(details)
    }

    val isShowing: Boolean get() = summary.isAttachedToWindow
}

// ------------------------------------------------------------------ summary

@Composable
internal fun Summary(s: AnalyticsState, p: AuroraTheme.Palette, m: AnalyticsViewModel) {
    val resultColor = tone(s.profit, s.hidden, p)
    val animatedProfit by animateFloatAsState((s.profit ?: 0.0).toFloat(), tween(320, easing = FastOutSlowInEasing),
        label = "profit")
    Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        Overline("Результат портфеля", p)
        Text(
            if (s.hidden) "••••" else if (s.profit == null) I18n.tr("Нет полной оценки")!!
            else Formats.signedMoney(animatedProfit.toDouble()),
            style = VogueType.figure(44.sp), color = resultColor, modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.height(14.dp))
        Rule(p)
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            Figure("Вложено", hide(s, Formats.money(s.invested)), p, Modifier.weight(1f))
            VRule(p)
            Figure("Сейчас", hide(s, s.value?.let { Formats.money(it) } ?: "—"), p, Modifier.weight(1f))
        }
        Rule(p)
        // Honest profit: what the user's money earned and how the holdings themselves did.
        Row(Modifier.fillMaxWidth().clickable { m.returnsExplained = !m.returnsExplained }.padding(vertical = 12.dp)) {
            Figure("Доходность ваших денег", hide(s, s.profitPercent?.let { Formats.signedPercent(it) } ?: "—"), p,
                Modifier.weight(1f), tone(s.profitPercent, s.hidden, p), "прибыль ÷ вложено")
            VRule(p)
            Figure("Доходность портфеля", hide(s, s.portfolioReturn?.let { Formats.signedPercent(it) } ?: "—"), p,
                Modifier.weight(1f), tone(s.portfolioReturn, s.hidden, p), "без учёта докупок")
        }
        Text(I18n.tr(if (m.returnsExplained) "Скрыть пояснение" else "В чём разница? Нажмите, чтобы узнать")!!,
            style = VogueType.text(12.sp, FontWeight.SemiBold), color = Color(p.accent),
            modifier = Modifier.clickable { m.returnsExplained = !m.returnsExplained }.padding(bottom = 10.dp))
        AnimatedVisibility(m.returnsExplained, enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()) {
            Text(I18n.tr(RETURNS_EXPLAINED)!!,
                style = VogueType.text(13.sp), color = Color(p.text), modifier = Modifier.padding(bottom = 12.dp))
        }
        Rule(p)
        val extremes = if (s.hidden) null else AnalyticsViewModel.extremes(s.coins, m.extremesInMoney)
        if (extremes != null) {
            // Tap toggles between the best/worst by percent and by money (they can be different coins).
            val (best, worst) = extremes
            fun shown(c: AnalyticsCoin) = c.symbol + " " +
                if (m.extremesInMoney) Formats.signedMoney(c.profit!!) else Formats.signedPercent(c.profitPercent!!)
            Row(Modifier.fillMaxWidth().clickable { m.extremesInMoney = !m.extremesInMoney }
                .semantics {
                    contentDescription =
                        I18n.tr("Лучшая и худшая монета. Нажмите, чтобы переключить проценты и деньги")!!
                }
                .padding(vertical = 12.dp)) {
                Figure(if (m.extremesInMoney) "Лучшая · в деньгах" else "Лучшая · в процентах", shown(best), p,
                    Modifier.weight(1f),
                    tone(if (m.extremesInMoney) best.profit else best.profitPercent, false, p))
                VRule(p)
                Figure(if (m.extremesInMoney) "Худшая · в деньгах" else "Худшая · в процентах", shown(worst), p,
                    Modifier.weight(1f),
                    tone(if (m.extremesInMoney) worst.profit else worst.profitPercent, false, p))
            }
            Rule(p)
        }
        if (s.missing.isNotEmpty())
            Text(I18n.t("Нет котировок: ", "No quotes: ") + s.missing.take(5).joinToString(", ") +
                if (s.missing.size > 5) {
                    I18n.t(" и ещё ${s.missing.size - 5}", " and ${s.missing.size - 5} more")
                } else "",
                style = VogueType.text(12.sp), color = Color(p.muted), modifier = Modifier.padding(top = 8.dp))
    }
}

// ------------------------------------------------------------------ building blocks

@Composable
internal fun Segmented(options: List<String>, current: Int, p: AuroraTheme.Palette, onSelect: (Int) -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(12.dp)).background(Color(p.raised)),
    ) {
        val cell = maxWidth / options.size
        val x by animateDpAsState(cell * current, spring(dampingRatio = .85f, stiffness = 600f), label = "segment")
        Box(Modifier.offset(x = x).width(cell).fillMaxHeight().padding(3.dp).clip(RoundedCornerShape(10.dp))
            .background(Color(p.accent)))
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            options.forEachIndexed { i, source ->
                val label = I18n.tr(source)!!
                Box(
                    Modifier.weight(1f).fillMaxHeight().clickable { onSelect(i) }
                        .semantics { selected = i == current; contentDescription = label },
                    contentAlignment = Alignment.Center,
                ) {
                    val weight = if (i == current) FontWeight.SemiBold else FontWeight.Medium
                    Text(label, style = VogueType.text(12.sp, weight),
                        color = Color(if (i == current) p.primaryText else p.muted), maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun Section(title: String, p: AuroraTheme.Palette) {
    Text(I18n.tr(title)!!, style = VogueType.figure(26.sp, FontWeight.SemiBold), color = Color(p.text),
        modifier = Modifier.padding(top = 28.dp, bottom = 8.dp))
}

@Composable
internal fun Overline(text: String, p: AuroraTheme.Palette) =
    Text(I18n.tr(text)!!.uppercase(), style = VogueType.overline(), color = Color(p.muted))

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
        Text(value, style = VogueType.text(17.sp, FontWeight.SemiBold), color = valueColor, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        if (hint != null) Text(I18n.tr(hint)!!, style = VogueType.text(11.sp), color = Color(p.muted))
    }
}

internal fun tone(value: Double?, hidden: Boolean, p: AuroraTheme.Palette): Color =
    Color(if (value == null || hidden) p.muted else if (value < 0) p.negativeText else p.positiveText)

internal fun hide(s: AnalyticsState, text: String) = if (s.hidden) "••••" else text

/** Grows a value from 0 the first time it is shown, then follows later changes smoothly. */
@Composable
internal fun appear(target: Float, index: Int): Float {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target) {
        val delay = if (anim.value == 0f) index * 25 else 0
        anim.animateTo(target, tween(340, delayMillis = delay, easing = FastOutSlowInEasing))
    }
    return anim.value
}

/** Why the two returns differ; one string, so the English dictionary finds it whole. */
private const val RETURNS_EXPLAINED =
    "Доходность ваших денег — сколько заработали все вложенные вами деньги: прибыль, делённая на всё, " +
        "что вы вложили. Она зависит от того, когда вы докупали: крупная покупка на пике снижает её, " +
        "покупка на просадке — повышает.\n\nДоходность портфеля — как выросли сами монеты, без влияния ваших " +
        "докупок: как если бы вы вложили всё в первый день и больше ничего не добавляли. Так считают " +
        "доходность фондов (метод TWR).\n\nЕсли доходность портфеля выше — монеты росли хорошо, но крупные " +
        "покупки пришлись на высокие цены. Если ниже — докупки на просадках помогли."
