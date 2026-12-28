package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads what a Cardano account, or a single address without one, holds from Koios's public API: ADA, an account's
 * rewards included, and every native token, page after page. ADA that is staked never leaves the account, so it is all
 * there, and all of an account that chose a pool is staked in it. A token [catalogue] knows is a holding; the others,
 * collectibles too, are only counted. An answer that does not make sense is an [java.io.IOException], never a made-up
 * amount.
 */
class CardanoReader(private val transport: WalletTransport, private val catalogue: TokenCatalogue) {
    /** How Koios is asked about an account and about a single address, what it calls each, and what else it [tells]. */
    private enum class Asked(
        val path: String,
        val list: String,
        val key: String,
        val total: String,
        val tells: String = "",
    ) {
        ACCOUNT("account", "_stake_addresses", "stake_address", "total_balance", ",$POOL,$REWARDS"),
        ADDRESS("address", "_addresses", "address", "balance"),
    }

    /** What [address] (an address [WalletAddresses] accepted as Cardano's) holds. */
    fun read(address: String): NetworkReading.Read {
        val asked = if (CardanoAddress.isAccount(address)) Asked.ACCOUNT else Asked.ADDRESS
        // Nobody has ever sent anything to one that Koios does not know: it holds nothing.
        val info = KOIOS.read("the balance") { info(asked, address) }
        val lovelace = KOIOS.read("the balance") {
            info?.let { wholeOf(it.getString(asked.total), asked.total) } ?: BigInteger.ZERO
        }
        val stakes = KOIOS.read("the pool") { info?.let { stakes(it, lovelace) } }
        return known(Network.CARDANO, lovelace, KOIOS.read("the tokens") { tokens(asked, address) }, catalogue)
            .copy(stakes = stakes)
    }

    private fun info(asked: Asked, address: String): JSONObject? {
        val found = ask(asked, "info?select=${asked.key},${asked.total}${asked.tells}", address).objects()
        check(found.size <= 1) { "${found.size} accounts" }
        return found.firstOrNull()?.also { check(it.getString(asked.key) == address) { "another address" } }
    }

    /** The [lovelace] of the account of [info] as staked in the pool it chose; null when it chose none. */
    private fun stakes(info: JSONObject, lovelace: BigInteger): StakeReading? {
        if (info.isNull(POOL)) return null
        val decimals = Network.CARDANO.coin.decimals
        val rewards = BigDecimal(wholeOf(info.getString(REWARDS), REWARDS), decimals).takeIf { it.signum() > 0 }
        val part = StakedPart(BigDecimal(lovelace, decimals), EarnKind.FLEXIBLE, info.getString(POOL), reward = rewards)
        return StakeReading.of(listOf(part), over = false)
    }

    /** Every token of [address] in its smallest units, by its policy and name. */
    private fun tokens(asked: Asked, address: String): Map<String, BigDecimal> = paged(PAGE) { offset ->
        val query = "select=${asked.key},policy_id,asset_name,quantity&order=policy_id,asset_name"
        ask(asked, "assets?$query&limit=$PAGE&offset=$offset", address).objects().map {
            check(it.getString(asked.key) == address) { "another address" }
            val name = if (it.isNull("asset_name")) "" else it.getString("asset_name")
            it.getString("policy_id") + name to BigDecimal(wholeOf(it.getString("quantity"), "quantity"))
        }
    }

    /** Koios's list for [question] about [address], which is Bech32: nothing to escape. */
    private fun ask(asked: Asked, question: String, address: String): JSONArray =
        JSONArray(transport.post("$ENDPOINT/${asked.path}_$question", """{"${asked.list}":["$address"]}"""))

    private companion object {
        const val POOL = "delegated_pool"
        const val REWARDS = "rewards_available"
        const val ENDPOINT = "https://api.koios.rest/api/v1"

        /** The most rows Koios tells at once. */
        const val PAGE = 1000
        val KOIOS = NodeAnswer("Koios")
    }
}
