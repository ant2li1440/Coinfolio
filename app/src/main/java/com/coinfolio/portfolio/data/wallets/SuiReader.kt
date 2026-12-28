package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONObject

/**
 * Reads what an address holds on Sui from Sui's own public GraphQL service, page after page: every coin, and the SUI
 * it staked, without the rewards, which are only counted out when the stake is withdrawn. A coin [catalogue] knows is
 * a holding; the others are only counted. An answer that does not make sense is an [java.io.IOException], never a
 * made-up amount.
 */
class SuiReader(private val transport: WalletTransport, private val catalogue: TokenCatalogue) {
    /** What [address] (an address [WalletAddresses] accepted as Sui's) holds. */
    fun read(address: String): NetworkReading.Read {
        val coins = SUI.read("the coins") {
            all(address, COINS) { node ->
                val type = node.getJSONObject("coinType").getString("repr")
                HexAddress.short(type) to wholeOf(node.getString("totalBalance"), "totalBalance")
            }
        }.groupingBy { it.first }.fold(BigInteger.ZERO) { sum, (_, units) -> sum + units }
        val staked = SUI.read("the stakes") {
            all(address, STAKES) { node ->
                val stake = node.getJSONObject("contents").getJSONObject("json")
                stake.getString("pool_id") to wholeOf(stake.getString("principal"), "principal")
            }
        }
        val free = coins[OWN] ?: BigInteger.ZERO
        val tokens = coins.filter { (type, units) -> type != OWN && units.signum() > 0 }
            .mapValues { (_, units) -> BigDecimal(units) }
        val parts = staked.map { (pool, units) ->
            StakedPart(BigDecimal(units, Network.SUI.coin.decimals), EarnKind.STAKING, pool)
        }
        return known(Network.SUI, staked.fold(free) { sum, (_, units) -> sum + units }, tokens, catalogue)
            .copy(stakes = StakeReading.of(parts, over = false))
    }

    /** What [read] makes of each element of the list [field] of [address], all its pages. */
    private fun <T> all(address: String, field: String, read: (JSONObject) -> T): List<T> {
        val found = mutableListOf<T>()
        var cursor: String? = null
        repeat(PAGES) {
            val page = page(address, field, cursor)
            found += page.getJSONArray("nodes").objects().map(read)
            val info = page.getJSONObject("pageInfo")
            if (!info.getBoolean("hasNextPage")) return found
            cursor = info.getString("endCursor")
        }
        error("more than $PAGES pages")
    }

    private fun page(address: String, field: String, cursor: String?): JSONObject {
        val query = "query(\$a:SuiAddress!,\$c:String){address(address:\$a){address page:$field}}"
        val variables = JSONObject().put("a", address).put("c", cursor ?: JSONObject.NULL)
        val asked = JSONObject().put("query", query).put("variables", variables)
        val data = JSONObject(transport.post(ENDPOINT, asked.toString())).getJSONObject("data")
        val owner = data.getJSONObject("address")
        check(owner.getString("address") == address) { "another address" }
        return owner.getJSONObject("page")
    }

    private companion object {
        const val ENDPOINT = "https://graphql.mainnet.sui.io/graphql"
        const val PAGES = 20

        /** SUI among the coins. */
        const val OWN = "0x2::sui::SUI"
        const val INFO = "pageInfo{hasNextPage endCursor}"
        const val COINS = "balances(first:50,after:\$c){$INFO nodes{coinType{repr}totalBalance}}"
        const val STAKES =
            "objects(first:50,after:\$c,filter:{type:\"0x3::staking_pool::StakedSui\"}){$INFO nodes{contents{json}}}"
        val SUI = NodeAnswer("Sui's service")
    }
}
