package com.coinfolio.portfolio

import com.coinfolio.portfolio.ui.kit.KitFieldState
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** The numbers of the swap form as its fields show them. */
object SwapPrice {
    /** The significant digits of a price filled in, as 18.7023 or 0.00667891. */
    private const val PRICE_DIGITS = 6

    /** The decimal places of the coins the form works out: a satoshi's. */
    private const val COIN_PLACES = 8

    /** The decimal places of a deal's value: cents. */
    private const val VALUE_PLACES = 2

    /** The number typed in [field]; NaN when it is none. */
    @JvmStatic
    fun number(field: KitFieldState): Double = try {
        FormParts.number(field)
    } catch (ignored: IllegalArgumentException) {
        Double.NaN
    }

    /** [usd] as the price's field shows it: six significant digits, no trailing zeros, no exponent; "" for none. */
    @JvmStatic
    fun digits(usd: Double): String {
        if (!(usd > 0) || !usd.isFinite()) return ""
        return BigDecimal(usd).round(MathContext(PRICE_DIGITS)).stripTrailingZeros().toPlainString()
    }

    /** The coins a deal worth [value] gives at [price], as the field shows them; "" when either is missing. */
    @JvmStatic
    fun coins(value: Double, price: Double): String {
        val coins = value / price
        if (!(value >= 0) || !(price > 0) || !coins.isFinite()) return ""
        return BigDecimal(coins).setScale(COIN_PLACES, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }

    /** [usd] as the value's field shows it: in cents; "" for none. */
    fun cents(usd: Double): String =
        if (usd.isFinite()) BigDecimal(usd).setScale(VALUE_PLACES, RoundingMode.HALF_UP).toPlainString() else ""

    /** All of [quantity] coins, to the last digit kept of them, with no exponent: what «Макс» gives. */
    fun all(quantity: Double): String = BigDecimal(quantity.toString()).stripTrailingZeros().toPlainString()
}
