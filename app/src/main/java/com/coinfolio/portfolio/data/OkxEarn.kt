package com.coinfolio.portfolio.data

import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * What OKX's earn products hold, asked for by [client]: Simple Earn and On-chain Earn, which the ordinary balances
 * leave out; and what these do hold: the coins OKX gives for ether and solana it stakes (BETH, OKSOL).
 */
internal class OkxEarn(private val client: OkxClient) {
    fun sources(): List<EarnSource> = listOf(
        EarnSource("savings", ask = ::savings),
        EarnSource("onchain") { client.signed("/api/v5/finance/staking-defi/orders-active").rows().flatMap(::order) },
        EarnSource("eth", adds = false) { staked("eth") },
        EarnSource("sol", adds = false) { staked("sol") },
    )

    /**
     * Coins lent out in Simple Earn. The "rate" told with them is only the least the user would lend at, so the rate is
     * the one all lenders got in the last hour.
     */
    private fun savings(): List<EarnPosition> {
        val rows = client.signed("/api/v5/finance/savings/balance").rows().filter { it.number("amt") > 0 }
        if (rows.isEmpty()) return emptyList()
        val rates = ifTold { client.public("/api/v5/finance/savings/lending-rate-history?limit=1").rows() }.orEmpty()
            .associate { it.optString("ccy") to it.decimal("lendingRate") }
        return rows.map { row ->
            val asset = row.optString("ccy")
            EarnPosition(
                asset, row.number("amt"), EarnKind.FLEXIBLE, EarnTerms(rate = rates[asset].asRate()),
                reward(asset, row.number("earnings")),
            )
        }
    }

    /**
     * An order of On-chain Earn: a position for each coin put in, the rewards with the first. For a term, OKX tells its
     * days and not its end, which is counted from the purchase.
     */
    private fun order(row: JSONObject): List<EarnPosition> {
        val since = row.time("purchasedTime")
        val days = row.optString("term").toLongOrNull() ?: 0
        val terms = EarnTerms(
            product = row.optString("protocol").ifEmpty { null }, rate = row.decimal("apy").asRate(), since = since,
            until = row.time("estSettlementTime") ?: since?.plus(TimeUnit.DAYS.toMillis(days))?.takeIf { days > 0 },
        )
        val rewards = row.rows("earningData").flatMap { reward(it.optString("ccy"), it.number("earnings")) }
        return row.rows("investData").mapIndexed { i, coin ->
            EarnPosition(
                coin.optString("ccy"), coin.number("amt"), EarnKind.STAKING, terms,
                if (i == 0) rewards else emptyList(),
            )
        }
    }

    /** What is held for the [coin] staked ("eth" or "sol"), wherever in the account it lies. */
    private fun staked(coin: String): List<EarnPosition> {
        val rows = client.signed("/api/v5/finance/staking-defi/$coin/balance").rows().filter { it.number("amt") > 0 }
        if (rows.isEmpty()) return emptyList()
        val rate = ifTold {
            client.public("/api/v5/finance/staking-defi/$coin/apy-history?days=3").rows()
                .maxByOrNull { it.time("ts") ?: 0 }?.decimal("rate")
        }
        return rows.map { row ->
            val asset = row.optString("ccy")
            EarnPosition(
                asset, row.number("amt"), EarnKind.STAKING, EarnTerms(rate = rate.asRate()),
                reward(asset, row.number("totalInterestAccrual")), inBalance = true,
            )
        }
    }
}
