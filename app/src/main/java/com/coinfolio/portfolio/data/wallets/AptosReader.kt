package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads what an address holds on Aptos from Aptos Labs' public API: every coin (from its index of the network, page
 * after page) and the APT delegated to staking pools (from the network itself, pool by pool), waiting to be withdrawn
 * or not. A coin [catalogue] knows is a holding; the others are only counted. An answer that does not make sense is an
 * [java.io.IOException], never a made-up amount.
 */
class AptosReader(private val transport: WalletTransport, private val catalogue: TokenCatalogue) {
    /** What [address] (an address [WalletAddresses] accepted as Aptos's) holds. */
    fun read(address: String): NetworkReading.Read {
        val coins = APTOS.read("the coins") {
            paged(PAGE) { offset -> index(address, COINS, offset).map { coin(it) } }
        }
        val pools = APTOS.read("the staking pools") {
            index(address, POOLS, 0).map { it.getString("pool_address") }.onEach {
                check(HASH.matches(it)) { "a pool ${it.take(SHOWN)}" }
            }
        }
        val staked = pools.flatMap { pool -> APTOS.read("the stake") { stake(pool, address) } }
        val own = OWN.mapNotNull { coins[it] }.map { it.toBigInteger() }
        val apt = (own + staked.map { it.amount.unscaledValue() }).fold(BigInteger.ZERO, BigInteger::add)
        return known(Network.APTOS, apt, coins - OWN, catalogue).copy(stakes = StakeReading.of(staked, over = false))
    }

    /**
     * A coin's type and its smallest units. A number too long for the phone's JSON comes rounded; no coin known here
     * has that many.
     */
    private fun coin(row: JSONObject): Pair<String, BigDecimal> {
        val amount = row.get("amount")
        check(amount is Number) { "an amount as ${amount.toString().take(SHOWN)}" }
        val units = BigDecimal(amount.toString())
        check(units.signum() >= 0 && units.stripTrailingZeros().scale() <= 0) { "an amount of $units" }
        return HexAddress.short(row.getString("asset_type")) to units
    }

    /** The rows of [address] in [table] of the index, from the one numbered [offset]. */
    private fun index(address: String, table: String, offset: Int): List<JSONObject> {
        val variables = JSONObject().put("o", address).put("n", offset)
        val asked = JSONObject().put("query", "query(\$o:String!,\$n:Int!){rows:$table}").put("variables", variables)
        val rows = JSONObject(transport.post("$ENDPOINT/graphql", asked.toString()))
            .getJSONObject("data").getJSONArray("rows").objects()
        check(rows.all { it.getString("owner") == address }) { "another address" }
        return rows
    }

    /** The APT of [address] in [pool]: at work, back from it, and on its way back. */
    private fun stake(pool: String, address: String): List<StakedPart> {
        val asked = JSONObject().put("function", "0x1::delegation_pool::get_stake").put("type_arguments", JSONArray())
            .put("arguments", JSONArray(listOf(pool, address)))
        val parts = JSONArray(transport.post("$ENDPOINT/view", asked.toString()))
        check(parts.length() == STAKES.size) { "${parts.length()} parts" }
        return STAKES.mapIndexed { index, kind ->
            StakedPart(BigDecimal(wholeOf(parts.getString(index), "a part"), Network.APTOS.coin.decimals), kind, pool)
        }
    }

    private companion object {
        const val ENDPOINT = "https://api.mainnet.aptoslabs.com/v1"
        const val PAGE = 100
        val STAKES = listOf(EarnKind.STAKING, EarnKind.RETURNED, EarnKind.ENDING)
        const val SHOWN = 80

        /** APT among the coins, as it was first and as the newer standard writes it. */
        val OWN = setOf("0x1::aptos_coin::AptosCoin", "0xa")
        val HASH = Regex("0x\\p{XDigit}{1,64}")
        const val COINS = "current_fungible_asset_balances(where:{owner_address:{_eq:\$o},amount:{_gt:\"0\"}}," +
            "order_by:{storage_id:asc},limit:$PAGE,offset:\$n){owner:owner_address asset_type amount}"
        const val POOLS = "current_delegator_balances(where:{delegator_address:{_eq:\$o},shares:{_gt:\"0\"}}," +
            "distinct_on:pool_address,order_by:{pool_address:asc},limit:$PAGE,offset:\$n)" +
            "{owner:delegator_address pool_address}"
        val APTOS = NodeAnswer("Aptos Labs")
    }
}
