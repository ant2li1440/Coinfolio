package com.coinfolio.portfolio.data

import java.time.DateTimeException
import java.time.Instant
import org.json.JSONObject

/** More pages than anyone has allocations or strategies for. */
private const val PAGES = 20

/**
 * What Kraken Earn holds. All of it is among the ordinary balances already ("DOT.S", "USDC.M"), so it is only told of.
 * [ask] is a private request by its method and parameters, [asset] the coin one of Kraken's names stands for.
 */
internal class KrakenEarn(
    private val ask: (String, List<Pair<String, String>>) -> JSONObject,
    private val asset: (String) -> String,
) {
    fun sources(): List<EarnSource> = listOf(EarnSource("earn", adds = false, ::allocations))

    private fun allocations(): List<EarnPosition> {
        val rows = items("Earn/Allocations", listOf("hide_zero_allocations" to "true")).filter { total(it) > 0 }
        if (rows.isEmpty()) return emptyList()
        val strategies = ifTold { items("Earn/Strategies", emptyList()) }.orEmpty().associateBy { it.optString("id") }
        return rows.map { position(it, strategies[it.optString("strategy_id")]) }
    }

    /** The items of every page of [method]. */
    private fun items(method: String, params: List<Pair<String, String>>): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        var cursor: String? = null
        repeat(PAGES) {
            val answer = ask(method, params + listOfNotNull(cursor?.let { "cursor" to it }))
            val rows = answer.rows("items")
            out += rows
            cursor = answer.optString("next_cursor").takeIf { it.isNotEmpty() && it != "null" && rows.isNotEmpty() }
            if (cursor == null) return out
        }
        return out
    }

    private fun total(row: JSONObject) =
        row.optJSONObject("amount_allocated")?.optJSONObject("total")?.number("native") ?: 0.0

    private fun position(row: JSONObject, strategy: JSONObject?): EarnPosition {
        val coin = asset(row.optString("native_asset"))
        val lock = strategy?.optJSONObject("lock_type")?.optString("type")
        val apr = strategy?.optJSONObject("apr_estimate")
        val low = apr?.let { percent(it.optString("low")) }
        val high = apr?.let { percent(it.optString("high")) }
        return EarnPosition(
            coin, total(row), if (lock == "bonded" || lock == "timed") EarnKind.STAKING else EarnKind.FLEXIBLE,
            EarnTerms(
                rate = (low ?: high)?.let { EarnRate(it, high?.takeIf { up -> up > it }) }, until = unlocks(row),
                renews = strategy?.optJSONObject("auto_compound")?.optString("type")?.let { it == "enabled" },
            ),
            reward(coin, row.optJSONObject("total_rewarded")?.number("native") ?: 0.0), inBalance = true,
        )
    }

    /** When the first of the coins under way in or out of the strategy are free; null when none are. */
    private fun unlocks(row: JSONObject): Long? {
        val allocated = row.optJSONObject("amount_allocated") ?: return null
        return listOf("bonding", "exit_queue", "unbonding")
            .flatMap { allocated.optJSONObject(it)?.rows("allocations").orEmpty() }
            .mapNotNull { moment(it.optString("expires")) }.minOrNull()
    }

    private fun moment(text: String): Long? = try {
        Instant.parse(text).toEpochMilli()
    } catch (ignored: DateTimeException) {
        null
    }
}
