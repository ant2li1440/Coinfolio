package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.BybitClient
import com.coinfolio.portfolio.data.EarnReading
import com.coinfolio.portfolio.data.Exchanges
import java.time.ZoneId

/** What an exchange's page says when its earn products could not be read. */
object EarnNotes {
    /** The products by the names the exchanges give them, the same in every language. */
    private val PRODUCTS = mapOf(
        Exchanges.BINANCE to mapOf(
            "flexible" to "Simple Earn Flexible", "locked" to "Simple Earn Locked", "onchain" to "On-chain Yields",
            "eth" to "ETH Staking", "sol" to "SOL Staking", "soft" to "Soft Staking",
        ),
        Exchanges.OKX to mapOf(
            "savings" to "Simple Earn", "onchain" to "On-chain Earn", "eth" to "ETH Staking", "sol" to "SOL Staking",
        ),
        Exchanges.BYBIT to mapOf(
            "FlexibleSaving" to "Flexible Savings", "OnChain" to "On-chain Earn", "FixedTerm" to "Fixed Term",
        ),
        Exchanges.KRAKEN to mapOf("earn" to "Kraken Earn"),
    )

    /** The name of the product [source] of [exchange]. */
    @JvmStatic
    fun product(exchange: String, source: String): String = PRODUCTS[exchange]?.get(source) ?: "Earn"

    /**
     * That the key of [exchange] may not see them, that the amounts shown are of an earlier reading, or that they are
     * not in the total at all; null when each of [readings] is of now. A product whose coins are in the ordinary
     * balances is not told of: the total is whole without it.
     */
    @JvmStatic
    fun said(context: Context, exchange: String, readings: List<EarnReading>): String? {
        val failed = readings.filter { it.failure != null && it.adds }
        val bybit = exchange == Exchanges.BYBIT
        val (denied, silent) = failed.partition { bybit && it.failure == BybitClient.NO_PERMISSION }
        val kept = failed.filter { it.positions.isNotEmpty() }
        val lost = silent.filter { it.at == 0L }
        fun names(of: List<EarnReading>) = of.joinToString(", ") { product(exchange, it.source) }
        val codes = lost.mapNotNull { it.failure?.ifEmpty { null } }.distinct()
        val lines = listOfNotNull(
            if (denied.isEmpty()) null else Texts.get(context, R.string.earn_needs_permission),
            kept.minOfOrNull { it.at }?.let { at ->
                val day = Texts.date(context, R.string.date_day_time, at, ZoneId.systemDefault())
                Texts.get(context, R.string.earn_kept, names(kept), day)
            },
            if (lost.isEmpty()) null else notRead(context, names(lost), codes),
        )
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    /**
     * As [said], for the page of the positions themselves: it misses those of a product that could not be read whether
     * or not the total does.
     */
    @JvmStatic
    fun saidOfPositions(context: Context, exchange: String, readings: List<EarnReading>): String? {
        val (adding, telling) = readings.partition { it.adds }
        val failed = telling.filter { it.failure != null }.joinToString(", ") { product(exchange, it.source) }
        val lines = listOfNotNull(
            said(context, exchange, adding),
            if (failed.isEmpty()) null else Texts.get(context, R.string.staking_not_read, failed),
        )
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    private fun notRead(context: Context, names: String, codes: List<String>): String =
        if (codes.isEmpty()) Texts.get(context, R.string.earn_not_read, names)
        else Texts.get(context, R.string.earn_not_read_code, names, codes.joinToString(", "))
}
