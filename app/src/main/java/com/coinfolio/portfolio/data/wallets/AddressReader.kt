package com.coinfolio.portfolio.data.wallets

import java.io.IOException

/**
 * Reads what a followed address holds on every network of its kind: Bitcoin for a Bitcoin address, Ethereum,
 * Arbitrum, Base and BNB Smart Chain for an Ethereum-like one, Solana for a Solana one. Each network is read on its
 * own, one after another: a node that cannot be read is told as that network's failure and does not hide what the
 * others showed. The reading is dated by [clock] once every network has answered.
 */
class AddressReader(transport: WalletTransport, private val clock: () -> Long = System::currentTimeMillis) {
    private val bitcoin = BitcoinReader(transport)
    private val evm = EvmReader(transport)
    private val solana = SolanaReader(transport)

    /** What [address] holds on each network of its kind, in the order of [Network]. Blocks until all have answered. */
    fun read(address: FollowedAddress): AddressReading {
        val networks = Network.entries.filter { it.kind == address.kind }.map { read(it, address.address) }
        return AddressReading(clock(), networks)
    }

    private fun read(network: Network, address: String): NetworkReading = try {
        NetworkReading.Read(network, holdings(network, address))
    } catch (failure: IOException) {
        NetworkReading.Failed(network, failure.message ?: failure.javaClass.simpleName)
    }

    private fun holdings(network: Network, address: String): List<Holding> = when (network.kind) {
        AddressKind.BITCOIN -> listOf(bitcoin.read(address))
        AddressKind.EVM -> evm.read(network, address)
        AddressKind.SOLANA -> solana.read(address)
    }
}
