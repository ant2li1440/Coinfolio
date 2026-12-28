package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.io.IOException
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What an address holds on Solana, read from Solana's public node. The recorded answers in `wallets/` are the node's
 * own, fetched on 2026-12-28 for the address of Jupiter's program, to which people send tokens by mistake, one call at
 * a time, together with the calls they answered (`sol-jupiter-*-request.json`, made by a separate script, which also
 * worked out the expected amounts). Where a test needs an account the recordings do not have, it writes one.
 * `sol-refused-reply.json` is, as written, the first answer of a batch of calls that the node refused on 2026-12-13.
 */
class SolanaReaderTest {
    /** Answers each call with the reply [replies] gives for the call's name; the names follow [CALLS]. */
    private class Node(private val replies: (String) -> String) : WalletTransport {
        val asked = mutableListOf<Pair<String, String>>()

        override fun get(url: String): String = error("Solana is read with POST, not GET $url")

        override fun post(url: String, json: String): String {
            asked += url to json
            val id = requireNotNull(ID.find(json)).groupValues[1].toInt()
            return replies(CALLS[id])
        }
    }

    private fun reply(call: String) = WalletSamples.text("sol-jupiter-$call-reply.json")

    /** The recorded replies, with [call]'s reply changed by [change]. */
    private fun node(call: String = "", change: (String) -> String = { it }) =
        Node { if (it == call) change(reply(it)) else reply(it) }

    private fun read(node: Node) = SolanaReader(node, WalletSamples.catalogue).read(JUPITER)

    private fun shown(reading: NetworkReading.Read) =
        reading.holdings.map { "${it.coin.ticker} ${it.amount.toPlainString()}" }

    /** An account of [mint] that holds [units], as the node writes one: its first 72 bytes in Base64. */
    private fun account(mint: String, units: Long, owner: String = JUPITER): String {
        val amount = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(units).array()
        val bytes = requireNotNull(Base58.decode(mint)) + requireNotNull(Base58.decode(owner)) + amount
        return """{"account":{"data":["${Base64.getEncoder().encodeToString(bytes)}","base64"]}}"""
    }

    /** The recorded answer [reply] to a call for accounts, with [accounts] in place of its own. */
    private fun with(reply: String, vararg accounts: String): String {
        val answer = JSONObject(reply)
        answer.getJSONObject("result").put("value", JSONArray(accounts.joinToString(",", "[", "]")))
        return answer.toString()
    }

    @Test fun readsSolAndEveryTokenAccountOneCallAtATime() {
        val node = node()

        val reading = read(node)

        assertEquals(listOf("SOL 7.047267256", "USDC 908.510455", "USDT 2547.524975"), shown(reading))
        assertEquals(34, reading.unlisted)
        assertEquals(Network.SOLANA, reading.network)
        assertEquals(listOf(null, MINT_USDC, MINT_USDT), reading.holdings.map { it.contract })
        assertEquals(listOf("solana", "usd-coin", "tether"), reading.holdings.map { it.coin.priceId })
        val calls = COINS.map { WalletSamples.text("sol-jupiter-$it-request.json").trim() }
        assertEquals(calls.map { "https://api.mainnet-beta.solana.com" to it }, node.asked)
    }

    @Test fun amountsAreExactAndAllAccountsOfATokenAreCounted() {
        val sol = node("balance") { it.replace(""""value":7047267256}""", """"value":1234567890123456789}""") }
        assertEquals("SOL 1234567890.123456789", shown(read(sol)).first())
        val twoAccounts = node("tokens") { with(it, account(MINT_USDC, 10_000_000), account(MINT_USDC, 2_500_001)) }
        assertEquals("USDC 12.500001", shown(read(twoAccounts))[1])
        val most = node("tokens") { with(it, account(MINT_USDC, -1)) }
        assertEquals("USDC 18446744073709.551615", shown(read(most))[1])
    }

    /** One token's accounts may be of either program: a known token is known wherever its account is. */
    @Test fun tokensOfBothProgramsAreAddedUp() {
        val node = Node { call ->
            when (call) {
                "tokens" -> with(reply(call), account(MINT_USDC, 1_000_000), account(UNKNOWN, 1))
                "tokens2022" -> with(reply(call), account(MINT_USDC, 2_000_000), account(UNKNOWN, 1))
                else -> reply(call)
            }
        }
        val reading = read(node)
        assertEquals("USDC 3.000000", shown(reading)[1])
        assertEquals(1, reading.unlisted)
    }

    @Test fun anEmptyAccountIsNoToken() {
        val node = Node { call ->
            if (call == "balance" || call == "stakes") reply(call)
            else with(reply(call), account(MINT_USDC, 0), account(UNKNOWN, 0))
        }
        val reading = read(node)
        assertEquals(listOf("SOL 7.047267256"), shown(reading))
        assertEquals(0, reading.unlisted)
    }

    /** The recorded stakes of [STAKER] as [JUPITER]'s, the first of them changed by [change]. */
    private fun stakes(change: (String) -> String = { it }) = Node { call ->
        when (call) {
            "epoch" -> WalletSamples.text("sol-epoch-reply.json")
            "stakes" -> change(WalletSamples.text("sol-staker-stakes-reply.json").replace(STAKER, JUPITER))
            else -> reply(call)
        }
    }

    /** The recorded stakes with only the first left, at work from the epoch [from] until [until]; now is 1127. */
    private fun first(from: Int, until: String, lockup: Long = 0) = stakes { answer ->
        val json = JSONObject(answer)
        val one = json.getJSONArray("result").getJSONObject(0)
        val info = one.getJSONObject("account").getJSONObject("data").getJSONObject("parsed").getJSONObject("info")
        info.getJSONObject("stake").getJSONObject("delegation").put("activationEpoch", "$from")
            .put("deactivationEpoch", until)
        info.getJSONObject("meta").getJSONObject("lockup").put("unixTimestamp", lockup)
        json.put("result", JSONArray().put(one)).toString()
    }

    /** Six stakes with one validator, 278.759395012 SOL with what each account keeps for itself. */
    @Test fun solStakedNativelyIsAddedToTheBalance() {
        val node = stakes()
        val reading = read(node)

        val part = StakedPart(BigDecimal("278.759395012"), EarnKind.STAKING, VALIDATOR)
        assertEquals(StakeReading(listOf(part), over = true), reading.stakes)
        assertEquals("SOL 7.047267256", shown(reading).first())
        assertEquals(BigDecimal("285.806662268"), reading.held.first().amount)
        assertEquals(reading.holdings.drop(1), reading.held.drop(1))
        assertEquals(WalletSamples.text("sol-jupiter-stakes-request.json").trim(), node.asked[3].second)
        assertEquals(5, node.asked.size)
    }

    @Test fun aStakeStandsAsItsEpochsTell() {
        val never = "18446744073709551615"
        val expected = mapOf(
            first(1126, never) to EarnKind.STAKING, first(1127, never) to EarnKind.STARTING,
            first(700, "1127") to EarnKind.ENDING, first(700, "1126") to EarnKind.RETURNED,
            first(1127, "1127") to EarnKind.RETURNED,
        )
        for ((node, kind) in expected) assertEquals(kind, read(node).stakes?.parts?.single()?.kind)
        assertEquals(null, read(first(700, never, lockup = 1)).stakes?.parts?.single()?.until)
        val locked = read(first(700, never, lockup = 4_102_444_800)).stakes?.parts?.single()
        assertEquals(4_102_444_800_000, locked?.until)
    }

    /** An account opened for a stake but given to no validator: its coins can be taken. */
    @Test fun aStakeWithoutAValidatorCanBeTaken() {
        val reading = read(
            stakes { answer ->
                val json = JSONObject(answer)
                val one = json.getJSONArray("result").getJSONObject(0)
                one.getJSONObject("account").getJSONObject("data").getJSONObject("parsed").getJSONObject("info")
                    .put("stake", JSONObject.NULL)
                json.put("result", JSONArray().put(one)).toString()
            },
        )
        assertEquals(listOf(StakedPart(BigDecimal("22.363168929"), EarnKind.RETURNED)), reading.stakes?.parts)
    }

    /** The coins are told even so, with why the stakes are not known. */
    @Test fun stakesThatAreNotToldAreLeftUnknown() {
        val answers = listOf<(String) -> String>(
            { WalletSamples.text("sol-refused-reply.json") }, { "<html>" }, { """{"id":3,"result":{}}""" },
            { it.replace("\"withdrawer\":\"$JUPITER\"", "\"withdrawer\":\"$OTHER_OWNER\"") },
            { it.replace("\"lamports\":", "\"coins\":") }, { it.replace("\"756\"", "\"-1\"") },
        )
        for (change in answers) {
            val reading = read(stakes(change))
            assertEquals("SOL 7.047267256", shown(reading).first())
            assertEquals(reading.holdings, reading.held)
            assertEquals(emptyList<StakedPart>(), reading.stakes?.parts)
            assertTrue(reading.stakes?.failure.orEmpty().startsWith("Solana's node answered"))
        }
    }

    @Test fun aRefusalFromTheNodeIsAnErrorThatSaysWhatTheNodeSaid() {
        val node = node("balance") { WalletSamples.text("sol-refused-reply.json") }
        val failure = assertThrows(IOException::class.java) { read(node) }
        assertTrue(failure.message, failure.message.orEmpty().contains("Too many requests"))
    }

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        val balance = """"value":7047267256}"""
        val usdc = account(MINT_USDC, 1)
        listOf(
            "balance" to { answer: String -> answer.replace(balance, """"value":"7047267256"}""") },
            "balance" to { answer: String -> answer.replace(balance, """"value":-1}""") },
            "balance" to { answer: String -> answer.replace(balance, """"value":1.5}""") },
            "balance" to { answer: String -> answer.replace(balance, """"value":null}""") },
            "balance" to { answer: String -> answer.replace(",$balance", "}") },
            "balance" to { answer: String -> answer.replace(""""id":0""", """"id":7""") },
            "tokens" to { answer: String -> with(answer, account(MINT_USDC, 1, OTHER_OWNER)) },
            "tokens" to { answer: String -> with(answer, usdc, usdc.replace("base64", "base58")) },
            "tokens" to { answer: String -> with(answer, usdc.replace("""=="""", """"""").replace("A", "?")) },
            "tokens" to { answer: String -> with(answer, """{"account":{"data":["AAAA","base64"]}}""") },
            "tokens" to { answer: String -> with(answer, """{"account":{"data":"AAAA"}}""") },
            "tokens" to { answer: String -> with(answer, """{"pubkey":"$UNKNOWN"}""") },
            "tokens" to { answer: String -> answer.replace(""""value":[""", """"value":null,"accounts":[""") },
            "tokens2022" to { _: String -> "<html>Too many requests</html>" },
            "tokens2022" to { _: String -> "" },
            "tokens2022" to { answer: String -> "[$answer]" },
        ).forEach { (call, change) ->
            assertNotEquals(call, reply(call), change(reply(call)))
            assertThrows("$call: ${change(reply(call)).take(300)}", IOException::class.java) {
                read(node(call, change))
            }
        }
    }

    @Test fun aFailedRequestIsPassedOn() {
        val refused = IOException("HTTP 429 from api.mainnet-beta.solana.com")
        val failure = assertThrows(IOException::class.java) { read(Node { throw refused }) }
        assertSame(refused, failure)
    }

    @Test fun onlyASolanaAddressIsRead() {
        val node = Node { error("No node is asked") }
        val reader = SolanaReader(node, WalletSamples.catalogue)
        listOf(
            "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa",
            "0x000000000000000000000000000000000000dEaD",
            "1nc1nerator1111111111111111111111111111111",
            " $JUPITER",
        ).forEach { address ->
            assertThrows(address, IllegalArgumentException::class.java) { reader.read(address) }
        }
        assertEquals(emptyList<Pair<String, String>>(), node.asked)
    }

    private companion object {
        const val JUPITER = "JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4"
        const val OTHER_OWNER = "So11111111111111111111111111111111111111112"
        const val MINT_USDC = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        const val MINT_USDT = "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB"

        /** A token the sample does not list. */
        const val UNKNOWN = "1nc1nerator11111111111111111111111111111111"
        val CALLS = listOf("balance", "tokens", "tokens2022", "stakes", "epoch")

        /** The calls made for an address without stakes. */
        val COINS = CALLS - "epoch"
        const val VALIDATOR = "FgiteGaHbA22Wt4Quzv3muscQtvX7gzVwvUHbFnb3rTJ"
        const val STAKER = "S3yeAvXGu59SKQZDxCVv4mSpLLTDpXYBHFb1x2y97ux"
        val ID = Regex(""""id":(\d+)""")
    }
}
