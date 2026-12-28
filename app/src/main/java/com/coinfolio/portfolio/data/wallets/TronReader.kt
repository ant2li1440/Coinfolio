package com.coinfolio.portfolio.data.wallets

import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONObject

/**
 * Reads what an address holds on Tron from TronGrid's public API, in one call: TRX, and every TRC-20 token. TRX that
 * is staked is the address's still and is counted: the frozen, the lent to other addresses as bandwidth or energy, and
 * the one waiting to be withdrawn; what others lent to the address is not, nor are rewards not yet claimed. A token
 * [catalogue] knows is a holding; the others are only counted. An answer that does not make sense is an
 * [java.io.IOException], never a made-up amount.
 */
class TronReader(private val transport: WalletTransport, private val catalogue: TokenCatalogue) {
    /** What [address] (an address [WalletAddresses] accepted as Tron's) holds. */
    fun read(address: String): NetworkReading.Read = NodeAnswer("TronGrid").read("the account") {
        val answer = JSONObject(transport.get(ENDPOINT + address))
        check(answer.getBoolean("success")) { "a refusal" }
        val accounts = answer.getJSONArray("data").objects()
        check(accounts.size <= 1) { "${accounts.size} accounts" }
        // An address that was never used has no account: it holds nothing.
        val account = accounts.firstOrNull() ?: return@read known(Network.TRON, BigInteger.ZERO, emptyMap(), catalogue)
        check(account.getString("address") == hex(address)) { "another address" }
        known(Network.TRON, trx(account), tokens(account), catalogue)
    }

    /** The TRX of [account] in its smallest units, staked included; TronGrid leaves out what is zero. */
    private fun trx(account: JSONObject): BigInteger {
        val resource = account.optJSONObject("account_resource") ?: JSONObject()
        val energy = resource.optJSONObject("frozen_balance_for_energy") ?: JSONObject()
        val listed = LISTED.flatMap { (list, key) ->
            account.optJSONArray(list)?.objects().orEmpty().map { units(it, key) }
        }
        val written = OWNED.map { units(account, it) } + LENT_ENERGY.map { units(resource, it) }
        return (written + listed + units(energy, FROZEN)).fold(BigInteger.ZERO, BigInteger::add)
    }

    private fun units(json: JSONObject, key: String): BigInteger =
        if (json.has(key)) json.whole(key) else BigInteger.ZERO

    /** The TRC-20 tokens of [account], by contract: whole tokens of a known one, smallest units of another. */
    private fun tokens(account: JSONObject): Map<String, BigDecimal> =
        account.optJSONArray("trc20")?.objects().orEmpty()
            .flatMap { entry -> entry.keys().asSequence().map { it to wholeOf(entry.getString(it), it) }.toList() }
            .filter { (_, units) -> units.signum() > 0 }
            .associate { (contract, units) ->
                contract to BigDecimal(units, catalogue.find(Network.TRON, contract)?.coin?.decimals ?: 0)
            }

    /** [address] as TronGrid names an account: its payload in hex. */
    private fun hex(address: String): String =
        requireNotNull(Base58.decodeChecked(address)) { "Not a Tron address" }.joinToString("") { "%02x".format(it) }

    private companion object {
        const val ENDPOINT = "https://api.trongrid.io/v1/accounts/"
        const val FROZEN = "frozen_balance"

        /** Where an account's TRX is written: free, and lent as bandwidth in the newer staking and in the older. */
        val OWNED = listOf(
            "balance",
            "delegated_frozenV2_balance_for_bandwidth",
            "delegated_frozen_balance_for_bandwidth",
        )

        /** The TRX lent as energy, written among the account's resources. */
        val LENT_ENERGY = listOf("delegated_frozenV2_balance_for_energy", "delegated_frozen_balance_for_energy")

        /** The lists of staked amounts, and what an amount is called in each. */
        val LISTED = listOf("frozenV2" to "amount", "unfrozenV2" to "unfreeze_amount", "frozen" to FROZEN)
    }
}
