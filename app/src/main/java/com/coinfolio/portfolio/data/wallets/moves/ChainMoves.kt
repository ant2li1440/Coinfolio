package com.coinfolio.portfolio.data.wallets.moves

import com.coinfolio.portfolio.data.wallets.CardanoAddress
import com.coinfolio.portfolio.data.wallets.HexAddress
import com.coinfolio.portfolio.data.wallets.NodeAnswer
import com.coinfolio.portfolio.data.wallets.TonAddress
import com.coinfolio.portfolio.data.wallets.WalletTransport
import com.coinfolio.portfolio.data.wallets.objects
import com.coinfolio.portfolio.data.wallets.whole
import com.coinfolio.portfolio.data.wallets.wholeOf
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONArray
import org.json.JSONObject

private const val MILLIS = 1000L

/**
 * The last transactions of an address on TON from TON Center: how each changed the TON there, and the jettons that
 * came and left. One thing done on TON is a chain of transactions, its trace: they are told as one.
 */
internal class TonMoves(private val transport: WalletTransport) : MoveSource {
    override fun transactions(address: String): List<Transaction> = NodeAnswer("TON Center").read("the transactions") {
        val raw = checkNotNull(TonAddress.parse(address)) { "no address" }.raw
        val traces = LinkedHashMap<String, Transaction>()
        fun trace(id: String, time: Long) = traces.getOrPut(id) { Transaction(id, time * MILLIS) }
        for (one in list("transactions?account=$raw&limit=$LIMIT&sort=desc", "transactions")) {
            check(one.getString("account") == raw) { "another address" }
            val change = balance(one, "account_state_after") - balance(one, "account_state_before")
            val fee = BigDecimal(wholeOf(one.getString("total_fees"), "total_fees"))
            trace(one.getString("trace_id"), one.getLong("now")).let {
                it.add(null, BigDecimal(change))
                it.fee += fee
            }
        }
        for (one in list("jetton/transfers?owner_address=$raw&limit=$LIMIT&sort=desc", "jetton_transfers")) {
            if (one.optBoolean("transaction_aborted")) continue
            val told = trace(one.getString("trace_id"), one.getLong("transaction_now"))
            val amount = BigDecimal(wholeOf(one.getString("amount"), "amount"))
            val jetton = one.getString("jetton_master")
            if (one.optString("destination") == raw) told.add(jetton, amount)
            if (one.optString("source") == raw) told.add(jetton, amount.negate())
        }
        traces.values.toList()
    }

    private fun list(question: String, name: String): List<JSONObject> =
        JSONObject(transport.get("https://toncenter.com/api/v3/$question")).getJSONArray(name).objects()

    /** The balance [state] of the address tells; an account that was not there yet had none. */
    private fun balance(transaction: JSONObject, state: String): BigInteger =
        transaction.optJSONObject(state)?.optString("balance").orEmpty().takeIf { it.isNotEmpty() && it != "null" }
            ?.let { wholeOf(it, "balance") } ?: BigInteger.ZERO

    private companion object {
        const val LIMIT = 50
    }
}

/** The last transactions of an address on Sui from its own GraphQL service, which tells what each changed for whom. */
internal class SuiMoves(private val transport: WalletTransport) : MoveSource {
    override fun transactions(address: String): List<Transaction> = NodeAnswer("Sui").read("the transactions") {
        val asked = JSONObject().put("query", QUERY).put("variables", JSONObject().put("a", address))
        val data = JSONObject(transport.post(ENDPOINT, asked.toString())).getJSONObject("data")
        data.getJSONObject("transactions").getJSONArray("nodes").objects().map { node ->
            val effects = node.getJSONObject("effects")
            Transaction(node.getString("digest"), isoMillis(effects.getString("timestamp"))).also { told ->
                if (node.optJSONObject("sender")?.optString("address") == address) told.fee = gas(effects)
                for (one in effects.getJSONObject("balanceChanges").getJSONArray("nodes").objects()) {
                    if (one.optJSONObject("owner")?.optString("address") != address) continue
                    val type = one.getJSONObject("coinType").getString("repr")
                    val amount = one.getString("amount").toBigDecimalOrNull()
                    told.add(type.takeIf { HexAddress.short(it) != OWN }, checkNotNull(amount) { "an amount" })
                }
            }
        }
    }

    /** What the transaction cost its sender: for the work and the room it took, less what it gave back of the room. */
    private fun gas(effects: JSONObject): BigDecimal {
        val gas = effects.getJSONObject("gasEffects").getJSONObject("gasSummary")
        return BigDecimal(gas.whole("computationCost") + gas.whole("storageCost") - gas.whole("storageRebate"))
    }

    private companion object {
        const val ENDPOINT = "https://graphql.mainnet.sui.io/graphql"
        const val OWN = "0x2::sui::SUI"
        const val QUERY = "query(\$a:SuiAddress!){transactions(last:30,filter:{affectedAddress:\$a})" +
            "{nodes{digest sender{address}effects{timestamp gasEffects{gasSummary{computationCost storageCost " +
            "storageRebate}}balanceChanges(first:50){nodes{owner{address}amount coinType{repr}}}}}}}"
    }
}

/**
 * The last transactions of a Cardano account, or of a single address without one, from Koios: what each paid to it less
 * what it spent of it, ADA and tokens.
 */
internal class CardanoMoves(private val transport: WalletTransport) : MoveSource {
    override fun transactions(address: String): List<Transaction> = NodeAnswer("Koios").read("the transactions") {
        val account = CardanoAddress.isAccount(address)
        val last = JSONArray(
            if (account) {
                transport.get("$ENDPOINT/account_txs?_stake_address=$address&$NEWEST")
            } else {
                transport.post("$ENDPOINT/address_txs?$NEWEST", """{"_addresses":["$address"]}""")
            },
        ).objects().map { it.getString("tx_hash") }
        if (last.isEmpty()) return@read emptyList()
        val asked = JSONObject().put("_tx_hashes", JSONArray(last)).put("_inputs", true).put("_assets", true)
        val told = transport.post("$ENDPOINT/tx_info?select=tx_hash,tx_timestamp,fee,inputs,outputs", asked.toString())
        JSONArray(told).objects().map { json ->
            Transaction(json.getString("tx_hash"), json.getLong("tx_timestamp") * MILLIS).also {
                // Whoever's coins are spent pays the fee, which is less than the least that can be sent.
                it.fee = BigDecimal(wholeOf(json.getString("fee"), "fee"))
                add(it, json.getJSONArray("inputs"), address, BigDecimal.ONE.negate())
                add(it, json.getJSONArray("outputs"), address, BigDecimal.ONE)
            }
        }
    }

    /** Adds to [told] what of [parts] is [address]'s, [sign] being -1 for what was spent. */
    private fun add(told: Transaction, parts: JSONArray, address: String, sign: BigDecimal) {
        for (part in parts.objects()) {
            val own = part.optString("stake_addr") == address ||
                part.optJSONObject("payment_addr")?.optString("bech32") == address
            if (!own) continue
            told.add(null, BigDecimal(wholeOf(part.getString("value"), "value")) * sign)
            for (token in part.optJSONArray("asset_list")?.objects().orEmpty()) {
                val name = if (token.isNull("asset_name")) "" else token.getString("asset_name")
                val quantity = BigDecimal(wholeOf(token.getString("quantity"), "quantity"))
                told.add(token.getString("policy_id") + name, quantity * sign)
            }
        }
    }

    private companion object {
        const val ENDPOINT = "https://api.koios.rest/api/v1"
        const val NEWEST = "order=block_height.desc&limit=25"
    }
}

/**
 * The last transactions of an address on Solana from a public node, which tells each on its own and only so many in a
 * while: so a few, and fewer when it has had enough. A token that came to an account the address had already is not
 * always among them: the node lists what names the address.
 */
internal class SolanaMoves(private val transport: WalletTransport) : MoveSource {
    override fun transactions(address: String): List<Transaction> {
        val told = mutableListOf<Transaction>()
        for (id in SOLANA.read("the list of transactions") { last(address) }) {
            try {
                SOLANA.read("a transaction") { transaction(id, address) }?.let { told += it }
            } catch (e: IOException) {
                // What was told so far are the newest ones, with none missing between them.
                if (told.isEmpty()) throw e
                break
            }
        }
        return told
    }

    private fun last(address: String): List<String> {
        val list = ask("getSignaturesForAddress", """["$address",{"limit":$LIMIT}]""")
        return JSONArray(checkNotNull(list) { "no list" }.toString()).objects().filter { it.isNull("err") }
            .map { it.getString("signature") }
    }

    /** The transaction [id]; null when the node does not keep it any more. */
    private fun transaction(id: String, address: String): Transaction? {
        val how = """{"encoding":"jsonParsed","maxSupportedTransactionVersion":0}"""
        val json = JSONObject((ask("getTransaction", """["$id",$how]""") ?: return null).toString())
        val told = Transaction(id, json.getLong("blockTime") * MILLIS)
        val meta = json.getJSONObject("meta")
        val message = json.getJSONObject("transaction").getJSONObject("message")
        val index = message.getJSONArray("accountKeys").objects().indexOfFirst { it.getString("pubkey") == address }
        if (index == 0) told.fee = BigDecimal(meta.getLong("fee"))
        if (index >= 0) {
            val before = meta.getJSONArray("preBalances").getLong(index)
            told.add(null, BigDecimal(meta.getJSONArray("postBalances").getLong(index) - before))
        }
        tokens(told, meta.optJSONArray("preTokenBalances"), address, BigDecimal.ONE.negate())
        tokens(told, meta.optJSONArray("postTokenBalances"), address, BigDecimal.ONE)
        return told
    }

    private fun tokens(told: Transaction, balances: JSONArray?, address: String, sign: BigDecimal) {
        for (one in balances?.objects().orEmpty()) {
            if (one.optString("owner") != address) continue
            val amount = one.getJSONObject("uiTokenAmount").getString("amount")
            told.add(one.getString("mint"), BigDecimal(wholeOf(amount, "amount")) * sign)
        }
    }

    /** The result of [method]; null where the node knows none. */
    private fun ask(method: String, params: String): Any? {
        val reply = transport.post(ENDPOINT, """{"jsonrpc":"2.0","id":1,"method":"$method","params":$params}""")
        val answer = JSONObject(reply)
        check(!answer.has("error")) { "a refusal" }
        return answer.opt("result")?.takeIf { it != JSONObject.NULL }
    }

    private companion object {
        const val ENDPOINT = "https://api.mainnet-beta.solana.com"
        const val LIMIT = 10
        val SOLANA = NodeAnswer("Solana")
    }
}
