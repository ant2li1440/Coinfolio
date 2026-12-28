package com.coinfolio.portfolio.data.wallets

import java.io.IOException

/**
 * Reads what a followed address holds on every network of its kind: Bitcoin for a Bitcoin address, Ethereum and the
 * networks like it for an Ethereum-like one, Solana for a Solana one, with the tokens the catalogue knows. Each
 * network is read on its own, one after another: a node that cannot be read is told as that network's failure and
 * does not hide what the others showed. The reading is dated by [clock] once every network has answered.
 */
class AddressReader(
    transport: WalletTransport,
    catalogue: TokenCatalogue,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val bitcoin = BitcoinReader(transport)
    private val evm = EvmReader(transport, catalogue)
    private val solana = SolanaReader(transport, catalogue)

    /** What [address] holds on each network of its kind, in the order of [Network]. Blocks until all have answered. */
    fun read(address: FollowedAddress): AddressReading {
        val networks = Network.entries.filter { it.kind == address.kind }.map { read(it, address.address) }
        return AddressReading(clock(), networks)
    }

    private fun read(network: Network, address: String): NetworkReading = try {
        when (network.kind) {
            AddressKind.BITCOIN -> NetworkReading.Read(network, listOf(bitcoin.read(address)))
            AddressKind.EVM -> NetworkReading.Read(network, evm.read(network, address))
            AddressKind.SOLANA -> solana.read(address)
        }
    } catch (failure: IOException) {
        NetworkReading.Failed(network, failure.message ?: failure.javaClass.simpleName)
    }
}
