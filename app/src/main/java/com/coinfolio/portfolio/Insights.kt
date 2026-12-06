package com.coinfolio.portfolio

import com.coinfolio.portfolio.domain.*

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

    private fun t(ru: String, en: String) = I18n.t(ru, en)

    /** Prose percentages: whole numbers from 10%, one decimal below ("70%", "2,5%" / "2.5%"). */
    private fun pct(v: Double): String {
        val a = abs(v)
        val s = String.format(java.util.Locale.ROOT, if (a >= 9.95) "%.0f" else "%.1f", a)
        return s.removeSuffix(".0").replace('.', if (Formats.english) '.' else ',') + "%"
    }
    private fun spct(v: Double) = (if (pct(v) == "0%") "" else if (v < 0) "\u2212" else "+") + pct(v)

    @JvmStatic fun analyze(f: Facts): Report {
        val valued = f.coins.filter { (it.value ?: 0.0) > 0 }
        val total = valued.sumOf { it.value!! }
        if (total <= 0) {
            val noQuotes = Paragraph(t("Нет оценки", "No valuation"),
                t("Для анализа нужны котировки всех монет. Обновите цены и попробуйте снова.",
                    "The analysis needs quotes for every coin. Refresh prices and try again."))
            return Report(0, t("нет данных", "no data"), true, listOf(noQuotes))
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
        val level = when {
            s < 30 -> t("консервативный", "conservative")
            s < 60 -> t("умеренный", "moderate")
            else -> t("агрессивный", "aggressive")
        }
        val balanced = topShare <= limit && alt <= 50 && meme <= 10

        val out = mutableListOf<Paragraph>()
        val reasons = buildList {
            if (topShare > limit) {
                add(t("одна монета — ${pct(topShare)} портфеля", "one coin is ${pct(topShare)} of the portfolio"))
            }
            if (alt > 50) add(t("альткоины — ${pct(alt)}", "altcoins ${pct(alt)}"))
            if (meme > 5) add(t("мемкоины — ${pct(meme)}", "memecoins ${pct(meme)}"))
            if (annual != null && annual > 70) add(t("сильные колебания", "strong swings"))
            if (stable > 20) {
                add(t("стейблкоины смягчают риск (${pct(stable)})", "stablecoins soften the risk (${pct(stable)})"))
            }
        }
        out += Paragraph(t("Что влияет на риск", "What drives the risk"),
            if (reasons.isEmpty()) t("Заметных перекосов нет.", "No notable imbalances.")
            else reasons.joinToString(", ").replaceFirstChar { it.uppercase() } + ".",
            if (s >= 60) -1 else if (s < 30) 1 else 0)
        out += Paragraph(t("Структура", "Structure"),
            t("BTC и ETH — ${pct(major)}, альткоины — ${pct(alt)}, " +
                "стейблкоины — ${pct(stable)}, мемкоины — ${pct(meme)}. " +
                "Заметных позиций (от 1%): $meaningful.",
              "BTC and ETH ${pct(major)}, altcoins ${pct(alt)}, stablecoins ${pct(stable)}, memecoins ${pct(meme)}. " +
                "Notable positions (1% or more): $meaningful."))
        out += Paragraph(t("Концентрация", "Concentration"),
            t("Крупнейшая позиция — ${top.symbol} (${pct(topShare)}), три крупнейшие — ${pct(top3)}.",
              "Largest position: ${top.symbol} (${pct(topShare)}); the top three: ${pct(top3)}.") +
                if (topShare > 50) {
                    t(" Одна монета определяет большую часть результата.", " One coin drives most of the result.")
                } else "",
            if (topShare > limit) -1 else 0)
        if (f.profit != null && f.invested > 0) {
            val roi = 100 * f.profit / f.invested
            val now = f.value?.let { Formats.money(it) } ?: "—"
            var text = t("Вложено ${Formats.money(f.invested)}, сейчас $now: " +
                    "${Formats.signedMoney(f.profit)} (${Formats.signedPercent(roi)}) — доходность ваших денег.",
                "Invested ${Formats.money(f.invested)}, now $now: " +
                    "${Formats.signedMoney(f.profit)} (${Formats.signedPercent(roi)}) — the return on your money.")
            f.portfolioReturn?.let { twr ->
                text += t(" Доходность самого портфеля без учёта докупок — ${Formats.signedPercent(twr)}.",
                    " The portfolio itself, excluding top-ups, returned ${Formats.signedPercent(twr)}.")
                text += when {
                    roi > twr + 5 -> t(" Докупки на просадках помогли: ваши деньги заработали больше, чем сами монеты.",
                        " Buying the dips helped: your money earned more than the coins themselves.")
                    twr > roi + 5 -> t(
                        " Монеты отработали лучше вложений: крупные покупки пришлись на более высокие цены.",
                        " The coins did better than your money: larger purchases came at higher prices.")
                    else -> ""
                }
            }
            out += Paragraph(t("Результат", "Result"), text, if (f.profit < 0) -1 else 1)
        }
        val withProfit = f.coins.filter { it.profit != null }
        if (withProfit.size >= 2) {
            val worst = withProfit.minBy { it.profit!! }; val best = withProfit.maxBy { it.profit!! }
            val totalLoss = withProfit.filter { it.profit!! < 0 }.sumOf { it.profit!! }
            var text = t("Больше всего принесла ${best.symbol} (${Formats.signedMoney(best.profit!!)}), " +
                    "больше всего потеряла ${worst.symbol} (${Formats.signedMoney(worst.profit!!)}).",
                "${best.symbol} earned the most (${Formats.signedMoney(best.profit!!)}), " +
                    "${worst.symbol} lost the most (${Formats.signedMoney(worst.profit!!)}).")
            if (totalLoss < 0 && worst.profit!! / totalLoss > .5) {
                text += t(" На ${worst.symbol} приходится больше половины всех убытков.",
                    " ${worst.symbol} accounts for more than half of all losses.")
            }
            out += Paragraph(t("Главные факторы", "Main drivers"), text)
        }
        if (std != null) {
            out += Paragraph(t("Колебания", "Volatility"),
                t("Обычное дневное движение портфеля — около ±${pct(std)}",
                    "A typical daily move of the portfolio is about ±${pct(std)}") +
                    (f.maxDrawdown?.let {
                        t(", самая глубокая просадка — \u2212${pct(it)}", ", the deepest drawdown \u2212${pct(it)}")
                    } ?: "") + ".",
                if ((annual ?: 0.0) > 70) -1 else 0)
        }
        val balanceTitle = if (balanced) t("Портфель сбалансирован", "The portfolio is balanced")
            else t("Портфель не сбалансирован", "The portfolio is not balanced")
        out += Paragraph(balanceTitle,
            if (balanced) t("Нет доминирующей монеты, доля рискованных активов умеренная.",
                "No coin dominates, and the share of risky assets is moderate.")
            else t("Перекос: ", "Imbalance: ") + buildList {
                if (topShare > limit) {
                    add(t("крупнейшая позиция больше ${pct(limit)}", "the largest position is above ${pct(limit)}"))
                }
                if (alt > 50) add(t("альткоины больше половины", "altcoins are more than half"))
                if (meme > 10) add(t("мемкоины больше 10%", "memecoins are above 10%"))
            }.joinToString(", ") + ".",
            if (balanced) 1 else -1)
        out += Paragraph("", t("Это описание структуры и рисков портфеля, а не инвестиционная рекомендация.",
            "This describes the portfolio's structure and risks; it is not investment advice."))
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
    @JvmStatic fun todayStory(today: Today): String {
        val up = today.movers.filter { it.changeToday!! > 0 }.map { it.symbol }
        val down = today.movers.filter { it.changeToday!! < 0 }.map { it.symbol }
        fun names(list: List<String>) = if (list.size == 1) list[0] else list.take(2).joinToString(t(" и ", " and "))
        val rising = today.change >= 0
        val main = if (rising) up else down
        val against = if (rising) down else up
        if (main.isEmpty()) return t("Цены почти не изменились.", "Prices barely moved.")
        var text = if (I18n.english) {
            (if (rising) "The portfolio rose" else "The portfolio fell") + ", driven mostly by " + names(main) + "."
        } else {
            (if (rising) "Портфель вырос" else "Портфель снизился") + ": сильнее всего " +  // ru-only
                (if (main.size == 1) "повлияла " else "повлияли ") + names(main) + "."  // ru-only
        }
        if (against.isNotEmpty()) text += t(" В другую сторону — ", " Moving the other way: ") + names(against) + "."
        return text
    }

    /** One line for the home card and the notification. */
    @JvmStatic fun todayLine(today: Today): String {
        val lead = today.movers.firstOrNull()
        val percent = today.percent?.let { " (${spct(it)})" } ?: ""
        val most = lead?.let {
            val move = it.changeTodayPercent?.let { p -> spct(p) } ?: ""
            (t(" · больше всего ", " · most: ") + "${it.symbol} $move").trimEnd()
        } ?: ""
        return t("Портфель ", "Portfolio ") + Formats.signedMoney(today.change) + percent + most
    }
}
