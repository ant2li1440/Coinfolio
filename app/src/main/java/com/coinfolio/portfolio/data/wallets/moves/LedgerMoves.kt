package com.coinfolio.portfolio.data.wallets.moves

import com.coinfolio.portfolio.data.wallets.Base58
import com.coinfolio.portfolio.data.wallets.NodeAnswer
import com.coinfolio.portfolio.data.wallets.WalletTransport
import com.coinfolio.portfolio.data.wallets.objects
import com.coinfolio.portfolio.data.wallets.wholeOf
import java.math.BigDecimal
import org.json.JSONObject

/**
 * The last transactions of an address on the XRP Ledger: how much each changed the XRP there and the tokens, as the
 * ledger itself tells it, whatever the transaction was for.
 */
internal class XrpMoves(private val transport: WalletTransport) : MoveSource {
    override fun transactions(address: String): List<Transaction> = NodeAnswer(HOST).read("the transactions") {
        val params = """{"account":"$address","ledger_index_min":-1,"ledger_index_max":-1,"limit":$LIMIT}"""
        val reply = transport.post("https://$HOST/", """{"method":"account_tx","params":[$params]}""")
        val result = JSONObject(reply).getJSONObject("result")
        // An address nobody has ever sent XRP to is not on the ledger.
        if (result.optString("error") == "actNotFound") return@read emptyList()
        check(result.optString("status") == "success") { "a refusal: ${result.optString("error").take(SHOWN)}" }
        check(result.getString("account") == address) { "another address" }
        result.getJSONArray("transactions").objects().filter { it.optBoolean("validated") }
            .map { transaction(it.getJSONObject("tx"), it.getJSONObject("meta"), address) }
    }

    private fun transaction(tx: JSONObject, meta: JSONObject, address: String): Transaction {
        val told = Transaction(tx.getString("hash"), (tx.getLong("date") + SINCE_2000) * MILLIS)
        if (tx.getString("Account") == address) told.fee = BigDecimal(wholeOf(tx.getString("Fee"), "Fee"))
        for (node in meta.getJSONArray("AffectedNodes").objects()) {
            val change = node.getJSONObject(node.keys().next())
            when (change.optString("LedgerEntryType")) {
                "AccountRoot" -> if (change.now()?.optString("Account") == address) told.add(null, change.changed())
                "RippleState" -> token(told, change, address)
            }
        }
        return told
    }

    /**
     * Adds what [change] did to a line of trust of [address]: a token is held on a line between its holder and its
     * issuer, and its balance is written as the lower of the two sees it.
     */
    private fun token(told: Transaction, change: JSONObject, address: String) {
        val line = change.now() ?: return
        val low = line.getJSONObject("LowLimit").getString("issuer")
        val high = line.getJSONObject("HighLimit").getString("issuer")
        val currency = line.getJSONObject("Balance").getString("currency")
        when (address) {
            low -> told.add("$currency.$high", change.changed())
            high -> told.add("$currency.$low", change.changed().negate())
        }
    }

    /** The object of the ledger as the transaction left it, or made it. */
    private fun JSONObject.now(): JSONObject? = optJSONObject("FinalFields") ?: optJSONObject("NewFields")

    /** By how much the balance of the object changed; an object that was made had none before. */
    private fun JSONObject.changed(): BigDecimal {
        val now = balance(now()) ?: return BigDecimal.ZERO
        val before = if (has("FinalFields")) balance(optJSONObject("PreviousFields")) ?: now else BigDecimal.ZERO
        return now - before
    }

    /** The balance among [fields]: XRP is written as a text, a token as an object with its value. */
    private fun balance(fields: JSONObject?): BigDecimal? {
        val balance = fields?.opt("Balance") ?: return null
        val written = (balance as? JSONObject)?.getString("value") ?: balance.toString()
        return checkNotNull(written.toBigDecimalOrNull()) { "a balance of ${written.take(SHOWN)}" }
    }

    private companion object {
        const val HOST = "xrplcluster.com"
        const val LIMIT = 40
        const val SHOWN = 80
        const val MILLIS = 1000L

        /** The ledger counts its seconds from 1 January 2000. */
        const val SINCE_2000 = 946_684_800L
    }
}

/** The last transfers of an address on Tron from TronGrid: of TRX, and of the TRC-20 tokens. */
internal class TronMoves(private val transport: WalletTransport) : MoveSource {
    override fun transactions(address: String): List<Transaction> = NodeAnswer("TronGrid").read("the transactions") {
        list("$ENDPOINT$address/transactions").mapNotNull { trx(it, address) } +
            list("$ENDPOINT$address/transactions/trc20").mapNotNull { token(it, address) }
    }

    private fun list(url: String): List<JSONObject> {
        val answer = JSONObject(transport.get("$url?limit=$LIMIT&only_confirmed=true"))
        check(answer.optBoolean("success")) { "a refusal" }
        return answer.getJSONArray("data").objects()
    }

    /** A transfer of TRX; null for any other transaction, and for one that failed. */
    private fun trx(json: JSONObject, address: String): Transaction? {
        val contract = json.optJSONObject("raw_data")?.optJSONArray("contract")?.optJSONObject(0)
        val done = json.optJSONArray("ret")?.optJSONObject(0)?.optString("contractRet") == "SUCCESS"
        if (contract?.optString("type") != "TransferContract" || !done) return null
        val value = contract.getJSONObject("parameter").getJSONObject("value")
        val told = Transaction(json.getString("txID"), json.getLong("block_timestamp"))
        val amount = BigDecimal(value.getLong("amount"))
        val own = hex(address)
        if (value.getString("to_address") == own) told.add(null, amount)
        if (value.getString("owner_address") == own) told.add(null, amount.negate())
        return told
    }

    private fun token(json: JSONObject, address: String): Transaction? {
        if (json.optString("type") != "Transfer") return null
        val told = Transaction(json.getString("transaction_id"), json.getLong("block_timestamp"))
        val contract = json.getJSONObject("token_info").getString("address")
        val amount = BigDecimal(wholeOf(json.getString("value"), "value"))
        if (json.getString("to") == address) told.add(contract, amount)
        if (json.getString("from") == address) told.add(contract, amount.negate())
        return told
    }

    /** [address] as Tron's nodes write it: its bytes in hex, without the checksum. */
    private fun hex(address: String): String =
        checkNotNull(Base58.decodeChecked(address)) { "no address" }.joinToString("") { "%02x".format(it) }

    private companion object {
        const val ENDPOINT = "https://api.trongrid.io/v1/accounts/"
        const val LIMIT = 50
    }
}
