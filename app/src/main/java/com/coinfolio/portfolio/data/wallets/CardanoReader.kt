package com.coinfolio.portfolio.data.wallets

import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONArray

/**
 * Reads what a Cardano account, or a single address without one, holds from Koios's public API: ADA, an account's
 * rewards included, and every native token, page after page. ADA that is staked never leaves the account, so it is all
 * there. A token [catalogue] knows is a holding; the others, collectibles too, are only counted. An answer that does
 * not make sense is an [java.io.IOException], never a made-up amount.
 */
class CardanoReader(private val transport: WalletTransport, private val catalogue: TokenCatalogue) {
    /** How Koios is asked about an account and about a single address, and what it calls each. */
    private enum class Asked(val path: String, val list: String, val key: String, val total: String) {
        ACCOUNT("account", "_stake_addresses", "stake_address", "total_balance"),
        ADDRESS("address", "_addresses", "address", "balance"),
    }

    /** What [address] (an address [WalletAddresses] accepted as Cardano's) holds. */
    fun read(address: String): NetworkReading.Read {
        val asked = if (CardanoAddress.isAccount(address)) Asked.ACCOUNT else Asked.ADDRESS
        val lovelace = KOIOS.read("the balance") { lovelace(asked, address) }
        return known(Network.CARDANO, lovelace, KOIOS.read("the tokens") { tokens(asked, address) }, catalogue)
    }

    private fun lovelace(asked: Asked, address: String): BigInteger {
        val found = ask(asked, "info?select=${asked.key},${asked.total}", address).objects()
        check(found.size <= 1) { "${found.size} accounts" }
        // Nobody has ever sent anything to it: it holds nothing.
        val account = found.firstOrNull() ?: return BigInteger.ZERO
        check(account.getString(asked.key) == address) { "another address" }
        return wholeOf(account.getString(asked.total), asked.total)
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
        const val ENDPOINT = "https://api.koios.rest/api/v1"

        /** The most rows Koios tells at once. */
        const val PAGE = 1000
        val KOIOS = NodeAnswer("Koios")
    }
}
