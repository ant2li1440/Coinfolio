package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.wallets.AccountKey
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.WalletTransport
import java.io.IOException

/** Finds the collectibles of an address ([NftReader]; tests put their own in its place). */
interface NftSource {
    /** Whether the network of [address] tells its collectibles at all. */
    fun reads(address: FollowedAddress): Boolean

    /** Those of [address]. Blocks; an [IOException] when they cannot be told now. */
    fun read(address: FollowedAddress): NftFinds
}

/** Finds the collectibles of an address on one network. */
internal fun interface NetworkNfts {
    fun read(address: String): NftFinds
}

/**
 * What [read] finds, telling whether there may be more. When it fails after it has found something, that is kept: no
 * sum is made of the items, so a part of them is of use.
 */
internal inline fun finds(read: (MutableList<Nft>) -> Boolean): NftFinds {
    val found = mutableListOf<Nft>()
    val more = try {
        read(found)
    } catch (e: IOException) {
        if (found.isEmpty()) throw e
        true
    }
    return NftFinds(found, more)
}

/**
 * Reads the collectibles of a followed address where the network has a public service that tells them to anyone,
 * without a key. The Ethereum-like networks, Starknet, Tron and TON have none that may be used so.
 */
class NftReader(transport: WalletTransport) : NftSource {
    private val sources: Map<Network, NetworkNfts> = mapOf(
        Network.SOLANA to SolanaNfts(transport),
        Network.SUI to SuiNfts(transport),
        Network.APTOS to AptosNfts(transport),
        Network.CARDANO to CardanoNfts(transport),
        Network.XRP to XrpNfts(transport),
    )

    override fun reads(address: FollowedAddress): Boolean = network(address) != null

    override fun read(address: FollowedAddress): NftFinds {
        val network = network(address) ?: return NftFinds(emptyList())
        return sources.getValue(network).read(address.address)
    }

    private fun network(address: FollowedAddress): Network? = Network.of(address.kind).singleOrNull()
        ?.takeIf { it in sources && AccountKey.parse(address.address) == null }

    companion object {
        /** The most items read of one address: a page shows no more with any use. */
        const val MOST = 200

        /** The largest answer taken, in bytes: a stranger may send an item that holds a whole picture in its texts. */
        const val ANSWER_BYTES = 2 * 1024 * 1024
    }
}
