package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.util.Base64
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Reads what an address holds on Solana from Solana's public node: SOL (`getBalance`) and every token account of the
 * address (`getTokenAccountsByOwner`), of the older token program and then of the newer, Token-2022. The calls go one
 * after another, not in one batch: the public node refuses batches of them (HTTP 429). Of each account only its first
 * bytes are asked for: the token's mint, the owner and the amount, laid out alike by both programs. A token
 * [catalogue] knows is a holding; the others are only counted. SOL staked natively is in accounts of its own, which
 * the address may withdraw from (`getProgramAccounts`): it is read last, and a node that does not tell it only leaves
 * it unknown. The node only learns the public address. Amounts are exact; an answer that does not make sense is an
 * [IOException], never a made-up amount.
 */
class SolanaReader(
    private val transport: WalletTransport,
    private val catalogue: TokenCatalogue,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /**
     * What [address] (an address [WalletAddresses] accepted as Solana's) holds: SOL first, even when it holds none,
     * then each token of [catalogue] that it holds, in the catalogue's order, and how many tokens are not known.
     */
    fun read(address: String): NetworkReading.Read {
        val solana = AddressCheck.Valid(AddressKind.SOLANA, address)
        require(WalletAddresses.check(address) == solana) { "Not a Solana address" }
        val sol = Network.SOLANA.coin
        val lamports = lamports(ask(0, "getBalance", "\"$address\",{$COMMITMENT}"))
        val held = PROGRAMS.flatMapIndexed { index, program ->
            val params = "\"$address\",{\"programId\":\"$program\"},{\"encoding\":\"base64\",$SLICE,$COMMITMENT}"
            accounts(ask(index + 1, "getTokenAccountsByOwner", params), address)
        }.groupingBy { it.first }.fold(BigInteger.ZERO) { sum, (_, units) -> sum + units }
            .filterValues { it.signum() > 0 }
        val holdings = catalogue.of(Network.SOLANA).mapNotNull { token ->
            held[token.contract]?.let { Holding(token.coin, BigDecimal(it, token.coin.decimals), token.contract) }
        }
        return NetworkReading.Read(
            Network.SOLANA,
            listOf(Holding(sol, BigDecimal(lamports, sol.decimals))) + holdings,
            unlisted = held.size - holdings.size,
            stakes = stakes(address),
        )
    }

    /** What [address] staked; null for nothing. */
    private fun stakes(address: String): StakeReading? = try {
        val filters = "{\"dataSize\":$STAKE},{\"memcmp\":{\"offset\":$WITHDRAWER,\"bytes\":\"$address\"}}"
        val params = "\"$STAKES\",{\"encoding\":\"jsonParsed\",$COMMITMENT,\"filters\":[$filters]}"
        val accounts = result(ACCOUNTS_CALL, "getProgramAccounts", params)
        parsing("the stakes") {
            check(accounts is JSONArray) { "no list of accounts" }
            val epoch = if (accounts.length() == 0) BigInteger.ZERO else epoch()
            StakeReading.of(accounts.objects().map { part(it.getJSONObject("account"), address, epoch) }, over = true)
        }
    } catch (failure: IOException) {
        StakeReading(emptyList(), over = true, failure = failure.message ?: failure.javaClass.simpleName)
    }

    private fun epoch(): BigInteger =
        (result(EPOCH_CALL, "getEpochInfo", "{$COMMITMENT}") as JSONObject).whole("epoch")

    /** The stake [account] of [owner], as it stands in [epoch]: its coins change what they do from one to the next. */
    private fun part(account: JSONObject, owner: String, epoch: BigInteger): StakedPart {
        val info = account.getJSONObject("data").getJSONObject("parsed").getJSONObject("info")
        val meta = info.getJSONObject("meta")
        check(meta.getJSONObject("authorized").getString("withdrawer") == owner) { "a stake of another owner" }
        val delegation = info.optJSONObject("stake")?.getJSONObject("delegation")
        val locked = meta.getJSONObject("lockup").getLong("unixTimestamp") * SECOND
        return StakedPart(
            BigDecimal(account.whole("lamports"), Network.SOLANA.coin.decimals),
            delegation?.let { kind(it, epoch) } ?: EarnKind.RETURNED,
            delegation?.getString("voter"),
            locked.takeIf { it > clock() },
        )
    }

    private fun kind(delegation: JSONObject, epoch: BigInteger): EarnKind {
        val from = wholeOf(delegation.getString("activationEpoch"), "activationEpoch")
        val until = wholeOf(delegation.getString("deactivationEpoch"), "deactivationEpoch")
        return when {
            from == until -> EarnKind.RETURNED
            until == NEVER -> if (from >= epoch) EarnKind.STARTING else EarnKind.STAKING
            else -> if (until >= epoch) EarnKind.ENDING else EarnKind.RETURNED
        }
    }

    /** The `value` of the result of one call, asked on its own. */
    private fun ask(id: Int, method: String, params: String): Any = parsing(method) {
        (result(id, method, params) as? JSONObject)?.get("value") ?: error("no value")
    }

    /** The result of one call, asked on its own. */
    private fun result(id: Int, method: String, params: String): Any {
        val call = """{"jsonrpc":"2.0","id":$id,"method":"$method","params":[$params]}"""
        val reply = transport.post(ENDPOINT, call)
        return parsing(method) {
            val answer = JSONObject(reply)
            answer.optJSONObject("error")?.let { error("a refusal: ${it.optString("message").take(MESSAGE)}") }
            check(answer.getInt("id") == id) { "the answer to another call" }
            answer.get("result")
        }
    }

    /** The balance written as [value], which must be a whole number of at least 0. */
    private fun lamports(value: Any): BigInteger {
        val text = value.toString()
        if (value !is Number || !DIGITS.matches(text)) {
            throw IOException("Solana's node wrote the balance as ${text.take(MESSAGE)}")
        }
        return BigInteger(text)
    }

    /** Each account of [accounts], all of which must be [owner]'s: its token's mint and the token's smallest units. */
    private fun accounts(accounts: Any, owner: String): List<Pair<String, BigInteger>> = parsing("the tokens") {
        check(accounts is JSONArray) { "no list of accounts" }
        val key = Base58.decode(owner)
        (0 until accounts.length()).map { index ->
            val data = accounts.getJSONObject(index).getJSONObject("account").getJSONArray("data")
            check(data.getString(1) == "base64") { "an account in ${data.getString(1).take(MESSAGE)}" }
            val bytes = Base64.getDecoder().decode(data.getString(0))
            check(bytes.size == ACCOUNT) { "an account of ${bytes.size} bytes" }
            check(bytes.copyOfRange(KEY, 2 * KEY).contentEquals(key)) { "an account of another owner" }
            Base58.encode(bytes.copyOf(KEY)) to BigInteger(1, bytes.copyOfRange(2 * KEY, ACCOUNT).reversedArray())
        }
    }

    /** Runs [block], turning an answer that is not shaped as expected into an [IOException] about [what]. */
    private fun <T> parsing(what: String, block: () -> T): T = try {
        block()
    } catch (e: JSONException) {
        throw IOException("Solana's node answered $what in an unexpected shape", e)
    } catch (e: IllegalStateException) {
        throw IOException("Solana's node answered $what with ${e.message}", e)
    } catch (e: IllegalArgumentException) {
        throw IOException("Solana's node answered $what in broken Base64", e)
    }

    private companion object {
        const val ENDPOINT = "https://api.mainnet-beta.solana.com"
        const val COMMITMENT = "\"commitment\":\"confirmed\""
        const val MESSAGE = 80

        /** The bytes of a mint's or an owner's key, and of an account's start: the two, then the amount. */
        const val KEY = 32
        const val ACCOUNT = 2 * KEY + 8
        const val SLICE = "\"dataSlice\":{\"offset\":0,\"length\":$ACCOUNT}"
        val PROGRAMS = listOf(
            "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA",
            "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb",
        )
        val DIGITS = Regex("\\d{1,30}")

        /** The program that keeps the stakes; the bytes of a stake's account, and where its owner's key is there. */
        const val STAKES = "Stake11111111111111111111111111111111111111"
        const val STAKE = 200
        const val WITHDRAWER = 44

        /** The ids of the calls about stakes, after those about coins. */
        const val ACCOUNTS_CALL = 3
        const val EPOCH_CALL = 4

        /** The epoch a stake at work ends in: the largest number there is. */
        val NEVER: BigInteger = BigInteger("18446744073709551615")
        const val SECOND = 1000L
    }
}
