package com.coinfolio.portfolio.data.wallets

import java.math.BigDecimal
import org.json.JSONObject

/**
 * Reads what a Dogecoin address holds from BlockCypher's public API, counting payments still waiting for a block (as
 * wallets show them). An answer that does not make sense is an [java.io.IOException], never a made-up amount.
 */
class DogecoinReader(private val transport: WalletTransport) {
    /** What [address] (an address [WalletAddresses] accepted as Dogecoin's) holds. */
    fun read(address: String): Holding {
        val koinus = NodeAnswer("BlockCypher").read("the balance") {
            val answer = JSONObject(transport.get("$ENDPOINT$address/balance"))
            check(answer.getString("address") == address) { "another address" }
            answer.whole("final_balance")
        }
        return Holding(Network.DOGECOIN.coin, BigDecimal(koinus, Network.DOGECOIN.coin.decimals))
    }

    private companion object {
        const val ENDPOINT = "https://api.blockcypher.com/v1/doge/main/addrs/"
    }
}
