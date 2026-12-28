package com.coinfolio.portfolio.data.wallets

import java.util.Locale

/**
 * The tokens the app knows on each network, each by its contract: those of [Tokens] first, then the ones [text] lists
 * (the app's `wallet_tokens.txt`, made by `tools/wallet-tokens/build.py`), the largest coin first. [text] is read
 * once, when a token is first asked for.
 *
 * A public node of an Ethereum-like network cannot say which tokens an address holds, so only these are looked for
 * there; on Solana every token is found, and one that is not known here has no reliable price and is only counted.
 */
class TokenCatalogue(text: () -> String) {
    private val tokens: Map<Network, List<Token>> by lazy { merged(listed(text())) }

    private val byContract: Map<Network, Map<String, Token>> by lazy {
        tokens.mapValues { (network, known) -> known.associateBy { key(network, it.contract) } }
    }

    private val byPrice: Map<String, Coin> by lazy {
        (Network.entries.map { it.coin } + Network.entries.flatMap { of(it) }.map { it.coin }).asReversed()
            .associateBy { it.priceId }
    }

    /** The tokens known on [network]; none for a network without tokens. */
    fun of(network: Network): List<Token> = tokens[network].orEmpty()

    /** The token of [contract] on [network], in whatever letter case the network allows; null if it is not known. */
    fun find(network: Network, contract: String): Token? = byContract[network]?.get(key(network, contract))

    /** The coin or token whose price id is [priceId], as the first network that has it does; null if none does. */
    fun coin(priceId: String): Coin? = byPrice[priceId]

    private fun merged(listed: List<Token>): Map<Network, List<Token>> = Network.entries.associateWith { network ->
        (Tokens.of(network) + listed.filter { it.network == network }).distinctBy { key(network, it.contract) }
    }

    private companion object {
        const val CONTRACT = 0
        const val TICKER = 1
        const val PRICE_ID = 2
        const val DECIMALS = 3

        /** The tokens written in [text]; those under a network this version does not read are left out. */
        fun listed(text: String): List<Token> {
            var network: Network? = null
            return text.lineSequence().filter { it.isNotEmpty() }.mapNotNull { line ->
                if (line.startsWith("[")) {
                    network = Network.entries.firstOrNull { "[${it.name}]" == line }
                    return@mapNotNull null
                }
                network?.let { token(it, line.split("\t")) }
            }.toList()
        }

        private fun token(network: Network, cells: List<String>) = Token(
            network,
            cells[CONTRACT],
            Coin(cells[TICKER], cells[PRICE_ID], cells[DECIMALS].toInt()),
        )

        /**
         * What tells a contract from another: on an Ethereum-like network letter case only checks the typing, on TON
         * and the networks of [HexAddress] an address is written in several ways.
         */
        private fun key(network: Network, contract: String): String = when (network.kind) {
            AddressKind.EVM -> contract.lowercase(Locale.ROOT)
            AddressKind.TON -> TonAddress.parse(contract)?.raw ?: contract
            in HexAddress.KINDS -> HexAddress.short(contract)
            else -> contract
        }
    }
}
