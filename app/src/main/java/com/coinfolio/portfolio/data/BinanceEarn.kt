package com.coinfolio.portfolio.data

import org.json.JSONObject

/** The most positions Binance puts on a page, and more pages than anyone has. */
private const val PAGE = 100
private const val MAX_PAGES = 50

/** What Binance's earn products hold, asked for by [client]: Simple Earn, flexible and locked. */
internal class BinanceEarn(private val client: BinanceClient) {
    fun sources(): List<EarnSource> = listOf(
        EarnSource("flexible") { positions("/sapi/v1/simple-earn/flexible/position").map(::flexible) },
        EarnSource("locked") { positions("/sapi/v1/simple-earn/locked/position").map(::locked) },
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
            EarnTerms(rate = row.decimal("latestAnnualPercentageRate"), renews = row.flag("autoSubscribe")),
            reward(asset, row.number("cumulativeTotalRewards")),
        )
    }

    private fun locked(row: JSONObject) = EarnPosition(
        row.optString("asset"), row.number("amount"), EarnKind.LOCKED,
        EarnTerms(
            rate = row.decimal("APY"), since = row.time("purchaseTime"), until = row.time("deliverDate"),
            renews = row.flag("autoSubscribe"),
        ),
        reward(row.optString("rewardAsset"), row.number("rewardAmt")) +
            reward(row.optString("boostRewardAsset"), row.number("totalBoostRewardAmt")),
    )
}
