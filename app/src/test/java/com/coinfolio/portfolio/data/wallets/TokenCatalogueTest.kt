package com.coinfolio.portfolio.data.wallets

import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tokens the app knows: how a list of them is read, and the list the app is shipped with. */
class TokenCatalogueTest {
    private val shipped = TokenCatalogue { File("src/main/assets/wallet_tokens.txt").readText() }

    private fun Token.shown() = "${coin.ticker} ${coin.priceId} ${coin.decimals}"

    /** USDT and LINK are listed by hand too: they keep their place and their price. */
    @Test fun theTokensListedByHandComeFirstAndOnce() {
        val text = """
            [ETHEREUM]
            0xdac17f958d2ee523a2206206994597c13d831ec7	USDT	another-dollar	6
            0x1f9840a85d5af5bf1d1762f925bdaddc4201f984	UNI	uniswap	18
            0x514910771af9ca656af840dff83e8264ecf986ca	LINK	chainlink	18
            0x1F9840a85d5aF5bf1D1762F925BDADdC4201F984	UNI2	uniswap-again	18
            [LINEA]
            0x176211869ca2b568f2a7d4ee941e073a821ee1ff	USDC	usd-coin	6
        """.trimIndent() + "\n"
        val catalogue = TokenCatalogue { text }

        assertEquals(
            Tokens.of(Network.ETHEREUM).map { it.shown() } + "UNI uniswap 18",
            catalogue.of(Network.ETHEREUM).map { it.shown() },
        )
        assertEquals(listOf("USDC usd-coin 6"), catalogue.of(Network.LINEA).map { it.shown() })
        assertEquals(Tokens.of(Network.BASE), catalogue.of(Network.BASE))
        assertEquals(emptyList<Token>(), catalogue.of(Network.BITCOIN))
    }

    @Test fun tokensOfANetworkTheAppDoesNotReadAreLeftOut() {
        val catalogue = TokenCatalogue { "[MARS]\n0x01\tMARS\tmars\t2\n[OPTIMISM]\n0x02\tOP\toptimism\t18\n" }
        assertEquals(listOf("OP"), catalogue.of(Network.OPTIMISM).map { it.coin.ticker })
        assertTrue(Network.entries.none { network -> catalogue.of(network).any { it.coin.ticker == "MARS" } })
    }

    /** An Ethereum-like contract is the same in any letter case; a Solana mint of other letters is another mint. */
    @Test fun aTokenIsFoundByItsContractOnItsNetwork() {
        val usdc = Tokens.of(Network.ETHEREUM).single { it.coin.ticker == "USDC" }
        assertEquals(usdc, shipped.find(Network.ETHEREUM, usdc.contract))
        assertEquals(usdc, shipped.find(Network.ETHEREUM, usdc.contract.lowercase(Locale.ROOT)))
        assertNull(shipped.find(Network.POLYGON, usdc.contract))
        val solana = Tokens.of(Network.SOLANA).single { it.coin.ticker == "USDC" }
        assertEquals(solana, shipped.find(Network.SOLANA, solana.contract))
        assertNull(shipped.find(Network.SOLANA, solana.contract.lowercase(Locale.ROOT)))
        assertNull(shipped.find(Network.BITCOIN, usdc.contract))
    }

    @Test fun theListIsReadOnceAndOnlyWhenATokenIsAskedFor() {
        var read = 0
        val catalogue = TokenCatalogue { "[LINEA]\n0x02\tOP\toptimism\t18\n".also { read++ } }
        assertEquals(0, read)
        repeat(2) { catalogue.of(Network.LINEA) }
        catalogue.find(Network.LINEA, "0x02")
        assertEquals(1, read)
    }

    /** Every network's tokens of the shipped list, each a well-written contract listed once. */
    @Test fun theShippedListIsWellWritten() {
        val sizes = mapOf(
            Network.BITCOIN to 0,
            Network.ETHEREUM to 989,
            Network.ARBITRUM to 269,
            Network.BASE to 412,
            Network.BSC to 696,
            Network.POLYGON to 188,
            Network.OPTIMISM to 91,
            Network.AVALANCHE to 129,
            Network.LINEA to 26,
            Network.ZKSYNC to 37,
            Network.SOLANA to 507,
            Network.LITECOIN to 0,
            Network.DOGECOIN to 0,
            Network.TRON to 25,
            Network.XRP to 11,
            Network.TON to 29,
            Network.CARDANO to 14,
            Network.SUI to 42,
            Network.APTOS to 16,
            Network.STARKNET to 27,
        )
        assertEquals(sizes, Network.entries.associateWith { shipped.of(it).size })
        for (network in Network.entries) {
            val tokens = shipped.of(network)
            val contracts = tokens.map { if (network.kind == AddressKind.EVM) it.contract.lowercase() else it.contract }
            assertEquals(network.name, contracts.size, contracts.distinct().size)
            for (token in tokens) {
                val name = "$network ${token.coin.ticker} ${token.contract}"
                assertTrue(name, wellWritten(network, token.contract))
                assertTrue(name, token.coin.ticker.isNotBlank() && token.coin.priceId.isNotBlank())
                assertTrue(name, token.coin.decimals in 0..36)
            }
        }
    }

    /**
     * A token's contract is an address, but on the XRP Ledger a currency and the address that issued it, on Sui and
     * Aptos one with a name after it, or not, and on Cardano a policy and a name in hex.
     */
    private fun wellWritten(network: Network, contract: String): Boolean {
        if (network == Network.CARDANO) return Regex("[0-9a-f]{56}([0-9a-f]{2}){0,32}").matches(contract)
        val address = contract.substringAfter(".").takeIf { network == Network.XRP } ?: contract.substringBefore("::")
        return (WalletAddresses.check(address, network.kind) as? AddressCheck.Valid)?.kind == network.kind
    }

    /** One contract on TON, Sui, Aptos or Starknet is written in several ways. */
    @Test fun aContractIsFoundHoweverItIsWritten() {
        val usdt = "0:B113A994B5024A16719F69139328EB759596C38A25F59028B146FECDC3621DFE"
        val expected = listOf(
            Triple(Network.TON, usdt, "USDT"),
            Triple(Network.TON, "UQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id_p0p", "USDT"),
            Triple(Network.STARKNET, "0x49D36570d4e46f48e99674bd3fcc84644ddd6b96f7c741b1562b82f9e004dc7", "ETH"),
            Triple(Network.SUI, "0x${WAL.drop(2).uppercase()}::wal::WAL", "WAL"),
        )
        expected.forEach { (network, contract, ticker) ->
            assertEquals(contract, ticker, shipped.find(network, contract)?.coin?.ticker)
        }
        assertNull(shipped.find(Network.SUI, "$WAL::WAL::wal"))
        assertNull(shipped.find(Network.TON, "0:nothing"))
    }

    /** The list's decimals were read from the networks: for the tokens listed by hand they are CoinGecko's own. */
    @Test fun theShippedListAgreesWithTheTokensListedByHand() {
        val lines = File("src/main/assets/wallet_tokens.txt").readLines()
        var agreeing = 0
        for (token in Tokens.ALL) {
            val start = lines.indexOf("[${token.network}]")
            val line = lines.drop(start + 1).takeWhile { !it.startsWith("[") }
                .firstOrNull { it.substringBefore("\t").equals(token.contract, ignoreCase = true) } ?: continue
            assertEquals(token.contract, token.coin.decimals, line.substringAfterLast("\t").toInt())
            agreeing++
        }
        assertTrue("$agreeing", agreeing >= 30)
    }

    /**
     * The tokens that stand for another coin are listed too, a bridged dollar, ether or bitcoin at the price of the
     * coin it stands for, and a staked coin at its own.
     */
    @Test fun wrappedAndBridgedTokensAreListed() {
        val expected = mapOf(
            Network.LINEA to listOf("WETH weth 18", "USDC usd-coin 6", "USDT tether 6", "WBTC wrapped-bitcoin 8"),
            Network.POLYGON to listOf("WETH weth 18", "USDC.E usd-coin 6", "WPOL wmatic 18"),
            Network.OPTIMISM to listOf("USDC.E usd-coin 6", "WSTETH wrapped-steth 18"),
            Network.AVALANCHE to listOf("BTC.B wrapped-bitcoin 8", "WAVAX wrapped-avax 18"),
            Network.ETHEREUM to listOf("WSTETH wrapped-steth 18", "STETH staked-ether 18"),
            Network.SOLANA to listOf("JITOSOL jito-staked-sol 9"),
        )
        for ((network, tokens) in expected) {
            val shown = shipped.of(network).map { it.shown() }
            for (token in tokens) assertTrue("$network $token", token in shown)
        }
    }

    /** By its price id a coin is the first network's: the dollar of Ethereum, not another network's bridged one. */
    @Test fun aCoinOfSeveralNetworksIsAsTheFirstHasIt() {
        val all = Network.entries.map { it.coin } + Network.entries.flatMap { shipped.of(it) }.map { it.coin }
        for (first in all.distinctBy { it.priceId }) assertEquals(first, shipped.coin(first.priceId))
        assertEquals("USDC", shipped.coin("usd-coin")?.ticker)
        assertTrue("Others write it otherwise", all.any { it.priceId == "usd-coin" && it.ticker != "USDC" })
        assertNull(shipped.coin("no-such-coin"))
    }

    /** The networks' own coins, which some of them also list as a contract, are not counted a second time. */
    @Test fun noNetworksOwnCoinIsListedAsAToken() {
        assertNull(shipped.find(Network.POLYGON, "0x0000000000000000000000000000000000001010"))
        assertNull(shipped.find(Network.ZKSYNC, "0x000000000000000000000000000000000000800a"))
        assertNull(shipped.find(Network.OPTIMISM, "0xdeaddeaddeaddeaddeaddeaddeaddeaddead0000"))
    }

    private companion object {
        const val WAL = "0x356a26eb9e012a68958082340d4c4116e7f55615cf27affcff209cf0ae544f59"
    }
}
