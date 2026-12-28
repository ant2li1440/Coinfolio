package com.coinfolio.portfolio

import android.content.Context
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * "Анализ портфеля": every number is computed here from the ledger and quotes; templates
 * only turn them into sentences. Describes structure and risk, never gives buy/sell advice.
 */
object Insights {
    data class Coin(
        val id: String, val symbol: String, val value: Double?, val invested: Double, val profit: Double?,
        /** USD change since yesterday's close, and the coin's price change in percent. */
        val changeToday: Double? = null, val changeTodayPercent: Double? = null,
    )

    data class Facts(
        val coins: List<Coin>, val value: Double?, val invested: Double, val profit: Double?,
        /** Time-weighted return since the first purchase, percent. */
        val portfolioReturn: Double? = null,
        /** Recent daily portfolio returns, percent (time-weighted, top-ups excluded). */
        val dailyReturns: List<Double> = emptyList(),
        /** Largest fall from a peak of the time-weighted index, percent (positive number). */
        val maxDrawdown: Double? = null,
    )

    data class Paragraph(val title: String, val text: String, val tone: Int = 0)
    data class Report(val score: Int, val level: String, val balanced: Boolean, val paragraphs: List<Paragraph>)

    private val STABLE = setOf(
        "tether", "usd-coin", "dai", "first-digital-usd", "true-usd", "paypal-usd", "ethena-usde",
    )
    private val MEME = setOf(
        "dogecoin", "shiba-inu", "pepe", "bonk", "dogwifcoin", "floki", "official-trump", "notcoin",
    )
    private val MAJOR = setOf("bitcoin", "ethereum", "wrapped-bitcoin")

    /** The app's text [id] in the language it shows ([Texts]), with [args] in its places. */
    private fun Context.text(id: Int, vararg args: Any): String = Texts.get(this, id, *args)

    /** Prose percentages: whole numbers from 10%, one decimal below ("70%", "2,5%" / "2.5%"). */
    private fun pct(v: Double): String {
        val a = abs(v)
        val s = String.format(java.util.Locale.ROOT, if (a >= 9.95) "%.0f" else "%.1f", a)
        val style = Formats.numbers
        return style.placed(style.percent(s.removeSuffix(".0").replace('.', style.decimal)))
    }
    private fun spct(v: Double) = (if (pct(v) == "0%") "" else if (v < 0) "\u2212" else "+") + pct(v)

    @JvmStatic fun analyze(c: Context, f: Facts): Report {
        val valued = f.coins.filter { (it.value ?: 0.0) > 0 }
        val total = valued.sumOf { it.value!! }
        if (total <= 0) {
            val noQuotes = Paragraph(c.text(R.string.no_valuation), c.text(R.string.analysis_needs_quotes))
            return Report(0, c.text(R.string.risk_no_data), true, listOf(noQuotes))
        }
        fun share(ids: Set<String>) = 100 * valued.filter { it.id in ids }.sumOf { it.value!! } / total
        val major = share(MAJOR); val stable = share(STABLE); val meme = share(MEME)
        val alt = max(0.0, 100 - major - stable - meme)
        val ranked = valued.sortedByDescending { it.value }
        val top = ranked.first(); val topShare = 100 * top.value!! / total
        val top3 = 100 * ranked.take(3).sumOf { it.value!! } / total
        val meaningful = valued.count { 100 * it.value!! / total >= 1 }
        val daily = f.dailyReturns.takeLast(90)
        val std = if (daily.size >= 10) {
            val m = daily.average()
            sqrt(daily.sumOf { (it - m) * (it - m) } / (daily.size - 1))
        } else null
        val annual = std?.let { it * sqrt(365.0) }

        var score = 0.0
        // A large bitcoin or ether position is less fragile than the same share in one altcoin.
        val topMajor = top.id in MAJOR
        val limit = if (topMajor) 60.0 else 40.0
        score += if (topMajor) when { topShare > 80 -> 20.0; topShare > 60 -> 10.0; else -> 0.0 }
                 else when { topShare > 60 -> 30.0; topShare > 40 -> 20.0; topShare > 25 -> 10.0; else -> 0.0 }
        score += minOf(40.0, alt * 0.4) + minOf(20.0, meme * 0.6)
        score += when {
            annual == null -> 0.0
            annual > 100 -> 20.0
            annual > 70 -> 12.0
            annual > 40 -> 6.0
            else -> 0.0
        }
        score -= stable * 0.3
        if (meaningful <= 2) score += 5
        val s = score.coerceIn(0.0, 100.0).roundToInt()
        val level = c.text(
            when {
                s < 30 -> R.string.conservative
                s < 60 -> R.string.moderate
                else -> R.string.aggressive
            },
        )
        val balanced = topShare <= limit && alt <= 50 && meme <= 10

        val out = mutableListOf<Paragraph>()
        val reasons = buildList {
            if (topShare > limit) add(c.text(R.string.reason_one_coin, pct(topShare)))
            if (alt > 50) add(c.text(R.string.reason_altcoins, pct(alt)))
            if (meme > 5) add(c.text(R.string.reason_memecoins, pct(meme)))
            if (annual != null && annual > 70) add(c.text(R.string.reason_swings))
            if (stable > 20) add(c.text(R.string.reason_stablecoins, pct(stable)))
        }
        out += Paragraph(c.text(R.string.what_drives_risk),
            if (reasons.isEmpty()) c.text(R.string.no_imbalances)
            else Texts.sentence(reasons.listed().replaceFirstChar { it.uppercase(Texts.locale()) }),
            if (s >= 60) -1 else if (s < 30) 1 else 0)
        out += Paragraph(c.text(R.string.structure),
            c.text(R.string.structure_text, pct(major), pct(alt), pct(stable), pct(meme), meaningful))
        out += Paragraph(c.text(R.string.concentration),
            c.text(R.string.concentration_text, top.symbol, pct(topShare), pct(top3)) +
                if (topShare > 50) c.text(R.string.one_coin_drives_result) else "",
            if (topShare > limit) -1 else 0)
        if (f.profit != null && f.invested > 0) {
            val roi = 100 * f.profit / f.invested
            val now = f.value?.let { Formats.money(it) } ?: "—"
            var text = c.text(R.string.money_return_text, Formats.money(f.invested), now,
                Formats.signedMoney(f.profit), Formats.signedPercent(roi))
            f.portfolioReturn?.let { twr ->
                text += c.text(R.string.portfolio_return_text, Formats.signedPercent(twr))
                text += when {
                    roi > twr + 5 -> c.text(R.string.dips_helped)
                    twr > roi + 5 -> c.text(R.string.coins_did_better)
                    else -> ""
                }
            }
            out += Paragraph(c.text(R.string.result), text, if (f.profit < 0) -1 else 1)
        }
        val withProfit = f.coins.filter { it.profit != null }
        if (withProfit.size >= 2) {
            val worst = withProfit.minBy { it.profit!! }; val best = withProfit.maxBy { it.profit!! }
            val totalLoss = withProfit.filter { it.profit!! < 0 }.sumOf { it.profit!! }
            var text = c.text(R.string.main_drivers_text, best.symbol, Formats.signedMoney(best.profit!!),
                worst.symbol, Formats.signedMoney(worst.profit!!))
            if (totalLoss < 0 && worst.profit!! / totalLoss > .5) text += c.text(R.string.half_of_losses, worst.symbol)
            out += Paragraph(c.text(R.string.main_drivers), text)
        }
        if (std != null) {
            out += Paragraph(c.text(R.string.volatility),
                Texts.sentence(c.text(R.string.typical_daily_move, pct(std)) +
                    (f.maxDrawdown?.let { c.text(R.string.deepest_drawdown, pct(it)) } ?: "")),
                if ((annual ?: 0.0) > 70) -1 else 0)
        }
        val balanceTitle = c.text(if (balanced) R.string.portfolio_balanced else R.string.portfolio_not_balanced)
        out += Paragraph(balanceTitle,
            if (balanced) c.text(R.string.balanced_text)
            else c.text(R.string.imbalance, buildList {
                if (topShare > limit) add(c.text(R.string.largest_position_above, pct(limit)))
                if (alt > 50) add(c.text(R.string.altcoins_over_half))
                if (meme > 10) add(c.text(R.string.memecoins_over_10))
            }.listed()),
            if (balanced) 1 else -1)
        out += Paragraph("", c.text(R.string.not_investment_advice))
        return Report(s, level, balanced, out)
    }

    /** Daily returns (percent) and the deepest drawdown (positive percent) of a growth index. */
    @JvmStatic fun returnsOf(growth: List<Double>): Pair<List<Double>, Double?> {
        val clean = growth.filter { it > 0 && it.isFinite() }
        if (clean.size < 2) return emptyList<Double>() to null
        val returns = clean.zipWithNext { a, b -> 100 * (b / a - 1) }
        var peak = clean.first(); var deepest = 0.0
        for (g in clean) { peak = max(peak, g); deepest = max(deepest, 100 * (1 - g / peak)) }
        return returns to deepest
    }

    data class Today(val change: Double, val percent: Double?, val movers: List<Coin>)

    /** Today's change of the portfolio (coins with yesterday's close) and the coins that moved it most. */
    @JvmStatic fun today(coins: List<Coin>): Today? {
        val moved = coins.filter { it.changeToday != null && it.value != null }
        if (moved.isEmpty()) return null
        val change = moved.sumOf { it.changeToday!! }
        val before = moved.sumOf { it.value!! - it.changeToday!! }
        return Today(change, if (before > 0) 100 * change / before else null,
            moved.sortedByDescending { abs(it.changeToday!!) })
    }

    /** A short narrative of what moved the portfolio, without repeating the figures. */
    @JvmStatic fun todayStory(c: Context, today: Today): String {
        val up = today.movers.filter { it.changeToday!! > 0 }.map { it.symbol }
        val down = today.movers.filter { it.changeToday!! < 0 }.map { it.symbol }
        fun names(list: List<String>) = list.take(2).joinToString(c.text(R.string.names_and))
        val rising = today.change >= 0
        val main = if (rising) up else down
        val against = if (rising) down else up
        if (main.isEmpty()) return c.text(R.string.prices_barely_moved)
        // The verb agrees with how many coins are named: «повлияла BTC», «повлияли BTC и ETH».
        val drove = if (rising) R.plurals.portfolio_rose_driven_by else R.plurals.portfolio_fell_driven_by
        var text = Texts.plural(c, drove, minOf(main.size, 2), names(main))
        if (against.isNotEmpty()) text += c.text(R.string.moving_other_way, names(against))
        return text
    }

    /** One line for the home card and the notification. */
    @JvmStatic fun todayLine(c: Context, today: Today): String {
        val lead = today.movers.firstOrNull()
        val percent = today.percent?.let { " (${spct(it)})" } ?: ""
        val most = lead?.let {
            val move = it.changeTodayPercent?.let { p -> spct(p) } ?: ""
            c.text(R.string.moved_most, "${it.symbol} $move".trimEnd())
        } ?: ""
        return c.text(R.string.portfolio_change, Formats.signedMoney(today.change) + percent + most)
    }
}
