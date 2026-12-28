package com.coinfolio.portfolio.data

import org.json.JSONObject

/**
 * What Bybit's earn products hold, asked for by [client]: flexible savings, on-chain staking and fixed terms. Earn is
 * an account of its own at Bybit, so none of it is among the ordinary balances.
 */
internal class BybitEarn(private val client: BybitClient) {
    fun sources(): List<EarnSource> = listOf(
        EarnSource("FlexibleSaving") { positions("FlexibleSaving", EarnKind.FLEXIBLE) },
        EarnSource(ON_CHAIN) { positions(ON_CHAIN, EarnKind.STAKING) },
        EarnSource("FixedTerm") { list("/v5/earn/fixed-term/position").map(::fixed) },
    )

    /** The rows of [path]; none in an account Bybit does not offer the product to. */
    private fun list(path: String, query: String = ""): List<JSONObject> = client.offered(path, query).rows("list")

    private fun positions(category: String, kind: EarnKind): List<EarnPosition> {
        // Flexible savings go on being listed when everything was taken out of them.
        val rows = list("/v5/earn/position", "category=$category").filter { it.number("amount") > 0 }
        val products = rows.map { it.optString("coin") }.distinct().flatMap { products(category, it) }
            .associateBy { it.optString("productId") }
        return rows.map { row ->
            val asset = row.optString("coin")
            val product = products[row.optString("productId")]
            val waits = kind == EarnKind.STAKING && row.optString("status") == "Processing"
            EarnPosition(
                asset, row.number("amount"), if (waits) EarnKind.STARTING else kind,
                EarnTerms(
                    rate = percent(product?.optString("estimateApr").orEmpty()).asRate(),
                    // Coins in flexible savings come back at any time, whatever day the answer names.
                    until = if (kind == EarnKind.FLEXIBLE) null else row.time("settlementTime"),
                    renews = renews(row), receipt = product?.optString("swapCoin")?.ifEmpty { null },
                ),
                // Savings tell what is accrued and not yet paid, staking what it brought in all.
                reward(asset, maxOf(row.number("claimableYield"), row.number("totalPnl"))),
            )
        }
    }

    /**
     * The products of [category] for [coin], for their rates and the coins given for them. Savings are told without
     * their rate when it cannot be read; staking is not: whether another coin was given for the staked one decides if
     * it is counted, and by guessing it would be counted twice.
     */
    private fun products(category: String, coin: String): List<JSONObject> {
        val ask = { client.public("/v5/earn/product", "category=$category&coin=$coin").rows("list") }
        return if (category == ON_CHAIN) ask() else ifTold(ask).orEmpty()
    }

    private fun fixed(row: JSONObject): EarnPosition {
        val asset = row.optString("coin")
        // The rate of the coin itself where it is among those the product pays with.
        val paid = row.rows("interestCoinApyList")
        val rate = (paid.find { it.optString("coin") == asset } ?: paid.firstOrNull())?.optString("apy").orEmpty()
        return EarnPosition(
            asset, row.number("amount"), EarnKind.LOCKED,
            EarnTerms(
                rate = percent(rate).asRate(), since = row.time("createdAt"), until = row.time("settlementTime"),
                renews = renews(row),
            ),
        )
    }

    private fun renews(row: JSONObject): Boolean? = when (row.optString("autoReinvest")) {
        "Enable" -> true
        "Disable" -> false
        else -> null
    }

    private companion object {
        const val ON_CHAIN = "OnChain"
    }
}
