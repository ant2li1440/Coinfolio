package com.coinfolio.portfolio.data

import org.json.JSONObject

/** The most rows the exchanges put on a page, and the most pages the app asks of one list. */
private const val PAGE = 100
private const val PAGES = 20

/** The longest time between the two moments Bybit answers for. */
private const val WEEK = 7 * 24 * 60 * 60 * 1000L

/** Pages of a list, each asked for by its number (from 0); [next] says whether another may follow. */
private fun pages(ask: (Int) -> List<PaidReward>, next: (Int) -> Boolean): PaidRewards {
    val out = ArrayList<PaidReward>()
    for (page in 0 until PAGES) {
        out += ask(page)
        if (!next(page)) return PaidRewards(out)
    }
    return PaidRewards(out, whole = false)
}

/** What Binance's earn products brought, product by product. */
internal class BinanceRewards(private val client: BinanceClient) {
    fun sources(): List<RewardSource> = listOf(
        RewardSource("flexible", list("simple-earn/flexible/history/rewardsRecord", "rewards", more = "type=ALL&")),
        RewardSource("locked", list("simple-earn/locked/history/rewardsRecord", "amount")),
        RewardSource("onchain", list("onchain-yields/locked/history/rewardsRecord", "amount")),
        RewardSource("soft", list("soft-staking/history/rewardsRecord", "rewards", coin = "rewardAsset")),
        // Ether and solana staked grow in worth instead of being paid: Binance tells by how much each day.
        RewardSource("eth", list("eth-staking/eth/history/wbethRewardsHistory", "amountInETH", coin = null to "ETH")),
        RewardSource("sol", list("sol-staking/sol/history/bnsolRewardsHistory", "amountInSOL", coin = null to "SOL")),
    )

    private fun list(path: String, amount: String, coin: String = "asset", more: String = "") =
        list(path, amount, coin to "", more)

    /** The rows of [path]: the coin of each is in the field named first in [coin], or is the second. */
    private fun list(path: String, amount: String, coin: Pair<String?, String>, more: String = "") =
        { from: Long, to: Long ->
            var full = false
            pages({ page ->
                val query = "${more}startTime=$from&endTime=$to&current=${page + 1}&size=$PAGE"
                val rows = JSONObject(client.get("/sapi/v1/$path", query)).rows("rows")
                full = rows.size == PAGE
                rows.map { row ->
                    val asset = coin.first?.let(row::optString) ?: coin.second
                    PaidReward(row.time("time") ?: 0, asset, row.number(amount))
                }
            }, { full })
        }
}

/** What OKX's Simple Earn brought, hour by hour; of its other products it tells only sums. */
internal class OkxRewards(private val client: OkxClient) {
    fun sources(): List<RewardSource> = listOf(RewardSource("savings", ::savings))

    /** The list goes back from [to], each page from a little before the last row of the one before it. */
    private fun savings(from: Long, to: Long): PaidRewards {
        val seen = HashSet<Pair<Long, String>>()
        var back = to
        var ended = false
        return pages({
            val rows = client.signed("/api/v5/finance/savings/lending-history?after=$back&limit=$PAGE").rows()
            val last = rows.mapNotNull { it.time("ts") }.minOrNull()
            // The coins lent in one hour share its moment, so that of the last row is asked for again.
            val next = last?.plus(1)
            ended = rows.size < PAGE || next == null || next <= from || next >= back
            back = next ?: back
            rows.map { PaidReward(it.time("ts") ?: 0, it.optString("ccy"), it.number("earnings")) }
                .filter { seen.add(it.at to it.asset) }
        }, { !ended })
    }
}

/** What Bybit's Earn brought, a week at a time. */
internal class BybitRewards(private val client: BybitClient) {
    fun sources(): List<RewardSource> = listOf("FlexibleSaving", "OnChain").map { category ->
        RewardSource(category) { from, to ->
            val weeks = generateSequence(to) { it - WEEK }.takeWhile { it > from }
                .map { end -> week(category, maxOf(from, end - WEEK), end) }.toList()
            PaidRewards(weeks.flatMap { it.rewards }, weeks.all { it.whole })
        }
    }

    private fun week(category: String, from: Long, to: Long): PaidRewards {
        var cursor = ""
        return pages({
            val more = if (cursor.isEmpty()) "" else "&cursor=$cursor"
            val query = "category=$category&startTime=$from&endTime=$to&limit=$PAGE$more"
            val answer = client.offered("/v5/earn/yield", query)
            cursor = answer.optString("nextPageCursor")
            // Named "list" in the documentation, "yield" in its example.
            (answer.rows("list") + answer.rows("yield")).filter { it.optString("status") != "Fail" }
                .map { PaidReward(it.time("createdAt") ?: 0, it.optString("coin"), it.number("amount")) }
        }, { cursor.isNotEmpty() })
    }
}
