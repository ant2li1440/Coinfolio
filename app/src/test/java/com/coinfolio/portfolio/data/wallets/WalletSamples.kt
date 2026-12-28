package com.coinfolio.portfolio.data.wallets

/** The recorded answers in `wallets/` and the tokens they were recorded for. */
internal object WalletSamples {
    /** The networks like Ethereum with the name of their recordings and the node that was asked. */
    val EVM = listOf(
        Evm(Network.ETHEREUM, "eth", "https://ethereum-rpc.publicnode.com"),
        Evm(Network.ARBITRUM, "arb", "https://arb1.arbitrum.io/rpc"),
        Evm(Network.BASE, "base", "https://mainnet.base.org"),
        Evm(Network.BSC, "bsc", "https://bsc-dataseed.bnbchain.org"),
        Evm(Network.POLYGON, "polygon", "https://polygon-bor-rpc.publicnode.com"),
        Evm(Network.OPTIMISM, "optimism", "https://mainnet.optimism.io"),
        Evm(Network.AVALANCHE, "avalanche", "https://api.avax.network/ext/bc/C/rpc"),
        Evm(Network.LINEA, "linea", "https://rpc.linea.build"),
        Evm(Network.ZKSYNC, "zksync", "https://mainnet.era.zksync.io"),
    )

    /** One network's recordings: the batch asked of the node at [url] about the burn address, and its answer. */
    class Evm(val network: Network, private val name: String, val url: String) {
        val request: String get() = text("rpc-$name-dead-request.json").trim()
        val reply: String get() = text("rpc-$name-dead-reply.json")
    }

    /**
     * The tokens of [Tokens] and a few of `wallet_tokens.txt` on every network, as the recordings were asked for; and
     * a token of a network the app does not read.
     */
    val catalogue = TokenCatalogue { text("tokens-sample.txt") }

    /** The text of the recording [name]. */
    fun text(name: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("wallets/$name"))
        return stream.bufferedReader().use { it.readText() }
    }
}
