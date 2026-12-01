package com.coinfolio.portfolio

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import kotlin.math.abs

/**
 * One number style for the whole app: `$12 835,50`, `−$838,53`, `+12,5%`.
 * With [rounded] on, amounts from $10 drop their cents and percents from 10% their decimals.
 */
object Formats {
    /** User setting "Округлять суммы"; read on the main thread when formatting. */
    @JvmStatic
    @Volatile
    var rounded: Boolean = false

    const val MINUS = '−'
    private const val GROUP = ' ' // narrow no-break space: never wraps inside a number

    private fun pattern(decimals: Int): DecimalFormat {
        val symbols = DecimalFormatSymbols().apply {
            groupingSeparator = GROUP
            decimalSeparator = ','
            minusSign = '-'
        }
        val fraction = if (decimals > 0) "." + "0".repeat(decimals) else ""
        return DecimalFormat("#,##0$fraction", symbols).apply { isGroupingUsed = true }
    }

    private fun digits(value: Double, decimals: Int): String = pattern(decimals).format(abs(value))

    private fun moneyDecimals(value: Double): Int = when {
        value != 0.0 && abs(value) < 0.01 -> 8
        rounded && abs(value) >= 10 -> 0
        else -> 2
    }

    @JvmStatic
    fun money(value: Double): String {
        if (!value.isFinite()) return "—"
        val text = "$" + digits(value, moneyDecimals(value))
        return if (value < 0 && text.any { it in '1'..'9' }) "$MINUS$text" else text
    }

    @JvmStatic
    fun signedMoney(value: Double): String {
        if (!value.isFinite()) return "—"
        val text = money(abs(value))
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
        val text = digits(value, percentDecimals(value)) + "%"
        return if (value < 0 && text.any { it in '1'..'9' }) "$MINUS$text" else text
    }

    @JvmStatic
    fun signedPercent(value: Double): String {
        if (!value.isFinite()) return "—"
        val text = digits(value, percentDecimals(value)) + "%"
        val visible = text.any { it in '1'..'9' }
        return when {
            value > 0 && visible -> "+$text"
            value < 0 && visible -> "$MINUS$text"
            else -> text
        }
    }

    /** Coin prices keep their precision; rounding only drops cents from $1 000. */
    @JvmStatic
    fun price(value: Double): String {
        if (!value.isFinite() || value <= 0) return "—"
        val decimals = when {
            value >= 1000 && rounded -> 0
            value >= 1 -> 2
            else -> 4
        }
        return "$" + digits(value, decimals)
    }

    /** Coin quantities keep every significant digit (up to 12 decimals), with a comma. */
    @JvmStatic
    fun quantity(value: Double): String {
        if (!value.isFinite()) return "—"
        if (value != 0.0 && abs(value) < 1e-12)
            return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString().replace('.', ',')
        val symbols = DecimalFormatSymbols().apply { groupingSeparator = GROUP; decimalSeparator = ','; minusSign = MINUS }
        return DecimalFormat("#,##0.############", symbols).apply { isGroupingUsed = true }.format(value)
    }

    /** Short axis-style amount: `$12,8K`, `$1,2M`. */
    @JvmStatic
    fun compact(value: Double): String {
        if (!value.isFinite()) return "—"
        val a = abs(value)
        val body = when {
            a >= 1e9 -> digits(a / 1e9, 1) + "B"
            a >= 1e6 -> digits(a / 1e6, 1) + "M"
            a >= 1e5 -> digits(a / 1e3, 0) + "K"
            a >= 1e3 -> digits(a / 1e3, 1) + "K"
            else -> digits(a, 0)
        }
        return (if (value < 0) "$MINUS$" else "$") + body
    }
}
