package com.coinfolio.portfolio.data.wallets.moves

import com.coinfolio.portfolio.data.wallets.BitcoinReader
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NodeAnswer
import com.coinfolio.portfolio.data.wallets.WalletTransport
import com.coinfolio.portfolio.data.wallets.objects
import com.coinfolio.portfolio.data.wallets.whole
import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONObject

private const val MILLIS = 1000L

/**
 * The last transactions of a Bitcoin or Litecoin address from the explorers [BitcoinReader] asks: what each paid to the
 * address less what it spent of it. One still waiting for a block is left out until it has a time.
 */
internal class ExplorerMoves(private val transport: WalletTransport, private val network: Network) : MoveSource {
    override fun transactions(address: String): List<Transaction> = BitcoinReader.asking(network) { host ->
        NodeAnswer(host).read("the address's transactions") {
            JSONArray(transport.get("https://$host/api/address/$address/txs")).objects()
                .mapNotNull { transaction(it, address) }
        }
    }

    private fun transaction(json: JSONObject, address: String): Transaction? {
        val status = json.getJSONObject("status")
        if (!status.getBoolean("confirmed")) return null
        val told = Transaction(json.getString("txid"), status.getLong("block_time") * MILLIS)
        val spent = json.getJSONArray("vin").objects().mapNotNull { it.optJSONObject("prevout") }
        for (part in spent) if (part.of(address)) told.add(null, BigDecimal(part.whole("value")).negate())
        for (part in json.getJSONArray("vout").objects()) {
            if (part.of(address)) told.add(null, BigDecimal(part.whole("value")))
        }
        return told
    }

    private fun JSONObject.of(address: String) = optString("scriptpubkey_address") == address
}

/** The last transactions of a Dogecoin address from BlockCypher: a transaction is told part by part. */
internal class DogecoinMoves(private val transport: WalletTransport) : MoveSource {
    override fun transactions(address: String): List<Transaction> = NodeAnswer("BlockCypher").read("the transactions") {
        val answer = JSONObject(transport.get("$ENDPOINT$address?limit=$PARTS"))
        check(answer.getString("address") == address) { "another address" }
        val parts = answer.optJSONArray("txrefs")?.objects().orEmpty()
        parts.groupBy { it.getString("tx_hash") }.map { (id, own) ->
            Transaction(id, isoMillis(own.first().getString("confirmed"))).also { told ->
                for (part in own) {
                    val value = BigDecimal(part.whole("value"))
                    // A part that is one of the transaction's inputs is a coin the address spent.
                    told.add(null, if (part.getInt("tx_input_n") >= 0) value.negate() else value)
                }
            }
        }
    }

    private companion object {
        const val ENDPOINT = "https://api.blockcypher.com/v1/doge/main/addrs/"
        const val PARTS = 50
    }
}

/** The time written as «2026-12-15T17:26:02Z», in milliseconds; anything else is an [IllegalStateException]. */
internal fun isoMillis(text: String): Long = try {
    java.time.Instant.parse(text).toEpochMilli()
} catch (e: java.time.format.DateTimeParseException) {
    throw IllegalStateException("a time of ${text.take(SHOWN)}", e)
}

private const val SHOWN = 40
