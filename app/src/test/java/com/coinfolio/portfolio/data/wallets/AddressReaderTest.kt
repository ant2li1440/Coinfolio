package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A followed address read on every network of its kind, from the nodes' own answers recorded on 2026-12-13 (those of
 * [BitcoinReaderTest], [EvmReaderTest] and [SolanaReaderTest]): each call the app makes is answered with the answer
 * recorded for exactly that call.
 */
class AddressReaderTest {
    /**
     * Answers each recorded call with its recorded answer, or with [changed]'s answer for its node. A node in
     * [failing] fails as [failing] says; any call not recorded fails as unknown.
     */
    private inner class Nodes(
        private val changed: Map<String, String> = emptyMap(),
        private val failing: Map<String, () -> Nothing> = emptyMap(),
    ) : WalletTransport {
        val asked = mutableListOf<String>()

        override fun get(url: String): String = answer(url, "")

        override fun post(url: String, json: String): String = answer(url, json)

        private fun answer(url: String, json: String): String {
            asked += url
            failing[url]?.invoke()
            return changed[url] ?: recordings[url to json] ?: throw IOException("Not recorded: $url $json")
        }
    }

    private fun recorded(name: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("wallets/$name"))
        return stream.bufferedReader().use { it.readText() }
    }

    private val recordings: Map<Pair<String, String>, String> by lazy {
        val evm = EVM_NODES.map { (name, url) ->
            (url to recorded("rpc-$name-dead-request.json").trim()) to recorded("rpc-$name-dead-reply.json")
        }
        val solana = SOLANA_CALLS.map { call ->
            (SOLANA_NODE to recorded("sol-incinerator-$call-request.json").trim()) to
                recorded("sol-incinerator-$call-reply.json")
        }
        (listOf((MEMPOOL to "") to recorded("mempool-address-genesis.json")) + evm + solana).toMap()
    }

    private fun shown(holdings: List<Holding>) = holdings.map { "${it.coin.ticker} ${it.amount.toPlainString()}" }

    private fun followed(address: String, kind: AddressKind) = FollowedAddress("1", "", address, kind)

    @Test fun aBitcoinAddressIsReadOnBitcoin() {
        val nodes = Nodes()

        val reading = AddressReader(nodes) { AT }.read(followed(GENESIS, AddressKind.BITCOIN))

        val bitcoin = Holding(Network.BITCOIN.coin, BigDecimal("57.82561737"))
        assertEquals(AddressReading(AT, listOf(NetworkReading.Read(Network.BITCOIN, listOf(bitcoin)))), reading)
        assertEquals(listOf(MEMPOOL), nodes.asked)
    }

    @Test fun anEthereumLikeAddressIsReadOnEachOfItsFourNetworks() {
        val nodes = Nodes()

        val reading = AddressReader(nodes) { AT }.read(followed(DEAD, AddressKind.EVM))

        val networks = listOf(Network.ETHEREUM, Network.ARBITRUM, Network.BASE, Network.BSC)
        val evm = EvmReader(Nodes())
        assertEquals(AddressReading(AT, networks.map { NetworkReading.Read(it, evm.read(it, DEAD)) }), reading)
        val ethereum = (reading.networks.first() as NetworkReading.Read).holdings
        assertEquals(listOf("ETH", "USDT", "USDC", "DAI", "WBTC"), ethereum.map { it.coin.ticker }.take(5))
        assertEquals(EVM_NODES.map { it.second }, nodes.asked)
    }

    @Test fun aSolanaAddressIsReadOnSolana() {
        val nodes = Nodes()

        val reading = AddressReader(nodes) { AT }.read(followed(INCINERATOR, AddressKind.SOLANA))

        assertEquals(listOf(Network.SOLANA), reading.networks.map { it.network })
        assertEquals(
            listOf("SOL 0.000000000", "USDC 10.000000", "USDT 0.000000", "JUP 0.000000", "BONK 0.32877"),
            shown((reading.networks.single() as NetworkReading.Read).holdings),
        )
        assertEquals(List(SOLANA_CALLS.size) { SOLANA_NODE }, nodes.asked)
    }

    /** Ethereum's node answers for Arbitrum and Base's times out: what the other two showed is kept. */
    @Test fun aNetworkThatCannotBeReadDoesNotHideTheOthers() {
        val ethereum = EVM_NODES[0].second
        val base = EVM_NODES[2].second
        val nodes = Nodes(
            changed = mapOf(ethereum to recorded("rpc-arb-dead-reply.json")),
            failing = mapOf(base to { throw IOException("Timed out waiting for mainnet.base.org") }),
        )

        val reading = AddressReader(nodes) { AT }.read(followed(DEAD, AddressKind.EVM))

        val failed = reading.networks[0] as NetworkReading.Failed
        assertEquals(Network.ETHEREUM, failed.network)
        assertTrue(failed.message, failed.message.contains("another network"))
        val evm = EvmReader(Nodes())
        assertEquals(NetworkReading.Read(Network.ARBITRUM, evm.read(Network.ARBITRUM, DEAD)), reading.networks[1])
        assertEquals(
            NetworkReading.Failed(Network.BASE, "Timed out waiting for mainnet.base.org"),
            reading.networks[2],
        )
        assertEquals(NetworkReading.Read(Network.BSC, evm.read(Network.BSC, DEAD)), reading.networks[3])
        assertEquals(EVM_NODES.map { it.second }, nodes.asked)
    }

    @Test fun aFailureWithoutAMessageIsNamedByItsKind() {
        val nodes = Nodes(failing = mapOf(MEMPOOL to { throw SocketTimeoutException() }))

        val reading = AddressReader(nodes) { AT }.read(followed(GENESIS, AddressKind.BITCOIN))

        assertEquals(listOf(NetworkReading.Failed(Network.BITCOIN, "SocketTimeoutException")), reading.networks)
    }

    /** The clock is read once, after the last node has answered: here it tells how many calls had been made. */
    @Test fun aReadingIsDatedWhenEveryNetworkHasAnswered() {
        val nodes = Nodes()
        var asked = 0
        val reader = AddressReader(nodes) { nodes.asked.size.toLong().also { asked++ } }

        assertEquals(EVM_NODES.size.toLong(), reader.read(followed(DEAD, AddressKind.EVM)).at)
        val solana = reader.read(followed(INCINERATOR, AddressKind.SOLANA))
        assertEquals(SOLANA_CALLS.size + EVM_NODES.size.toLong(), solana.at)
        assertEquals(2, asked)
    }

    private companion object {
        const val AT = 1_765_641_600_000L
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val DEAD = "0x000000000000000000000000000000000000dEaD"
        const val INCINERATOR = "1nc1nerator11111111111111111111111111111111"
        const val MEMPOOL = "https://mempool.space/api/address/$GENESIS"
        const val SOLANA_NODE = "https://api.mainnet-beta.solana.com"
        val SOLANA_CALLS = listOf("balance", "usdc", "usdt", "jup", "bonk")
        val EVM_NODES = listOf(
            "eth" to "https://ethereum-rpc.publicnode.com",
            "arb" to "https://arb1.arbitrum.io/rpc",
            "base" to "https://mainnet.base.org",
            "bsc" to "https://bsc-dataseed.bnbchain.org",
        )
    }
}
