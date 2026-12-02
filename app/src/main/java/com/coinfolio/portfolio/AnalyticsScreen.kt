package com.coinfolio.portfolio

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

/** One coin on the analytics screen. Amounts are USD; null means no valuation. */
data class AnalyticsCoin(
    val id: String,
    val symbol: String,
    val name: String,
    val glyph: String,
    val invested: Double,
    val value: Double?,
    val profit: Double?,
    val profitPercent: Double?,
    val share: Double?,
    val investedShare: Double?,
)

data class AnalyticsState(
    val hidden: Boolean,
    val invested: Double,
    val value: Double?,
    val profit: Double?,
    val coins: List<AnalyticsCoin>,
    val missing: List<String>,
    /** Time-weighted return since the first purchase: how the holdings did, top-ups excluded. */
    val portfolioReturn: Double? = null,
) {
    /** Profit relative to the money put in: what the user's own money earned. */
    val profitPercent: Double? get() = if (profit == null || invested <= 0) null else 100 * profit / invested
}

interface AnalyticsActions {
    fun openCoin(id: String)
    fun bindLogo(image: ImageView, fallback: TextView, id: String, glyph: String)
}

/** Vogue typography for Compose screens. */
object VogueType {
    val display = FontFamily(Font(R.font.cormorant_medium, FontWeight.Medium), Font(R.font.cormorant_semibold, FontWeight.SemiBold))
    val body = FontFamily(Font(R.font.manrope_regular, FontWeight.Normal), Font(R.font.manrope_medium, FontWeight.Medium),
        Font(R.font.manrope_semibold, FontWeight.SemiBold), Font(R.font.manrope_bold, FontWeight.Bold))

    fun figure(size: TextUnit, weight: FontWeight = FontWeight.Medium) =
        TextStyle(fontFamily = display, fontWeight = weight, fontSize = size, fontFeatureSettings = "lnum")
    fun text(size: TextUnit, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontFamily = body, fontWeight = weight, fontSize = size, fontFeatureSettings = "tnum")
    fun overline() = TextStyle(fontFamily = body, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, letterSpacing = 1.6.sp)
}

/**
 * Hosts the Compose parts of the analytics tab. The same views are reused across
 * screen rebuilds, so updates animate from the previous values instead of restarting.
 */
class AnalyticsHost(context: Context, private val actions: AnalyticsActions) {
    private val state = mutableStateOf<AnalyticsState?>(null)
    private val palette = mutableStateOf(AuroraTheme.light())
    private var sort by mutableIntStateOf(0)
    private var investedMode by mutableStateOf(false)
    private var selectedSlice by mutableStateOf<String?>(null)
    private var othersOpen by mutableStateOf(false)
    private var sortAscending by mutableStateOf(false)
    private var extremesInMoney by mutableStateOf(false)
    private var returnsExplained by mutableStateOf(false)
    private var contributionOpen by mutableStateOf(false)
    private var contributionPercent by mutableStateOf(false)

    val summary: ComposeView = host(context) { s, p -> Summary(s, p) }
    val details: ComposeView = host(context) { s, p -> Details(s, p) }

    private fun host(context: Context, body: @Composable (AnalyticsState, AuroraTheme.Palette) -> Unit) =
        ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { state.value?.let { body(it, palette.value) } }
        }

    fun update(next: AnalyticsState, colors: AuroraTheme.Palette) {
        palette.value = colors
        state.value = next
    }

    /** Detaches both views from the previous screen before they join a new one. */
    fun detach() {
        (summary.parent as? ViewGroup)?.removeView(summary)
        (details.parent as? ViewGroup)?.removeView(details)
    }

    val isShowing: Boolean get() = summary.isAttachedToWindow

    // ------------------------------------------------------------------ summary

    @Composable
    private fun Summary(s: AnalyticsState, p: AuroraTheme.Palette) {
        val resultColor = tone(s.profit, s.hidden, p)
        val animatedProfit by animateFloatAsState((s.profit ?: 0.0).toFloat(), tween(320, easing = FastOutSlowInEasing), label = "profit")
        Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
            Overline("Результат портфеля", p)
            Text(
                if (s.hidden) "••••" else if (s.profit == null) I18n.tr("Нет полной оценки")!! else Formats.signedMoney(animatedProfit.toDouble()),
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
            Row(Modifier.fillMaxWidth().clickable { returnsExplained = !returnsExplained }.padding(vertical = 12.dp)) {
                Figure("Доходность ваших денег", hide(s, s.profitPercent?.let { Formats.signedPercent(it) } ?: "—"), p,
                    Modifier.weight(1f), tone(s.profitPercent, s.hidden, p), "прибыль ÷ вложено")
                VRule(p)
                Figure("Доходность портфеля", hide(s, s.portfolioReturn?.let { Formats.signedPercent(it) } ?: "—"), p,
                    Modifier.weight(1f), tone(s.portfolioReturn, s.hidden, p), "без учёта докупок")
            }
            Text(I18n.tr(if (returnsExplained) "Скрыть пояснение" else "В чём разница? Нажмите, чтобы узнать")!!,
                style = VogueType.text(12.sp, FontWeight.SemiBold), color = Color(p.accent),
                modifier = Modifier.clickable { returnsExplained = !returnsExplained }.padding(bottom = 10.dp))
            AnimatedVisibility(returnsExplained, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Text(I18n.tr("Доходность ваших денег — сколько заработали все вложенные вами деньги: прибыль, делённая на всё, что вы вложили. " +
                        "Она зависит от того, когда вы докупали: крупная покупка на пике снижает её, покупка на просадке — повышает.\n\n" +
                        "Доходность портфеля — как выросли сами монеты, без влияния ваших докупок: как если бы вы вложили всё в первый день " +
                        "и больше ничего не добавляли. Так считают доходность фондов (метод TWR).\n\n" +
                        "Если доходность портфеля выше — монеты росли хорошо, но крупные покупки пришлись на высокие цены. " +
                        "Если ниже — докупки на просадках помогли.")!!,
                    style = VogueType.text(13.sp), color = Color(p.text), modifier = Modifier.padding(bottom = 12.dp))
            }
            Rule(p)
            val ranked = s.coins.filter { it.profitPercent != null && it.invested > 0 }
            if (!s.hidden && ranked.size >= 2) {
                // Tap toggles between the best/worst by percent and by money (they can be different coins).
                val best = if (extremesInMoney) ranked.maxBy { it.profit!! } else ranked.maxBy { it.profitPercent!! }
                val worst = if (extremesInMoney) ranked.minBy { it.profit!! } else ranked.minBy { it.profitPercent!! }
                fun shown(c: AnalyticsCoin) = c.symbol + " " + if (extremesInMoney) Formats.signedMoney(c.profit!!) else Formats.signedPercent(c.profitPercent!!)
                Row(Modifier.fillMaxWidth().clickable { extremesInMoney = !extremesInMoney }
                    .semantics { contentDescription = I18n.tr("Лучшая и худшая монета. Нажмите, чтобы переключить проценты и деньги")!! }
                    .padding(vertical = 12.dp)) {
                    Figure(if (extremesInMoney) "Лучшая · в деньгах" else "Лучшая · в процентах", shown(best), p, Modifier.weight(1f),
                        tone(if (extremesInMoney) best.profit else best.profitPercent, false, p))
                    VRule(p)
                    Figure(if (extremesInMoney) "Худшая · в деньгах" else "Худшая · в процентах", shown(worst), p, Modifier.weight(1f),
                        tone(if (extremesInMoney) worst.profit else worst.profitPercent, false, p))
                }
                Rule(p)
            }
            if (s.missing.isNotEmpty())
                Text(I18n.t("Нет котировок: ", "No quotes: ") + s.missing.take(5).joinToString(", ") + if (s.missing.size > 5) I18n.t(" и ещё ${s.missing.size - 5}", " and ${s.missing.size - 5} more") else "",
                    style = VogueType.text(12.sp), color = Color(p.muted), modifier = Modifier.padding(top = 8.dp))
        }
    }

    // ------------------------------------------------------------------ details

    @Composable
    private fun Details(s: AnalyticsState, p: AuroraTheme.Palette) {
        Column(Modifier.fillMaxWidth()) {
            if (s.hidden) {
                Text(I18n.tr("Суммы скрыты. Нажмите на глаз, чтобы показать аналитику.")!!, style = VogueType.text(14.sp),
                    color = Color(p.muted), modifier = Modifier.padding(top = 24.dp))
                return@Column
            }
            Allocation(s, p)
            Contribution(s, p)
            CoinTable(s, p)
            Spacer(Modifier.height(24.dp))
        }
    }

    private class Slice(val id: String, val label: String, val color: Color, val target: Float, val coins: List<AnalyticsCoin>)

    /** One donut, value or invested; every coin keeps its colour in both modes. */
    @Composable
    private fun Allocation(s: AnalyticsState, p: AuroraTheme.Palette) {
        val byInvested = s.coins.filter { it.invested > 0 || (it.value ?: 0.0) > 0 }.sortedByDescending { it.invested }
        if (byInvested.isEmpty()) return
        val hues = if (p.dark) VogueTheme.DARK_SERIES else VogueTheme.LIGHT_SERIES
        val top = byInvested.take(hues.size)
        val rest = byInvested.drop(hues.size)
        val othersColor = Color(p.muted).copy(alpha = .45f)
        fun share(c: AnalyticsCoin) = ((if (investedMode) c.investedShare else c.share) ?: 0.0).toFloat()
        val slices = top.mapIndexed { i, c -> Slice(c.id, c.symbol, Color(hues[i]), share(c), listOf(c)) } +
            (if (rest.isEmpty()) emptyList() else listOf(Slice("others", I18n.t("Прочие", "Others") + " (${rest.size})", othersColor, rest.sumOf { share(it).toDouble() }.toFloat(), rest)))
        val total = if (investedMode) s.invested else s.value
        Section("Распределение", p)
        Segmented(listOf("Стоимость", "Вложено"), if (investedMode) 1 else 0, p) { investedMode = it == 1; selectedSlice = null }
        Spacer(Modifier.height(16.dp))
        val animated = slices.map { slice -> key(slice.id) { animateFloatAsState(slice.target, tween(340, easing = FastOutSlowInEasing), label = "slice").value } }
        val sum = animated.sum().takeIf { it > 0f } ?: 1f
        val selected = slices.firstOrNull { it.id == selectedSlice }
        Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
            Canvas(
                Modifier.size(210.dp).pointerInput(slices.map { it.id }, animated) {
                    detectTapGestures { tap ->
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val r = hypot(tap.x - c.x, tap.y - c.y)
                        if (r < size.width * .28f || r > size.width / 2f) { selectedSlice = null; return@detectTapGestures }
                        var angle = Math.toDegrees(atan2((tap.y - c.y).toDouble(), (tap.x - c.x).toDouble())).toFloat() + 90f
                        if (angle < 0) angle += 360f
                        var start = 0f
                        for (i in slices.indices) {
                            val sweep = animated[i] / sum * 360f
                            if (angle >= start && angle < start + sweep) {
                                selectedSlice = if (selectedSlice == slices[i].id) null else slices[i].id
                                if (slices[i].id == "others") othersOpen = true
                                break
                            }
                            start += sweep
                        }
                    }
                }.semantics { contentDescription = I18n.tr("Круговая диаграмма распределения. Нажмите на сектор, чтобы увидеть монету.")!! },
            ) {
                val ring = size.minDimension * .13f
                val arc = Size(size.minDimension - ring, size.minDimension - ring)
                val origin = Offset(ring / 2f, ring / 2f)
                var start = -90f
                for (i in slices.indices) {
                    val sweep = animated[i] / sum * 360f
                    if (sweep <= 0.05f) continue
                    val gap = if (slices.size > 1) .9f else 0f
                    val emphasis = selectedSlice == null || selectedSlice == slices[i].id
                    drawArc(slices[i].color.copy(alpha = if (emphasis) 1f else .35f), start + gap / 2, max(0f, sweep - gap), false,
                        origin, arc, style = Stroke(width = if (selectedSlice == slices[i].id) ring * 1.18f else ring))
                    start += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (selected == null) {
                    Text(total?.let { Formats.money(it) } ?: "—", style = VogueType.figure(24.sp, FontWeight.SemiBold), color = Color(p.text))
                    Text(I18n.tr(if (investedMode) "ВЛОЖЕНО" else "СТОИМОСТЬ")!!, style = VogueType.overline(), color = Color(p.muted))
                } else {
                    val amount = selected.coins.sumOf { (if (investedMode) it.invested else it.value ?: 0.0) }
                    val profit = selected.coins.mapNotNull { it.profit }.sum()
                    Text(selected.label, style = VogueType.text(13.sp, FontWeight.SemiBold), color = Color(p.text))
                    Text(Formats.money(amount), style = VogueType.figure(22.sp, FontWeight.SemiBold), color = Color(p.text))
                    Text(Formats.percent(selected.target.toDouble()) + " · " + Formats.signedMoney(profit),
                        style = VogueType.text(12.sp), color = tone(profit, false, p))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        slices.forEach { slice ->
            val profit = slice.coins.mapNotNull { it.profit }.takeIf { it.isNotEmpty() }?.sum()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable {
                    if (slice.id == "others") othersOpen = !othersOpen
                    else selectedSlice = if (selectedSlice == slice.id) null else slice.id
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(slice.color))
                Text(slice.label, style = VogueType.text(14.sp, FontWeight.SemiBold), color = Color(p.text),
                    modifier = Modifier.padding(start = 10.dp).weight(1f), maxLines = 1)
                Text(Formats.percent(slice.target.toDouble()), style = VogueType.text(13.sp), color = Color(p.muted))
                Text(profit?.let { Formats.signedMoney(it) } ?: "—", style = VogueType.text(13.sp, FontWeight.SemiBold),
                    color = tone(profit, false, p), textAlign = TextAlign.End, modifier = Modifier.width(96.dp))
            }
            if (slice.id == "others") AnimatedVisibility(othersOpen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column(Modifier.padding(start = 19.dp)) {
                    slice.coins.forEach { c ->
                        Row(Modifier.fillMaxWidth().height(32.dp).clickable { actions.openCoin(c.id) }, verticalAlignment = Alignment.CenterVertically) {
                            Text(c.symbol, style = VogueType.text(13.sp), color = Color(p.text), modifier = Modifier.weight(1f))
                            Text(Formats.percent(share(c).toDouble()), style = VogueType.text(12.sp), color = Color(p.muted))
                            Text(c.profit?.let { Formats.signedMoney(it) } ?: "—", style = VogueType.text(12.sp),
                                color = tone(c.profit, false, p), textAlign = TextAlign.End, modifier = Modifier.width(96.dp))
                        }
                    }
                }
            }
            Rule(p)
        }
    }

    /** Diverging bars: what each coin earned or lost, worst first. */
    @Composable
    private fun Contribution(s: AnalyticsState, p: AuroraTheme.Palette) {
        val percent = contributionPercent
        fun amount(c: AnalyticsCoin): Double? = if (percent) c.profitPercent else c.profit
        val valued = s.coins.filter { amount(it) != null }.sortedBy { amount(it) }
        if (valued.isEmpty()) return
        // Compact by default (the biggest losers and winners), every coin after «Показать все».
        val shown = if (contributionOpen || valued.size <= 6) valued else valued.take(3) + valued.takeLast(3)
        val rest = valued - shown.toSet()
        val maxLoss = max(0.0, -(valued.minOf { amount(it)!! }))
        val maxGain = max(0.0, valued.maxOf { amount(it)!! })
        val span = (maxLoss + maxGain).takeIf { it > 0 } ?: 1.0
        val zero = (maxLoss / span).toFloat()
        Section("Вклад в результат", p)
        Text(I18n.tr("Сколько каждая монета заработала или потеряла")!!, style = VogueType.text(12.sp), color = Color(p.muted))
        Spacer(Modifier.height(8.dp))
        Segmented(listOf("В деньгах", "В процентах"), if (percent) 1 else 0, p) { contributionPercent = it == 1 }
        Spacer(Modifier.height(10.dp))
        shown.forEachIndexed { index, coin ->
            val profit = amount(coin)!!
            val label = if (percent) Formats.signedPercent(profit) else Formats.signedMoney(profit)
            val width = appear((abs(profit) / span).toFloat(), index)
            Row(
                Modifier.fillMaxWidth().height(30.dp).semantics { contentDescription = "${coin.name}: $label" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(coin.symbol, style = VogueType.text(13.sp, FontWeight.SemiBold), color = Color(p.text),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(58.dp))
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                    val full = maxWidth
                    Box(Modifier.offset(x = full * zero).width(1.dp).fillMaxHeight().background(Color(p.border)))
                    val bar = full * width
                    val start = if (profit < 0) full * zero - bar else full * zero
                    Box(Modifier.offset(x = start).align(Alignment.CenterStart).width(bar).height(10.dp)
                        .clip(RoundedCornerShape(3.dp)).background(Color(if (profit < 0) p.negative else p.positive).copy(alpha = .85f)))
                }
                Text(label, style = VogueType.text(12.sp, FontWeight.SemiBold),
                    color = tone(profit, false, p), textAlign = TextAlign.End, modifier = Modifier.width(90.dp))
            }
        }
        if (valued.size > 6)
            Text(if (contributionOpen) I18n.t("Свернуть", "Collapse") else I18n.t("Показать все · ${valued.size}", "Show all · ${valued.size}") +
                    if (rest.isNotEmpty() && !percent) I18n.t(" (ещё ${rest.size}: ", " (${rest.size} more: ") + Formats.signedMoney(rest.sumOf { it.profit!! }) + ")" else "",
                style = VogueType.text(12.sp, FontWeight.SemiBold), color = Color(p.accent),
                modifier = Modifier.clickable { contributionOpen = !contributionOpen }.padding(top = 8.dp, bottom = 4.dp))
    }

    /** Compact table with a sliding sort selector. */
    @Composable
    private fun CoinTable(s: AnalyticsState, p: AuroraTheme.Palette) {
        val options = listOf("Результат", "Доходность", "Стоимость", "Вложено")
        Section("Монеты", p)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                // Tapping the selected option again flips the order too.
                Segmented(options, sort, p) { if (it == sort) sortAscending = !sortAscending else sort = it }
            }
            val arrow = I18n.tr(if (sortAscending) "По возрастанию" else "По убыванию")!!
            Box(Modifier.padding(start = 8.dp).size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color(p.raised))
                .clickable { sortAscending = !sortAscending }.semantics { contentDescription = arrow },
                contentAlignment = Alignment.Center) {
                Text(if (sortAscending) "↑" else "↓", style = VogueType.text(18.sp, FontWeight.SemiBold), color = Color(p.accent))
            }
        }
        Text(I18n.tr(if (sortAscending) "от меньшего к большему" else "от большего к меньшему")!!, style = VogueType.text(11.sp),
            color = Color(p.muted), modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(4.dp))
        AnimatedContent(targetState = sort to sortAscending, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "sort") { (order, ascending) ->
            val key: (AnalyticsCoin) -> Double? = when (order) {
                0 -> { c -> c.profit }
                1 -> { c -> c.profitPercent }
                2 -> { c -> c.value }
                else -> { c -> c.invested }
            }
            // Coins without a figure always go last.
            val known = s.coins.filter { key(it) != null }.sortedBy { key(it)!! }
            val rows = (if (ascending) known else known.reversed()) + s.coins.filter { key(it) == null }
            Column { rows.forEach { CoinRow(it, p); Rule(p) } }
        }
    }

    @Composable
    private fun CoinRow(c: AnalyticsCoin, p: AuroraTheme.Palette) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable { actions.openCoin(c.id) }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Logo(c, p)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(c.symbol, style = VogueType.text(15.sp, FontWeight.SemiBold), color = Color(p.text), maxLines = 1)
                Text("${c.name} · " + I18n.t("доля ", "share ") + (c.share?.let { Formats.percent(it) } ?: "—"), style = VogueType.text(12.sp),
                    color = Color(p.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(c.value?.let { Formats.money(it) } ?: "—", style = VogueType.text(15.sp, FontWeight.SemiBold), color = Color(p.text))
                Text((c.profit?.let { Formats.signedMoney(it) } ?: "—") + (c.profitPercent?.let { " · " + Formats.signedPercent(it) } ?: ""),
                    style = VogueType.text(12.sp), color = tone(c.profit, false, p))
            }
        }
    }

    /** Views of one logo slot and the coin they currently show. */
    private class LogoSlot(val image: ImageView, val fallback: TextView) { var coin: String? = null }

    @Composable
    private fun Logo(c: AnalyticsCoin, p: AuroraTheme.Palette) {
        AndroidView(
            modifier = Modifier.size(36.dp).clip(CircleShape).background(Color(p.raised)),
            factory = { context ->
                FrameLayout(context).apply {
                    val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                    val fallback = TextView(context).apply { gravity = Gravity.CENTER; textSize = 15f }
                    addView(image, FrameLayout.LayoutParams(-1, -1))
                    addView(fallback, FrameLayout.LayoutParams(-1, -1))
                    tag = LogoSlot(image, fallback)
                }
            },
            update = { frame ->
                val slot = frame.tag as LogoSlot
                slot.fallback.setTextColor(p.accent)
                if (slot.coin != c.id) {
                    slot.coin = c.id
                    actions.bindLogo(slot.image, slot.fallback, c.id, c.glyph)
                }
            },
        )
    }

    // ------------------------------------------------------------------ building blocks

    @Composable
    private fun Segmented(options: List<String>, current: Int, p: AuroraTheme.Palette, onSelect: (Int) -> Unit) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(12.dp)).background(Color(p.raised))) {
            val cell = maxWidth / options.size
            val x by animateDpAsState(cell * current, spring(dampingRatio = .85f, stiffness = 600f), label = "segment")
            Box(Modifier.offset(x = x).width(cell).fillMaxHeight().padding(3.dp).clip(RoundedCornerShape(10.dp)).background(Color(p.accent)))
            Row(Modifier.fillMaxWidth().fillMaxHeight()) {
                options.forEachIndexed { i, source ->
                    val label = I18n.tr(source)!!
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clickable { onSelect(i) }
                            .semantics { selected = i == current; contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, style = VogueType.text(12.sp, if (i == current) FontWeight.SemiBold else FontWeight.Medium),
                            color = Color(if (i == current) p.primaryText else p.muted), maxLines = 1)
                    }
                }
            }
        }
    }

    @Composable
    private fun Section(title: String, p: AuroraTheme.Palette) {
        Text(I18n.tr(title)!!, style = VogueType.figure(26.sp, FontWeight.SemiBold), color = Color(p.text),
            modifier = Modifier.padding(top = 28.dp, bottom = 8.dp))
    }

    @Composable
    private fun Overline(text: String, p: AuroraTheme.Palette) =
        Text(I18n.tr(text)!!.uppercase(), style = VogueType.overline(), color = Color(p.muted))

    @Composable
    private fun Rule(p: AuroraTheme.Palette) = Box(Modifier.fillMaxWidth().height(0.75.dp).background(Color(p.border)))

    @Composable
    private fun VRule(p: AuroraTheme.Palette) = Box(Modifier.padding(horizontal = 10.dp).width(0.75.dp).height(38.dp).background(Color(p.border)))

    @Composable
    private fun Figure(label: String, value: String, p: AuroraTheme.Palette, modifier: Modifier,
                       valueColor: Color = Color(p.text), hint: String? = null) {
        Column(modifier) {
            Overline(label, p)
            Text(value, style = VogueType.text(17.sp, FontWeight.SemiBold), color = valueColor, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            if (hint != null) Text(I18n.tr(hint)!!, style = VogueType.text(11.sp), color = Color(p.muted))
        }
    }

    private fun tone(value: Double?, hidden: Boolean, p: AuroraTheme.Palette): Color =
        Color(if (value == null || hidden) p.muted else if (value < 0) p.negativeText else p.positiveText)

    private fun hide(s: AnalyticsState, text: String) = if (s.hidden) "••••" else text

    /** Grows a value from 0 the first time it is shown, then follows later changes smoothly. */
    @Composable
    private fun appear(target: Float, index: Int): Float {
        val anim = remember { Animatable(0f) }
        LaunchedEffect(target) {
            anim.animateTo(target, tween(340, delayMillis = if (anim.value == 0f) index * 25 else 0, easing = FastOutSlowInEasing))
        }
        return anim.value
    }
}
