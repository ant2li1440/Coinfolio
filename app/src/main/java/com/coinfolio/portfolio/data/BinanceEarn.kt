package com.coinfolio.portfolio.data

import org.json.JSONObject

/** The most positions Binance puts on a page, and more pages than anyone has. */
private const val PAGE = 100
private const val MAX_PAGES = 50

/** The coins Binance gives for ether and solana it stakes. They lie among the ordinary balances. */
private const val STAKED_ETH = "WBETH"
private const val OLD_STAKED_ETH = "BETH"
private const val STAKED_SOL = "BNSOL"

/**
 * What Binance's earn products hold, asked for by [client]: Simple Earn, flexible and locked, and On-chain Yields,
 * which the ordinary balances leave out; and what these do hold: ether and solana staked, and coins in Soft Staking.
 */
internal class BinanceEarn(private val client: BinanceClient) {
    fun sources(): List<EarnSource> = listOf(
        EarnSource("flexible") { positions("/sapi/v1/simple-earn/flexible/position").map(::flexible) },
        EarnSource("locked") {
            positions("/sapi/v1/simple-earn/locked/position").map { locked(it, EarnKind.LOCKED) }
        },
        EarnSource("onchain") {
            positions("/sapi/v1/onchain-yields/locked/position").map { locked(it, EarnKind.STAKING) }
        },
        EarnSource("eth", adds = false, ::ether),
        EarnSource("sol", adds = false, ::solana),
        EarnSource("soft", adds = false) { positions("/sapi/v1/soft-staking/list").map(::soft) },
    )

    /** Every row of the list at [path], a page after another. */
    private fun positions(path: String): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        for (page in 1..MAX_PAGES) {
            val answer = JSONObject(client.get(path, "current=$page&size=$PAGE"))
            val rows = answer.rows("rows")
            out += rows
            if (rows.size < PAGE || out.size >= answer.optInt("total", Int.MAX_VALUE)) break
        }
        return out
    }

    private fun flexible(row: JSONObject): EarnPosition {
        val asset = row.optString("asset")
        return EarnPosition(
            asset, row.number("totalAmount"), EarnKind.FLEXIBLE,
            EarnTerms(rate = row.decimal("latestAnnualPercentageRate").asRate(), renews = row.flag("autoSubscribe")),
            reward(asset, row.number("cumulativeTotalRewards")),
        )
    }

    /** A position until a day; On-chain Yields tells of its own in the same words. */
    private fun locked(row: JSONObject, kind: EarnKind) = EarnPosition(
        row.optString("asset"), row.number("amount"), kind,
        EarnTerms(
            rate = row.decimal("APY").asRate(), since = row.time("purchaseTime"), until = row.time("deliverDate"),
            renews = row.flag("autoSubscribe"),
        ),
        reward(row.optString("rewardAsset"), row.number("rewardAmt")) +
            reward(row.optString("boostRewardAsset"), row.number("totalBoostRewardAmt")),
    )

    /** Ether staked, held as the two coins Binance gave for it; what each has brought is told in ether. */
    private fun ether(): List<EarnPosition> {
        val account = JSONObject(client.get("/sapi/v2/eth-staking/account", ""))
        val held = account.optJSONObject("holdings") ?: JSONObject()
        val brought = account.optJSONObject("profit") ?: JSONObject()
        val coins = listOf(
            Triple(STAKED_ETH, held.number("wbethAmount"), brought.number("amountFromWBETH")),
            Triple(OLD_STAKED_ETH, held.number("bethAmount"), brought.number("amountFromBETH")),
        ).filter { it.second > 0 }
        if (coins.isEmpty()) return emptyList()
        val terms = EarnTerms(rate = lastRate("/sapi/v1/eth-staking/eth/history/rateHistory").asRate())
        return coins.map { (coin, amount, profit) ->
            EarnPosition(coin, amount, EarnKind.STAKING, terms, reward("ETH", profit), inBalance = true)
        }
    }

    private fun solana(): List<EarnPosition> {
        val amount = JSONObject(client.get("/sapi/v1/sol-staking/account", "")).number("bnsolAmount")
        if (amount <= 0) return emptyList()
        val terms = EarnTerms(rate = lastRate("/sapi/v1/sol-staking/sol/history/rateHistory").asRate())
        return listOf(EarnPosition(STAKED_SOL, amount, EarnKind.STAKING, terms, inBalance = true))
    }

    private fun lastRate(path: String): Double? = ifTold {
        JSONObject(client.get(path, "current=1&size=10")).rows("rows").maxByOrNull { it.time("time") ?: 0 }
            ?.decimal("annualPercentageRate")
    }

    /** Coins that go on lying in the spot account while they bring rewards. */
    private fun soft(row: JSONObject): EarnPosition {
        val asset = row.optString("asset")
        return EarnPosition(
            asset, row.number("stakedAmount"), EarnKind.FLEXIBLE, EarnTerms(rate = row.decimal("apr").asRate()),
            reward(asset, row.number("totalProfit")), inBalance = true,
        )
    }
}
