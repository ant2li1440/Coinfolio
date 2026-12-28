package com.coinfolio.portfolio.data.wallets

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The networks and the tokens looked for on them. Contracts and decimals are compared with CoinGecko's own list,
 * kept in `wallets/coingecko-platforms.tsv` as CoinGecko's `coins/{id}` answered on 2026-12-13.
 */
class TokensTest {
    private class Listed(val coinId: String, val platform: String, val contract: String, val decimals: Int)

    private val listed: List<Listed> by lazy {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("wallets/coingecko-platforms.tsv"))
        stream.bufferedReader().use { reader ->
            reader.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map {
                val cells = it.split("\t")
                Listed(coinId = cells[0], platform = cells[1], contract = cells[2], decimals = cells[3].toInt())
            }
        }
    }

    private fun platform(network: Network) = when (network) {
        Network.ETHEREUM -> "ethereum"
        Network.ARBITRUM -> "arbitrum-one"
        Network.BASE -> "base"
        Network.BSC -> "binance-smart-chain"
        Network.SOLANA -> "solana"
        else -> error("No token of $network is listed by hand")
    }

    /** CoinGecko's own coin for a token bridged from another network, and the coin it is valued at. */
    private val bridged = mapOf(
        "usd-coin-ethereum-bridged" to "usd-coin",
        "makerdao-arbitrum-bridged-dai-arbitrum-one" to "dai",
        "arbitrum-bridged-wbtc-arbitrum-one" to "wrapped-bitcoin",
        "arbitrum-bridged-weth-arbitrum-one" to "weth",
        "l2-standard-bridged-usdt-base" to "tether",
        "l2-standard-bridged-dai-base" to "dai",
        "l2-standard-bridged-weth-base" to "weth",
        "binance-bridged-usdt-bnb-smart-chain" to "tether",
        "binance-bridged-usdc-bnb-smart-chain" to "usd-coin",
        "binance-peg-weth" to "weth",
    )

    @Test fun eachNetworkHasItsCoin() {
        assertEquals(
            listOf(
                "Bitcoin BITCOIN BTC bitcoin 8",
                "Ethereum EVM ETH ethereum 18",
                "Arbitrum EVM ETH ethereum 18",
                "Base EVM ETH ethereum 18",
                "BNB Smart Chain EVM BNB binancecoin 18",
                "Polygon EVM POL polygon-ecosystem-token 18",
                "Optimism EVM ETH ethereum 18",
                "Avalanche EVM AVAX avalanche-2 18",
                "Linea EVM ETH ethereum 18",
                "zkSync EVM ETH ethereum 18",
                "Solana SOLANA SOL solana 9",
                "Litecoin LITECOIN LTC litecoin 8",
                "Dogecoin DOGECOIN DOGE dogecoin 8",
                "Tron TRON TRX tron 6",
                "XRP Ledger XRP XRP ripple 6",
                "TON TON TON the-open-network 9",
                "Cardano CARDANO ADA cardano 6",
                "Sui SUI SUI sui 9",
                "Aptos APTOS APT aptos 8",
                "Starknet STARKNET STRK starknet 18",
            ),
            Network.entries.map { "${it.title} ${it.kind} ${it.coin.ticker} ${it.coin.priceId} ${it.coin.decimals}" },
        )
    }

    @Test fun anAddressIsLookedUpOnEveryNetworkOfItsKind() {
        assertEquals(listOf(Network.BITCOIN), Network.of(AddressKind.BITCOIN))
        assertEquals(
            listOf(
                Network.ETHEREUM,
                Network.ARBITRUM,
                Network.BASE,
                Network.BSC,
                Network.POLYGON,
                Network.OPTIMISM,
                Network.AVALANCHE,
                Network.LINEA,
                Network.ZKSYNC,
            ),
            Network.of(AddressKind.EVM),
        )
        assertEquals(listOf(Network.SOLANA), Network.of(AddressKind.SOLANA))
    }

    @Test fun eachNetworkHasItsOwnTokens() {
        assertEquals(
            Network.entries.associateWith { "" } + mapOf(
                Network.ETHEREUM to "USDT USDC DAI WBTC cbBTC WETH LINK",
                Network.ARBITRUM to "USDT0 USDC USDC.e DAI WBTC cbBTC WETH ARB LINK",
                Network.BASE to "USDC USDT DAI cbBTC WETH LINK",
                Network.BSC to "USDT USDC ETH BTCB WBNB LINK",
                Network.SOLANA to "USDC USDT JUP BONK",
            ),
            Network.entries.associateWith { network -> Tokens.of(network).joinToString(" ") { it.coin.ticker } },
        )
        assertTrue(Tokens.of(Network.ARBITRUM).all { it.network == Network.ARBITRUM })
        assertEquals(Tokens.ALL.size, Network.entries.sumOf { Tokens.of(it).size })
    }

    @Test fun everyContractIsAnAddressOfItsNetworkWrittenWithItsChecksum() {
        Tokens.ALL.forEach {
            val expected = AddressCheck.Valid(it.network.kind, it.contract)
            assertEquals("${it.network} ${it.coin.ticker}", expected, WalletAddresses.check(it.contract))
        }
    }

    @Test fun noTokenIsListedTwiceOnANetwork() {
        assertEquals(Tokens.ALL.size, Tokens.ALL.distinctBy { it.network to it.contract.lowercase(Locale.ROOT) }.size)
        assertEquals(Tokens.ALL.size, Tokens.ALL.distinctBy { it.network to it.coin.ticker }.size)
    }

    @Test fun contractsAndDecimalsAreAsCoinGeckoListsThem() {
        Tokens.ALL.forEach { token ->
            val name = "${token.network} ${token.coin.ticker}"
            val found = listed.filter { it.platform == platform(token.network) && sameContract(it, token) }
            assertEquals(name, 1, found.size)
            val coin = found.single()
            assertEquals(name, coin.decimals, token.coin.decimals)
            assertEquals(name, bridged[coin.coinId] ?: coin.coinId, token.coin.priceId)
        }
    }

    @Test fun everyBridgedCoinIsOneOfTheListedTokens() {
        val listedIds = Tokens.ALL.mapNotNull { token ->
            listed.singleOrNull { it.platform == platform(token.network) && sameContract(it, token) }?.coinId
        }
        assertTrue(listedIds.containsAll(bridged.keys))
    }

    private fun sameContract(coin: Listed, token: Token) = when (token.network.kind) {
        AddressKind.EVM -> coin.contract == token.contract.lowercase(Locale.ROOT)
        else -> coin.contract == token.contract
    }
}
