package com.coinfolio.portfolio.data.wallets.moves

import com.coinfolio.portfolio.data.wallets.AccountKey
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.TokenCatalogue
import com.coinfolio.portfolio.data.wallets.WalletTransport

/** The last transactions of an address on one network, whatever their order. */
internal fun interface MoveSource {
    /** Blocks; an [java.io.IOException] when the network's service does not answer, or not with sense. */
    fun transactions(address: String): List<Transaction>
}

/**
 * Reads the last transactions of a followed address where the network has a public service that tells them to anyone,
 * without a key: as many as it tells at once, a few dozen. The Ethereum-like networks, Aptos and Starknet have none,
 * and an account's key would take a question for each of its addresses: what changed there is seen by the balances
 * alone ([seenMoves]).
 */
class MoveReader(transport: WalletTransport, private val catalogue: TokenCatalogue) : MoveTeller {
    private val sources: Map<Network, MoveSource> = mapOf(
        Network.BITCOIN to ExplorerMoves(transport, Network.BITCOIN),
        Network.LITECOIN to ExplorerMoves(transport, Network.LITECOIN),
        Network.DOGECOIN to DogecoinMoves(transport),
        Network.SOLANA to SolanaMoves(transport),
        Network.TRON to TronMoves(transport),
        Network.XRP to XrpMoves(transport),
        Network.TON to TonMoves(transport),
        Network.CARDANO to CardanoMoves(transport),
        Network.SUI to SuiMoves(transport),
    )

    override fun reads(address: FollowedAddress): Boolean = network(address) != null

    override fun read(address: FollowedAddress): List<WalletMove> {
        val network = network(address) ?: return emptyList()
        return sources.getValue(network).transactions(address.address)
            .flatMap { it.moves(network, catalogue) }.sortedByDescending { it.time }
    }

    private fun network(address: FollowedAddress): Network? = Network.of(address.kind).singleOrNull()
        ?.takeIf { it in sources && AccountKey.parse(address.address) == null }
}
