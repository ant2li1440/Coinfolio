package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask

/**
 * Reads what a followed address holds on every network of its kind: Ethereum and the networks like it for an
 * Ethereum-like address, the one network of its own for any other, with the tokens the catalogue knows. Each
 * network is read on its own, all at once on [threads] (one after another on the caller's thread unless given): a node
 * that cannot be read is told as that network's failure and does not hide what the others showed. The reading is dated
 * by [clock] once every network has answered.
 */
class AddressReader(
    transport: WalletTransport,
    catalogue: TokenCatalogue,
    private val threads: Executor = Executor { it.run() },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val bitcoin = BitcoinReader(transport)
    private val accounts = AccountReader(bitcoin)
    private val evm = EvmReader(transport, catalogue)
    private val solana = SolanaReader(transport, catalogue)
    private val dogecoin = DogecoinReader(transport)
    private val tron = TronReader(transport, catalogue)
    private val xrp = XrpReader(transport, catalogue)
    private val ton = TonReader(transport, catalogue)
    private val cardano = CardanoReader(transport, catalogue)
    private val sui = SuiReader(transport, catalogue)
    private val aptos = AptosReader(transport, catalogue)
    private val starknet = StarknetReader(transport, catalogue)

    /**
     * What [address] holds on each network of its kind, in the order of [Network]. Blocks until all have answered; a
     * thread interrupted meanwhile stops the reading of all.
     */
    fun read(address: FollowedAddress): AddressReading {
        val tasks = Network.of(address.kind).map { network -> FutureTask { read(network, address.address) } }
        try {
            tasks.forEach(threads::execute)
            val networks = tasks.map { it.get() }
            return AddressReading(clock(), networks)
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } finally {
            tasks.forEach { it.cancel(true) }
        }
    }

    private fun read(network: Network, address: String): NetworkReading = try {
        when (network.kind) {
            AddressKind.BITCOIN, AddressKind.LITECOIN -> bitcoin(network, address)
            AddressKind.EVM -> NetworkReading.Read(network, evm.read(network, address))
            AddressKind.SOLANA -> solana.read(address)
            AddressKind.DOGECOIN -> NetworkReading.Read(network, listOf(dogecoin.read(address)))
            AddressKind.TRON -> tron.read(address)
            AddressKind.XRP -> xrp.read(address)
            AddressKind.TON -> ton.read(address)
            AddressKind.CARDANO -> cardano.read(address)
            AddressKind.SUI -> sui.read(address)
            AddressKind.APTOS -> aptos.read(address)
            AddressKind.STARKNET -> starknet.read(address)
        }
    } catch (failure: IOException) {
        NetworkReading.Failed(network, failure.message ?: failure.javaClass.simpleName)
    }

    /** What an address, or all those of the account whose key it is, holds on Bitcoin or Litecoin. */
    private fun bitcoin(network: Network, address: String): NetworkReading {
        val account = AccountKey.parse(address)
        return if (account == null) {
            NetworkReading.Read(network, listOf(bitcoin.read(network, address)))
        } else {
            accounts.read(network, account)
        }
    }
}
