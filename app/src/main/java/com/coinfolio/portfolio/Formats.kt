package com.coinfolio.portfolio

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * One number style for the whole app: `$12 835,50`, `−$838,53`, `+12,5%`.
 * With [rounded] on, amounts from $10 drop their cents and percents from 10% their decimals.
 */
object Formats {
    /** Display currency: USD, BTC, ETH or a deal currency (DisplayCurrencies). Amounts are stored in USD. */
    @JvmStatic
    @Volatile
    var currency: String = "USD"

    /** Units of a currency per one USD (EUR, ILS, BTC, ETH, …); USD is 1. */
    @JvmStatic
    @Volatile
    var rates: Map<String, Double> = emptyMap()

    /** The rate in use, or null when the chosen currency has no rate yet (amounts stay in USD). */
    @JvmStatic fun rate(): Double? = if (currency == "USD") 1.0 else rates[currency]

    /** Converts an amount in [code] to USD; null without a rate. */
    @JvmStatic fun toUsd(amount: Double, code: String): Double? =
        if (code == "USD") amount else rates[code]?.takeIf { it > 0 }?.let { amount / it }

    private fun active(): String = if (rate() == null) "USD" else currency

    /**
     * Whether [code] is a coin amounts can be shown in (BTC, ETH) and not money: a coin is worth thousands of
     * dollars, so its amounts take more decimals than money's two and are never counted in thousands.
     */
    @JvmStatic fun coin(code: String): Boolean = code == "BTC" || code == "ETH"

    /** The sign of [code]: `$`, `€`, `₽`, `₿`, `Ξ`; any other currency is said by its code. */
    private fun signOf(code: String): String = when (code) {
        "USD" -> "$"
        "RUB" -> "₽"
        "EUR" -> "€"
        "BTC" -> "₿"
        "ETH" -> "Ξ"
        else -> code
    }

    /**
     * [body] with the sign of [code]: `$`, `€`, `₿`, `Ξ` before it; `₽` and the code of any other currency after it.
     */
    private fun wrap(code: String, body: String): String = when (code) {
        "USD", "EUR", "BTC", "ETH" -> signOf(code) + body
        else -> "$body ${signOf(code)}"
    }

    /** The sign of the currency amounts are shown in (USD while the chosen one has no rate yet), as [money] puts it. */
    @JvmStatic fun sign(): String = signOf(active())

    /** User setting "Округлять суммы"; read on the main thread when formatting. */
    @JvmStatic
    @Volatile
    var rounded: Boolean = false

    const val MINUS = '−'

    /** From this price in a coin (bitcoin, ether) [price]'s eight decimals still give four significant digits. */
    private const val COIN_FOUR_DIGITS = .0001

    /** How the app's language writes numbers: `$12,835.50` in English, `$12 835,50` in Russian. */
    @JvmStatic
    @Volatile
    var numbers: NumberStyle = Language.RU.numbers

    private fun digits(value: Double, decimals: Int): String {
        val fraction = if (decimals > 0) "." + "0".repeat(decimals) else ""
        return numbers.grouped(numbers.format("0$fraction", '-').format(abs(value)))
    }

    private fun moneyDecimals(value: Double): Int = when {
        value != 0.0 && abs(value) < 0.01 -> 8
        rounded && abs(value) >= 10 -> 0
        else -> 2
    }

    @JvmStatic
    fun money(value: Double): String {
        if (!value.isFinite()) return "—"
        val text = moneyText(value)
        return numbers.placed(if (value < 0 && text.any { it in '1'..'9' }) "$MINUS$text" else text)
    }

    /** The size of [value] in the currency shown, without its sign. */
    private fun moneyText(value: Double): String {
        val code = active()
        val shown = value * (rate() ?: 1.0)
        val decimals = if (coin(code)) (if (abs(shown) >= 1) 4 else 6) else moneyDecimals(shown)
        return wrap(code, digits(shown, decimals))
    }

    /**
     * An amount already in [code] (other assets, a purchase in its own currency), shown in that currency, a minus
     * before it below zero.
     */
    @JvmStatic
    fun moneyIn(value: Double, code: String): String {
        if (!value.isFinite()) return "—"
        val text = wrap(code, digits(value, if (coin(code)) 6 else moneyDecimals(value)))
        return numbers.placed(if (value < 0 && text.any { it in '1'..'9' }) "$MINUS$text" else text)
    }

    @JvmStatic
    fun signedMoney(value: Double): String {
        if (!value.isFinite()) return "—"
        return numbers.placed(signed(value, moneyText(value)))
    }

    /** [text], the size of [value], with its plus or minus; without one when it shows nothing but zeros. */
    private fun signed(value: Double, text: String): String {
        val visible = text.any { it in '1'..'9' }
        return when {
            value > 0 && visible -> "+$text"
            value < 0 && visible -> "$MINUS$text"
            else -> text
        }
    }

    private fun percentDecimals(value: Double): Int = when {
        value != 0.0 && abs(value) < 0.01 -> 4
        rounded && abs(value) >= 10 -> 0
        rounded -> 1
        else -> 2
    }

    @JvmStatic
    fun percent(value: Double): String {
        if (!value.isFinite()) return "—"
        val text = numbers.percent(digits(value, percentDecimals(value)))
        return numbers.placed(if (value < 0 && text.any { it in '1'..'9' }) "$MINUS$text" else text)
    }

    @JvmStatic
    fun signedPercent(value: Double): String {
        if (!value.isFinite()) return "—"
        return numbers.placed(signed(value, numbers.percent(digits(value, percentDecimals(value)))))
    }

    /** Coin prices keep their precision; rounding only drops cents from $1 000. */
    @JvmStatic
    fun price(value: Double): String =
        if (!value.isFinite() || value <= 0) "—" else numbers.placed(priceIn(value * (rate() ?: 1.0), active()))

    /** A coin's price [shown] in [code], as [price] shows it. */
    private fun priceIn(shown: Double, code: String): String {
        if (coin(code)) return wrap(code, digits(shown, 8))
        return wrap(code, digits(shown, if (shown >= 1000 && rounded) 0 else if (shown >= 1) 2 else 4))
    }

    /**
     * A coin's price as the asset screen shows it: [price] from one cent (from ₿0,0001 in a coin), four significant
     * digits below it (`$0,00001234`, `0,001111 ₽`), and a dash without a usable quote. In the display currency and
     * with its decimal mark, as every other amount.
     */
    @JvmStatic
    fun unitPrice(quote: Double?): String =
        if (quote == null || !quote.isFinite() || quote <= 0) "—" else unitPriceIn(quote * (rate() ?: 1.0), active())

    /**
     * A coin's price already in [code] (a purchase paid in that currency), as [unitPrice] shows it, whatever the
     * display currency.
     */
    @JvmStatic
    fun unitPriceIn(price: Double, code: String): String = when {
        !price.isFinite() || price <= 0 -> "—"
        price >= if (coin(code)) COIN_FOUR_DIGITS else .01 -> numbers.placed(priceIn(price, code))
        else -> numbers.placed(wrap(code, fourDigits(price)))
    }

    /** [value] to four significant digits with the decimal mark; in engineering notation past twelve characters. */
    private fun fourDigits(value: Double): String {
        val precise = java.math.BigDecimal.valueOf(value).round(java.math.MathContext(4)).stripTrailingZeros()
        val text = precise.toPlainString().takeIf { it.length <= 12 } ?: precise.toEngineeringString()
        return text.replace('.', numbers.decimal)
    }

    /** Coin quantities keep every significant digit (up to 12 decimals), with a comma. */
    @JvmStatic
    fun quantity(value: Double): String = if (value.isFinite()) numbers.placed(coins(value)) else "—"

    /** [quantity] with a plus before it above zero. */
    @JvmStatic
    fun signedQuantity(value: Double): String =
        if (value.isFinite()) numbers.placed((if (value > 0) "+" else "") + coins(value)) else "—"

    private fun coins(value: Double): String {
        if (value != 0.0 && abs(value) < 1e-12) {
            val precise = java.math.BigDecimal.valueOf(value).stripTrailingZeros()
            return precise.toPlainString().replace('.', numbers.decimal)
        }
        return numbers.grouped(numbers.format("0.############", MINUS).format(value))
    }

    /** One decimal, dropped when it is zero: 75 → "75", 12.8 → "12,8". */
    private fun short(value: Double): String = digits(value, 1).removeSuffix("${numbers.decimal}0")

    /** At most this many decimals in an axis mark. */
    private const val MARK_DECIMALS = 8

    /** How far from a whole number of its last decimal an axis' step may be, as a share of it. */
    private const val MARK_SLACK = 1e-6

    /** Thousands, millions and billions, as an axis mark counts in them when its step needs at most two decimals. */
    private val MARK_UNITS = listOf(1e9 to "B", 1e6 to "M", 1e3 to "K")
    private const val MARK_UNIT_DECIMALS = 2

    /** The decimals that show every multiple of [step] exactly: 0 for 25, 1 for 2.5, 2 for 0.25. */
    @JvmStatic
    fun markDecimals(step: Double): Int = (0..MARK_DECIMALS).firstOrNull { decimals ->
        val shifted = abs(step) * 10.0.pow(decimals)
        abs(shifted - shifted.roundToLong()) <= MARK_SLACK * shifted
    } ?: MARK_DECIMALS

    /** The mark [value] of an axis in percent, with the decimals the axis' [step] needs: `+5%`, `−2,5%`. */
    @JvmStatic
    fun percentMark(value: Double, step: Double): String =
        numbers.placed(signed(value, numbers.percent(digits(value, markDecimals(step)))))

    /**
     * The axis mark [raw] (USD) shortened as [compact] shortens an amount, with the decimals the axis' [step] (USD)
     * needs: marks a quarter of a thousand apart read `$1K`, `$1,25K`, `$1,5K`, not two of them `$1,2K`; marks $5
     * apart read `$1 005`, not `$1,005K`.
     */
    @JvmStatic
    fun compactMark(raw: Double, step: Double): String {
        if (!raw.isFinite()) return "—"
        val code = active()
        val rate = rate() ?: 1.0
        val value = raw * rate
        val a = abs(value)
        val (unit, suffix) = MARK_UNITS.takeIf { !coin(code) }?.firstOrNull { (unit, _) ->
            a >= unit && markDecimals(step * rate / unit) <= MARK_UNIT_DECIMALS
        } ?: (1.0 to "")
        val text = digits(a / unit, markDecimals(step * rate / unit))
        val mark = numbers.decimal
        val body = (if (mark in text) text.trimEnd('0').trimEnd(mark) else text) + suffix
        return numbers.placed((if (value < 0) "$MINUS" else "") + wrap(code, body))
    }

    /** How many of something there are, short: `92,6M`, `10B`, `950`; always with K, M and B, as [compact] is. */
    @JvmStatic
    fun compactCount(value: Double): String {
        val (unit, suffix) = MARK_UNITS.firstOrNull { (unit, _) -> value >= unit } ?: (1.0 to "")
        return short(value / unit) + suffix
    }

    /** Short axis-style amount: `$12,8K`, `$1,2M`. */
    @JvmStatic
    fun compact(raw: Double): String {
        if (!raw.isFinite()) return "—"
        val code = active()
        val value = raw * (rate() ?: 1.0)
        if (coin(code)) {
            val text = wrap(code, digits(value, if (abs(value) >= 1) 2 else 4))
            return numbers.placed(if (value < 0) "$MINUS$text" else text)
        }
        val a = abs(value)
        val body = when {
            a >= 1e9 -> short(a / 1e9) + "B"
            a >= 1e6 -> short(a / 1e6) + "M"
            a >= 1e5 -> digits(a / 1e3, 0) + "K"
            a >= 1e3 -> short(a / 1e3) + "K"
            else -> digits(a, 0)
        }
        return numbers.placed((if (value < 0) "$MINUS" else "") + wrap(code, body))
    }
}
