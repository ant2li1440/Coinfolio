package com.coinfolio.portfolio.data.wallets

/**
 * A token the app looks for at an address on [network]: its [contract] (on an Ethereum-like network the contract's
 * address with its EIP-55 letter case, on Solana its mint) and the [coin] it is shown and valued as.
 */
data class Token(val network: Network, val contract: String, val coin: Coin)

/**
 * The tokens [TokenCatalogue] puts first on their networks, chosen by hand: the most held dollar coins, bitcoin and
 * ether wrapped as tokens, and a few large tokens. Contracts and decimals are as CoinGecko lists them (TokensTest
 * compares them); a token bridged from another network is valued at the price of the coin it stands for, which more
 * price providers know than the bridged token. Up to version 2 of the book ([WalletBookText]) only these were read.
 */
object Tokens {
    private val ETHEREUM = with(Network.ETHEREUM) {
        listOf(
            token("0xdAC17F958D2ee523a2206206994597C13D831ec7", "USDT", "tether", decimals = 6),
            token("0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48", "USDC", "usd-coin", decimals = 6),
            token("0x6B175474E89094C44Da98b954EedeAC495271d0F", "DAI", "dai", decimals = 18),
            token("0x2260FAC5E5542a773Aa44fBCfeDf7C193bc2C599", "WBTC", "wrapped-bitcoin", decimals = 8),
            token("0xcbB7C0000aB88B473b1f5aFd9ef808440eed33Bf", "cbBTC", "coinbase-wrapped-btc", decimals = 8),
            token("0xC02aaA39b223FE8D0A0e5C4F27eAD9083C756Cc2", "WETH", "weth", decimals = 18),
            token("0x514910771AF9Ca656af840dff83E8264EcF986CA", "LINK", "chainlink", decimals = 18),
        )
    }
    private val ARBITRUM = with(Network.ARBITRUM) {
        listOf(
            token("0xFd086bC7CD5C481DCC9C85ebE478A1C0b69FCbb9", "USDT0", "usdt0", decimals = 6),
            token("0xaf88d065e77c8cC2239327C5EDb3A432268e5831", "USDC", "usd-coin", decimals = 6),
            token("0xFF970A61A04b1cA14834A43f5dE4533eBDDB5CC8", "USDC.e", "usd-coin", decimals = 6),
            token("0xDA10009cBd5D07dd0CeCc66161FC93D7c9000da1", "DAI", "dai", decimals = 18),
            token("0x2f2a2543B76A4166549F7aaB2e75Bef0aefC5B0f", "WBTC", "wrapped-bitcoin", decimals = 8),
            token("0xcbB7C0000aB88B473b1f5aFd9ef808440eed33Bf", "cbBTC", "coinbase-wrapped-btc", decimals = 8),
            token("0x82aF49447D8a07e3bd95BD0d56f35241523fBab1", "WETH", "weth", decimals = 18),
            token("0x912CE59144191C1204E64559FE8253a0e49E6548", "ARB", "arbitrum", decimals = 18),
            token("0xf97f4df75117a78c1A5a0DBb814Af92458539FB4", "LINK", "chainlink", decimals = 18),
        )
    }
    private val BASE = with(Network.BASE) {
        listOf(
            token("0x833589fCD6eDb6E08f4c7C32D4f71b54bdA02913", "USDC", "usd-coin", decimals = 6),
            token("0xfde4C96c8593536E31F229EA8f37b2ADa2699bb2", "USDT", "tether", decimals = 6),
            token("0x50c5725949A6F0c72E6C4a641F24049A917DB0Cb", "DAI", "dai", decimals = 18),
            token("0xcbB7C0000aB88B473b1f5aFd9ef808440eed33Bf", "cbBTC", "coinbase-wrapped-btc", decimals = 8),
            token("0x4200000000000000000000000000000000000006", "WETH", "weth", decimals = 18),
            token("0x88Fb150BDc53A65fe94Dea0c9BA0a6dAf8C6e196", "LINK", "chainlink", decimals = 18),
        )
    }
    private val BSC = with(Network.BSC) {
        listOf(
            token("0x55d398326f99059fF775485246999027B3197955", "USDT", "tether", decimals = 18),
            token("0x8AC76a51cc950d9822D68b83fE1Ad97B32Cd580d", "USDC", "usd-coin", decimals = 18),
            token("0x2170Ed0880ac9A755fd29B2688956BD959F933F8", "ETH", "weth", decimals = 18),
            token("0x7130d2A12B9BCbFAe4f2634d864A1Ee1Ce3Ead9c", "BTCB", "binance-bitcoin", decimals = 18),
            token("0xbb4CdB9CBd36B01bD1cBaEBF2De08d9173bc095c", "WBNB", "wbnb", decimals = 18),
            token("0xF8A0BF9cF54Bb92F17374d9e9A321E6a111a51bD", "LINK", "chainlink", decimals = 18),
        )
    }
    private val SOLANA = with(Network.SOLANA) {
        listOf(
            token("EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v", "USDC", "usd-coin", decimals = 6),
            token("Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB", "USDT", "tether", decimals = 6),
            token("JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN", "JUP", "jupiter-exchange-solana", decimals = 6),
            token("DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263", "BONK", "bonk", decimals = 5),
        )
    }

    /** Every listed token of every network. */
    val ALL: List<Token> = ETHEREUM + ARBITRUM + BASE + BSC + SOLANA

    /** The listed tokens of [network]; none for Bitcoin. */
    fun of(network: Network): List<Token> = ALL.filter { it.network == network }

    /** The contract of the listed token [ticker] on [network]; null for the network's own coin, or none so called. */
    fun contract(network: Network, ticker: String): String? =
        if (ticker == network.coin.ticker) null else of(network).firstOrNull { it.coin.ticker == ticker }?.contract

    private fun Network.token(contract: String, ticker: String, priceId: String, decimals: Int) =
        Token(this, contract, Coin(ticker, priceId, decimals))
}
