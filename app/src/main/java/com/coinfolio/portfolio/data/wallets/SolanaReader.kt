package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Reads what an address holds on Solana from Solana's public node: SOL (`getBalance`) and, for each listed token, the
 * address's accounts of that token (`getTokenAccountsByOwner` with the token's mint). The calls go one after another,
 * not in one batch: the public node refuses batches of them (HTTP 429) but answers the same calls one by one, and
 * asking by mint rather than for every token account keeps each answer small. The node only learns the public
 * address. Amounts are exact; an answer that does not make sense is an [IOException], never a made-up amount.
 */
class SolanaReader(private val transport: WalletTransport) {
    /**
     * What [address] (an address [WalletAddresses] accepted as Solana's) holds: SOL first, then each token of
     * [Tokens.of] Solana in that order, zero amounts included.
     */
    fun read(address: String): List<Holding> {
        val solana = AddressCheck.Valid(AddressKind.SOLANA, address)
        require(WalletAddresses.check(address) == solana) { "Not a Solana address" }
        val sol = Network.SOLANA.coin
        val lamports = whole(ask(0, "getBalance", "\"$address\",$CONFIRMED"), "the balance", Number::class.java)
        return listOf(Holding(sol, BigDecimal(lamports, sol.decimals))) +
            Tokens.of(Network.SOLANA).mapIndexed { index, token ->
                val params = "\"$address\",{\"mint\":\"${token.contract}\"},{\"encoding\":\"jsonParsed\",$COMMITMENT}"
                val accounts = ask(index + 1, "getTokenAccountsByOwner", params)
                Holding(token.coin, BigDecimal(units(accounts, address, token), token.coin.decimals), token.contract)
            }
    }

    /** The `value` of the result of one call, asked on its own. */
    private fun ask(id: Int, method: String, params: String): Any {
        val call = """{"jsonrpc":"2.0","id":$id,"method":"$method","params":[$params]}"""
        val reply = transport.post(ENDPOINT, call)
        return parsing(method) {
            val answer = JSONObject(reply)
            answer.optJSONObject("error")?.let { error("a refusal: ${it.optString("message").take(MESSAGE)}") }
            check(answer.getInt("id") == id) { "the answer to another call" }
            answer.getJSONObject("result").get("value")
        }
    }

    /** All [token] that [owner]'s [accounts] of that token hold, in the token's smallest units. */
    private fun units(accounts: Any, owner: String, token: Token): BigInteger = parsing(token.coin.ticker) {
        check(accounts is JSONArray) { "no list of accounts" }
        (0 until accounts.length()).fold(BigInteger.ZERO) { sum, i ->
            val info = accounts.getJSONObject(i).getJSONObject("account").getJSONObject("data")
                .getJSONObject("parsed").getJSONObject("info")
            val amount = info.getJSONObject("tokenAmount")
            check(info.getString("mint") == token.contract) { "an account of another token" }
            check(info.getString("owner") == owner) { "an account of another owner" }
            check(amount.getInt("decimals") == token.coin.decimals) { "another number of decimals" }
            sum + whole(amount.get("amount"), "an amount", String::class.java)
        }
    }

    /** [value], which must be written as [written] and be a whole number of at least 0. */
    private fun whole(value: Any, what: String, written: Class<*>): BigInteger {
        val text = value.toString()
        if (!written.isInstance(value) || !DIGITS.matches(text)) {
            throw IOException("Solana's node wrote $what as ${text.take(MESSAGE)}")
        }
        return BigInteger(text)
    }

    /** Runs [block], turning an answer that is not shaped as expected into an [IOException] about [what]. */
    private fun <T> parsing(what: String, block: () -> T): T = try {
        block()
    } catch (e: JSONException) {
        throw IOException("Solana's node answered $what in an unexpected shape", e)
    } catch (e: IllegalStateException) {
        throw IOException("Solana's node answered $what with ${e.message}", e)
    }

    private companion object {
        const val ENDPOINT = "https://api.mainnet-beta.solana.com"
        const val COMMITMENT = "\"commitment\":\"confirmed\""
        const val CONFIRMED = "{$COMMITMENT}"
        const val MESSAGE = 80
        val DIGITS = Regex("\\d{1,30}")
    }
}
