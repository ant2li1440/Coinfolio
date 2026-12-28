package com.coinfolio.portfolio.data.wallets

import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONObject

/**
 * Reads what an address holds on TON from TON Center's public API: TON, and every jetton (TON's tokens), page after
 * page. A jetton [catalogue] knows is a holding; the others are only counted. An answer that does not make sense is an
 * [java.io.IOException], never a made-up amount.
 */
class TonReader(private val transport: WalletTransport, private val catalogue: TokenCatalogue) {
    /** What [address] (an address [WalletAddresses] accepted as TON's) holds. */
    fun read(address: String): NetworkReading.Read {
        val raw = requireNotNull(TonAddress.parse(address)) { "Not an address on TON" }.raw
        val nano = CENTER.read("the balance") { nano(raw) }
        return known(Network.TON, nano, CENTER.read("the jettons") { jettons(raw) }, catalogue)
    }

    private fun nano(raw: String): BigInteger {
        val accounts = JSONObject(transport.get("$ENDPOINT/accountStates?include_boc=false&address=$raw"))
            .getJSONArray("accounts").objects()
        check(accounts.size <= 1) { "${accounts.size} accounts" }
        // An address that nobody has ever sent anything to has no account: it holds nothing.
        val account = accounts.firstOrNull() ?: return BigInteger.ZERO
        check(account.getString("address") == raw) { "another address" }
        return wholeOf(account.getString("balance"), "balance")
    }

    /** Every jetton of [raw] in its smallest units, by the jetton's own address. */
    private fun jettons(raw: String): Map<String, BigDecimal> = paged(PAGE) { offset ->
        val query = "owner_address=$raw&exclude_zero_balance=true&limit=$PAGE&offset=$offset"
        JSONObject(transport.get("$ENDPOINT/jetton/wallets?$query")).getJSONArray("jetton_wallets").objects().map {
            check(it.getString("owner") == raw) { "another owner" }
            it.getString("jetton") to BigDecimal(wholeOf(it.getString("balance"), "balance"))
        }
    }

    private companion object {
        const val ENDPOINT = "https://toncenter.com/api/v3"

        /** The jettons asked for at once: TON Center describes each one at length. */
        const val PAGE = 500
        val CENTER = NodeAnswer("TON Center")
    }
}
