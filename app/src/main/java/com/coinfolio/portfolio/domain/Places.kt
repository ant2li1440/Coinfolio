package com.coinfolio.portfolio.domain

/**
 * A place a part of the portfolio's value is held at: the portfolio's own records ([exchange] is null) or an exchange
 * counted in the portfolio ([exchange] is its id). [value] is in USD; [share] is its part of the whole, in percent.
 */
data class Place(@JvmField val exchange: String?, @JvmField val value: Double, @JvmField val share: Double)

/** «Где лежит»: the portfolio's value by where it is held. */
object Places {
    /**
     * The places of [assets], the largest first: what the portfolio records, at the coins' quotes, and what each
     * exchange holds and prices, at its own prices. Together they are the portfolio's value as the home page shows it
     * ([AssetList.value]). A place worth nothing is left out, and so is what an exchange holds without a price, as
     * in that value.
     *
     * What the records took from an exchange's history lies on that exchange: it is the exchange's, at the value the
     * records give it ([AssetLine.worth]), and the records' place is what they hold besides.
     *
     * None while the value is not known (a coin recorded has no quote), and none when no exchange holds anything
     * with a price: all is in one place, and there is nothing to tell apart.
     */
    @JvmStatic fun of(assets: AssetList): List<Place> {
        val total = assets.value?.takeIf { it > 0 }
        val exchanges = held(assets).filterValues { it > 0 }
        if (total == null || exchanges.isEmpty()) return emptyList()
        // The records first: of two places worth the same, they are the portfolio's own.
        val values = listOf<Pair<String?, Double>>(null to recorded(assets)) + exchanges.toList()
        return values.filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { (exchange, value) -> Place(exchange, value, PERCENT * value / total) }
    }

    /** What each exchange holds in [assets] is worth in their value, in the order the exchanges are met. */
    private fun held(assets: AssetList): Map<String, Double> {
        val held = LinkedHashMap<String, Double>()
        for (line in assets.lines) {
            for (balance in line.held) {
                held[balance.exchange] = (held[balance.exchange] ?: 0.0) + (line.worth(balance) ?: 0.0)
            }
        }
        return held
    }

    /**
     * What the records of [assets] are worth besides what lies on the exchanges: coin by coin, so that a coin that
     * is all on its exchange leaves exactly nothing.
     */
    private fun recorded(assets: AssetList): Double = assets.lines.sumOf { it.besideValue }

    private const val PERCENT = 100.0
}
