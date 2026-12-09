package com.coinfolio.portfolio

/**
 * What a history chart shows. The name of each is what the chart chosen for the portfolio and for a coin is saved
 * as (chartPortfolio, chartCoin), so the names stay as they are.
 */
internal enum class ChartType {
    /** Market value with the invested amount as a step line; the gap is profit or loss. */
    VALUE,

    /** Total profit in USD around zero. */
    PROFIT,

    /** Return on invested money and the time-weighted return of the period, in percent. */
    RETURN,

    /** Coin price, the break-even price and purchase markers. */
    PRICE,
}
