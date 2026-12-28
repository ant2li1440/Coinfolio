package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.math.BigDecimal

/**
 * [amount] of a network's own coin that an address staked there, and how it stands ([kind]). Each of the rest is null
 * where the network does not tell: the address of the validator or pool ([place]), when the coins come back ([until],
 * milliseconds since 1970), and how much of [amount] are rewards ready to be taken ([reward]).
 */
data class StakedPart(
    val amount: BigDecimal,
    val kind: EarnKind,
    val place: String? = null,
    val until: Long? = null,
    val reward: BigDecimal? = null,
)

/**
 * What an address staked on a network: its [parts]. [over] is true where these coins are over the network's holdings
 * and must be added to them; elsewhere the holdings have them, and the parts only tell which they are. When the parts
 * could not be read, [failure] says why, and they are those of the reading before, made at [at] (0 for never).
 */
data class StakeReading(
    val parts: List<StakedPart>,
    val over: Boolean,
    val failure: String? = null,
    val at: Long = 0,
) {
    /** This reading, or, if it failed, with what [before], made at [read], knew of the parts. */
    fun after(before: StakeReading?, read: Long): StakeReading = when {
        failure == null || at > 0 -> this
        before == null -> copy(at = read)
        else -> copy(parts = before.parts, at = if (before.failure == null) read else before.at)
    }

    companion object {
        /** The parts alike in all but the amount as one, those of nothing left out; null when there are none. */
        fun of(parts: List<StakedPart>, over: Boolean): StakeReading? = parts.filter { it.amount.signum() > 0 }
            .groupBy { it.copy(amount = BigDecimal.ZERO) }.values
            .map { alike -> alike.first().copy(amount = alike.fold(BigDecimal.ZERO) { sum, one -> sum + one.amount }) }
            .takeIf { it.isNotEmpty() }?.let { StakeReading(it, over) }
    }
}

/** These holdings of [network] with the coins of [stakes] that are over them. */
internal fun List<Holding>.with(stakes: StakeReading?, network: Network): List<Holding> {
    if (stakes == null || !stakes.over || stakes.parts.isEmpty()) return this
    val staked = stakes.parts.fold(BigDecimal.ZERO) { sum, part -> sum + part.amount }
    return map { if (it.contract == null && it.coin == network.coin) it.copy(amount = it.amount + staked) else it }
}
