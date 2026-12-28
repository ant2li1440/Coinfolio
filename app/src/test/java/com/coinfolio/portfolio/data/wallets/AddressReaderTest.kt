package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A followed address read on every network of its kind, from the nodes' own recorded answers (those of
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

    private val recordings: Map<Pair<String, String>, String> by lazy {
        val evm = WalletSamples.EVM.map { (it.url to it.request) to it.reply }
        val solana = SOLANA_CALLS.map { call ->
            (SOLANA_NODE to WalletSamples.text("sol-jupiter-$call-request.json").trim()) to
                WalletSamples.text("sol-jupiter-$call-reply.json")
        }
        val xrp = listOf("info", "lines").map { call ->
            ("https://xrplcluster.com/" to WalletSamples.text("xrpl-$call-request.json").trim()) to
                WalletSamples.text("xrpl-$call-reply.json")
        }
        val asked = GETS.map { (url, recording) -> (url to "") to WalletSamples.text(recording) }
        (asked + evm + solana + xrp).toMap()
    }

    private fun reader(nodes: Nodes, clock: () -> Long = { AT }) =
        AddressReader(nodes, WalletSamples.catalogue, clock = clock)

    private fun evm(network: Network) = NetworkReading.Read(
        network,
        EvmReader(Nodes(), WalletSamples.catalogue).read(network, DEAD),
    )

    private fun shown(holdings: List<Holding>) = holdings.map { "${it.coin.ticker} ${it.amount.toPlainString()}" }

    private fun followed(address: String, kind: AddressKind) = FollowedAddress("1", "", address, kind, "1")

    @Test fun aBitcoinAddressIsReadOnBitcoin() {
        val nodes = Nodes()

        val reading = reader(nodes).read(followed(GENESIS, AddressKind.BITCOIN))

        val bitcoin = Holding(Network.BITCOIN.coin, BigDecimal("57.82561737"))
        assertEquals(AddressReading(AT, listOf(NetworkReading.Read(Network.BITCOIN, listOf(bitcoin)))), reading)
        assertEquals(listOf(MEMPOOL), nodes.asked)
    }

    @Test fun anEthereumLikeAddressIsReadOnEachOfItsNetworks() {
        val nodes = Nodes()

        val reading = reader(nodes).read(followed(DEAD, AddressKind.EVM))

        val networks = Network.of(AddressKind.EVM)
        assertEquals(9, networks.size)
        assertEquals(AddressReading(AT, networks.map { evm(it) }), reading)
        val ethereum = (reading.networks.first() as NetworkReading.Read).holdings
        assertEquals(listOf("ETH", "USDT", "USDC", "DAI", "WBTC"), ethereum.map { it.coin.ticker }.take(5))
        assertEquals(WalletSamples.EVM.map { it.url }, nodes.asked)
    }

    /** No node answers until all are asked. */
    @Test fun theNetworksOfAnAddressAreReadAtOnce() {
        val networks = Network.of(AddressKind.EVM)
        val asked = CountDownLatch(networks.size)
        val nodes = object : WalletTransport {
            override fun get(url: String): String = throw IOException("Not recorded: $url")

            override fun post(url: String, json: String): String {
                asked.countDown()
                if (!asked.await(WAIT_SECONDS, TimeUnit.SECONDS)) throw IOException("The others are not asked")
                return recordings.getValue(url to json)
            }
        }
        val threads = Executors.newCachedThreadPool()
        try {
            val reader = AddressReader(nodes, WalletSamples.catalogue, threads) { AT }
            assertEquals(AddressReading(AT, networks.map { evm(it) }), reader.read(followed(DEAD, AddressKind.EVM)))
        } finally {
            threads.shutdownNow()
        }
    }

    /** The refresh is cancelled: the reading ends at once, and no node is waited for any more. */
    @Test fun anInterruptedReadingStopsOnEveryNetwork() {
        val networks = Network.of(AddressKind.EVM).size
        val asked = CountDownLatch(networks)
        val stopped = CountDownLatch(networks)
        val nodes = object : WalletTransport {
            override fun get(url: String): String = throw IOException("Not recorded: $url")

            override fun post(url: String, json: String): String {
                asked.countDown()
                try {
                    Thread.sleep(TimeUnit.SECONDS.toMillis(WAIT_SECONDS))
                } catch (e: InterruptedException) {
                    stopped.countDown()
                    throw e
                }
                return "[]"
            }
        }
        val threads = Executors.newCachedThreadPool()
        try {
            val reader = AddressReader(nodes, WalletSamples.catalogue, threads) { AT }
            var ended: Throwable? = null
            val reading = thread {
                ended = runCatching { reader.read(followed(DEAD, AddressKind.EVM)) }.exceptionOrNull()
            }
            assertTrue(asked.await(WAIT_SECONDS, TimeUnit.SECONDS))
            reading.interrupt()
            reading.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS) / 2)
            assertTrue("$ended", ended is InterruptedException)
            assertTrue(stopped.await(WAIT_SECONDS / 2, TimeUnit.SECONDS))
        } finally {
            threads.shutdownNow()
        }
    }

    /** Only what a node did is told as a network's failure; a mistake of the app's own is not hidden as one. */
    @Test fun aMistakeInReadingIsNotTakenForANodesFailure() {
        val nodes = Nodes(failing = mapOf(MEMPOOL to { throw AssertionError("A mistake") }))
        val mistake = assertThrows(AssertionError::class.java) {
            reader(nodes).read(followed(GENESIS, AddressKind.BITCOIN))
        }
        assertEquals("A mistake", mistake.message)
    }

    @Test fun aSolanaAddressIsReadOnSolana() {
        val nodes = Nodes()

        val reading = reader(nodes).read(followed(JUPITER, AddressKind.SOLANA)).networks.single()

        assertEquals(Network.SOLANA, reading.network)
        val expected = listOf("SOL 7.047267256", "USDC 908.510455", "USDT 2547.524975")
        assertEquals(expected, shown((reading as NetworkReading.Read).holdings))
        assertEquals(34, reading.unlisted)
        assertEquals(List(SOLANA_CALLS.size) { SOLANA_NODE }, nodes.asked)
    }

    /** Each of these networks has a reader of its own, asked of the network's own address. */
    @Test fun theOtherAddressesAreReadOnTheirNetworks() {
        val expected = listOf(
            Triple(AddressKind.LITECOIN, "ltc1qg42tkwuuxefutzxezdkdel39gfstuap288mfea", "LTC 0.03217570"),
            Triple(AddressKind.DOGECOIN, "DDogepartyxxxxxxxxxxxxxxxxxxw1dfzr", "DOGE 1854588280.15196707"),
            Triple(AddressKind.TRON, "TWPYG19tPB7zpEfkYv7dqKhF2CKhHfDwsN", "TRX 1099283.064783"),
            Triple(AddressKind.XRP, "rG9YkYunZjMMrdosoFCCcpZceTfjugvB9q", "XRP 3.456598"),
        )
        for ((kind, address, coin) in expected) {
            val reading = reader(Nodes()).read(followed(address, kind)).networks.single()
            assertEquals(Network.of(kind).single(), reading.network)
            assertEquals(coin, shown((reading as NetworkReading.Read).holdings).first())
        }
    }

    /** So has each of these, whose recordings are answered in the order asked. */
    @Test fun theNewestAddressesAreReadOnTheirNetworks() {
        val expected = listOf(
            Newest(
                followed("UQABSTaF0A-Vq-fLE2wooBSuru2SvyE9GDq-7o3Fgi1six6U", AddressKind.TON),
                listOf("ton-account", "ton-jettons", "ton-pools-none"),
                "TON 0.000000000",
            ),
            Newest(
                followed("stake1u88m78vj7slcj06ehaux88exyaw3ysvqdeh66dwjc7e69xcy4y6ev", AddressKind.CARDANO),
                listOf("koios-account", "koios-account-assets"),
                "ADA 35.141949",
            ),
            Newest(
                followed("0x2f7fe60029c6cea307f1b1ef07a42b6a41055b46c95379d5636143f7451b584e", AddressKind.SUI),
                listOf("sui-coins-reply", "sui-stakes-reply"),
                "SUI 105.657274956",
            ),
            Newest(
                followed("0x799ba07d4f98882e5885be0156e812457e76211e8cb6fd47aeb221449580cd8e", AddressKind.APTOS),
                listOf("aptos-coins-reply", "aptos-pools-reply", "aptos-stake-reply"),
                "APT 14.08399837",
            ),
            Newest(
                followed("0x01176a1bd84444c89232ec27754698e5d2e7e1a7f1539f12027f28b23ec9f3d8", AddressKind.STARKNET),
                listOf("starknet-reply"),
                "STRK 3201778.796507253055329060",
            ),
        )
        for (newest in expected) {
            val node = ScriptedNode(*newest.recordings.map { WalletSamples.text("$it.json") }.toTypedArray())
            val reading = AddressReader(node, WalletSamples.catalogue) { AT }.read(newest.address).networks.single()
            assertEquals(Network.of(newest.address.kind).single(), reading.network)
            assertEquals(newest.coin, shown((reading as NetworkReading.Read).holdings).first())
        }
    }

    /** An address with the recordings its network answers with, and its first holding. */
    private class Newest(val address: FollowedAddress, val recordings: List<String>, val coin: String)

    /** Ethereum's node answers for Arbitrum and Base's times out: what the others showed is kept. */
    @Test fun aNetworkThatCannotBeReadDoesNotHideTheOthers() {
        val (ethereum, arbitrum, base) = WalletSamples.EVM
        val nodes = Nodes(
            changed = mapOf(ethereum.url to arbitrum.reply),
            failing = mapOf(base.url to { throw IOException("Timed out waiting for mainnet.base.org") }),
        )

        val reading = reader(nodes).read(followed(DEAD, AddressKind.EVM))

        val failed = reading.networks[0] as NetworkReading.Failed
        assertEquals(Network.ETHEREUM, failed.network)
        assertTrue(failed.message, failed.message.contains("another network"))
        assertEquals(evm(Network.ARBITRUM), reading.networks[1])
        assertEquals(
            NetworkReading.Failed(Network.BASE, "Timed out waiting for mainnet.base.org"),
            reading.networks[2],
        )
        assertEquals(Network.of(AddressKind.EVM).drop(3).map { evm(it) }, reading.networks.drop(3))
        assertEquals(WalletSamples.EVM.map { it.url }, nodes.asked)
    }

    @Test fun aFailureWithoutAMessageIsNamedByItsKind() {
        val nodes = Nodes(failing = mapOf(MEMPOOL to { throw SocketTimeoutException() }))

        val reading = reader(nodes).read(followed(GENESIS, AddressKind.BITCOIN))

        assertEquals(listOf(NetworkReading.Failed(Network.BITCOIN, "SocketTimeoutException")), reading.networks)
    }

    /** The clock is read once, after the last node has answered: here it tells how many calls had been made. */
    @Test fun aReadingIsDatedWhenEveryNetworkHasAnswered() {
        val nodes = Nodes()
        var asked = 0
        val reader = reader(nodes) { nodes.asked.size.toLong().also { asked++ } }

        assertEquals(WalletSamples.EVM.size.toLong(), reader.read(followed(DEAD, AddressKind.EVM)).at)
        val solana = reader.read(followed(JUPITER, AddressKind.SOLANA))
        assertEquals(SOLANA_CALLS.size + WalletSamples.EVM.size.toLong(), solana.at)
        assertEquals(2, asked)
    }

    private companion object {
        const val WAIT_SECONDS = 10L
        const val AT = 1_765_641_600_000L
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val DEAD = "0x000000000000000000000000000000000000dEaD"
        const val JUPITER = "JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4"
        const val MEMPOOL = "https://mempool.space/api/address/$GENESIS"
        const val SOLANA_NODE = "https://api.mainnet-beta.solana.com"
        val GETS = mapOf(
            MEMPOOL to "mempool-address-genesis.json",
            "https://litecoinspace.org/api/address/ltc1qg42tkwuuxefutzxezdkdel39gfstuap288mfea" to
                "litecoinspace-address.json",
            "https://api.blockcypher.com/v1/doge/main/addrs/DDogepartyxxxxxxxxxxxxxxxxxxw1dfzr/balance" to
                "blockcypher-doge.json",
            "https://api.trongrid.io/v1/accounts/TWPYG19tPB7zpEfkYv7dqKhF2CKhHfDwsN" to "trongrid-staked.json",
        )
        val SOLANA_CALLS = listOf("balance", "tokens", "tokens2022", "stakes")
    }
}
