package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** What an address holds on Starknet, read from a public node. The recorded answer is the node's, of 2026-12-28. */
class StarknetReaderTest {
    private fun read(reply: String) = StarknetReader(ScriptedNode(reply), WalletSamples.catalogue).read(OWNER)

    /** A batch's answers: the network, and a balance of each of the five contracts asked. */
    private fun batch(chain: String = CHAIN, strk: String = """["0x0","0x0"]""", rest: Int = 4): String {
        val balances = listOf(strk) + List(rest) { """["0x0","0x0"]""" }
        return (listOf("\"$chain\"") + balances).withIndex()
            .joinToString(",", "[", "]") { (id, result) -> """{"jsonrpc":"2.0","id":$id,"result":$result}""" }
    }

    /** STRK, ETH and USDC of the older kind; none of the newer USDC, nor of LINK, asked for by its other name. */
    @Test fun readsStrkAndTheKnownTokensInOneBatch() {
        val node = ScriptedNode(WalletSamples.text("starknet-reply.json"))
        val reading = StarknetReader(node, WalletSamples.catalogue).read(OWNER)

        assertEquals(
            listOf("STRK 3201778.796507253055329060", "ETH 0.110386581614693914", "USDC 11.744457"),
            reading.holdings.map { "${it.coin.ticker} ${it.amount.toPlainString()}" },
        )
        assertEquals(0, reading.unlisted)
        val request = WalletSamples.text("starknet-request.json").trim()
        assertEquals(listOf("POST https://starknet-rpc.publicnode.com $request"), node.asked)
    }

    /** The second number of a balance counts 2^128 each. */
    @Test fun aBalanceIsTwoNumbers() {
        val reading = read(batch(strk = """["0x1","0x1"]"""))
        assertEquals(
            listOf(Holding(Network.STARKNET.coin, BigDecimal("340282366920938463463.374607431768211457"))),
            reading.holdings,
        )
    }

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        read(batch())
        listOf(
            batch(chain = "0x534e5f5345504f4c4941"),
            batch(rest = 3),
            batch(strk = """["0x1"]"""),
            batch(strk = "\"0x1\""),
            batch(strk = """["1","0x0"]"""),
            batch(strk = """["0x100000000000000000000000000000000","0x0"]"""),
            """{"jsonrpc":"2.0","id":0,"error":{"code":-32600,"message":"busy"}}""",
            """[{"jsonrpc":"2.0","id":0,"error":{"code":20,"message":"Contract not found"}}]""",
            "",
        ).forEach { reply -> assertThrows(reply, IOException::class.java) { read(reply) } }
    }

    private companion object {
        const val CHAIN = "0x534e5f4d41494e"
        const val OWNER = "0x01176a1bd84444c89232ec27754698e5d2e7e1a7f1539f12027f28b23ec9f3d8"
    }
}
