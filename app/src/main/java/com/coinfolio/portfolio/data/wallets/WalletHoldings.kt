package com.coinfolio.portfolio.data.wallets

import java.math.BigDecimal

/**
 * A coin a wallet holds on one network, all its addresses together: the network's own coin, or the token of [contract].
 * A coin is told by its network and contract, never by its ticker: two tokens may call themselves the same.
 */
data class WalletCoin(val network: Network, val coin: Coin, val contract: String?, val amount: BigDecimal) {
    /**
     * What tells the coin from every other: its network and contract. A token read by a version that did not keep
     * contracts is told by the coin it is until it is read again, and is never taken for the network's own coin.
     */
    val key: String get() = "${network.name}:${contract ?: coin.priceId.takeIf { coin != network.coin }.orEmpty()}"

    companion object {
        /** The [key] of the own coin of [network]. */
        fun own(network: Network): String = WalletCoin(network, network.coin, null, BigDecimal.ZERO).key
    }
}

/** What an address of a wallet staked on [network], as told in the reading made at [at]. */
data class NetworkStakes(val network: Network, val reading: StakeReading, val at: Long)

/** The stakes on the network, as last known by a reading made at [at]. */
private fun NetworkReading.staked(at: Long): NetworkStakes? = stakes?.let { reading ->
    val failed = this as? NetworkReading.Failed
    val read = if (reading.failure == null) failed?.last?.at ?: at else reading.at
    NetworkStakes(network, if (failed == null) reading else reading.copy(failure = failed.message), read)
}

/** The coins held on the network, as last known. */
internal val NetworkReading.coins: List<WalletCoin>
    get() = held.map { WalletCoin(network, it.coin, it.contract, it.amount) }

/**
 * What a wallet holds: its [coins], more than nothing of each, in the order they were read; how many tokens the app
 * does not know ([unlisted]: they are not counted); the networks that did not answer last ([failed]: their coins are
 * the last known ones, if any); when its addresses were read, the one read longest ago ([readAt], null when none was);
 * whether some address of it was never read ([unread]); and which of the coins are staked ([stakes]).
 */
data class WalletHoldings(
    val coins: List<WalletCoin>,
    val unlisted: Int,
    val failed: List<NetworkReading.Failed>,
    val readAt: Long?,
    val unread: Boolean,
    val stakes: List<NetworkStakes> = emptyList(),
) {
    /** How much of the own coin of [network] is staked. */
    fun staked(network: Network): BigDecimal = stakes.filter { it.network == network }.flatMap { it.reading.parts }
        .fold(BigDecimal.ZERO) { sum, part -> sum + part.amount }

    /**
     * What the coins are worth at [prices]: null when it would say nothing, for some address or network was never read
     * and no coin held has a price.
     */
    fun worth(prices: WalletPrices?): Double? {
        val usd = prices?.usd.orEmpty()
        val priced = coins.mapNotNull { held -> usd[held.coin.priceId]?.let { it * held.amount.toDouble() } }
        val known = coins.isEmpty() && !unread && failed.none { it.last == null }
        return if (priced.isEmpty() && !known) null else priced.sum()
    }

    /** The coins held without a price in [prices], by ticker. */
    fun unpriced(prices: WalletPrices?): List<String> =
        coins.filter { prices?.usd?.containsKey(it.coin.priceId) != true }.map { it.coin.ticker }.distinct()

    companion object {
        /** What the addresses that showed [readings] hold together; null for one never read. */
        fun of(readings: List<AddressReading?>): WalletHoldings {
            val read = readings.filterNotNull()
            val networks = read.flatMap { it.networks }
            val coins = networks.flatMap { it.coins }
                .groupBy { it.key }.values
                .map { same -> same.first().copy(amount = same.fold(BigDecimal.ZERO) { sum, one -> sum + one.amount }) }
                .filter { it.amount.signum() > 0 }
            return WalletHoldings(
                coins,
                networks.filterIsInstance<NetworkReading.Read>().sumOf { it.unlisted },
                networks.filterIsInstance<NetworkReading.Failed>(),
                read.minOfOrNull { it.at },
                read.size < readings.size,
                read.flatMap { reading -> reading.networks.mapNotNull { it.staked(reading.at) } },
            )
        }
    }
}
