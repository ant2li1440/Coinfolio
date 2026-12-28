package com.coinfolio.portfolio.data

import kotlin.math.abs

/**
 * A followed address of a wallet counted in a portfolio, as the records of the portfolio's exchanges need it
 * ([PortfolioLedger]): the [marks] of the addresses coins are sent to (one, or all those of an account), the coins its
 * owner [left] out of the portfolio, by coin id, and what was [seen] there each time it was read (its assets are coin
 * ids).
 */
class OwnAddress(val marks: Set<String>, val left: Set<String>, val seen: ExchangeHistory)

/** Where the coins of a transfer went, or came from, when it was within one portfolio. */
internal sealed interface OwnMove {
    /** Withdrawn to one of the wallets. */
    data object ToWallet : OwnMove

    /** Sent to another exchange of the portfolio, or to another account of it: [pair] is the deposit there. */
    class ToExchange(val pair: ExchangeTransfer) : OwnMove

    /** Deposited from the portfolio's exchange that made the withdrawal [pair]. */
    class FromExchange(val pair: ExchangeTransfer) : OwnMove

    /** Deposited from one of the wallets. */
    data object FromWallet : OwnMove

    /** A deposit the exchange does not tell the sender of: the wallets show whether it was one of them. */
    data object Unsaid : OwnMove
}

/**
 * Finds, among the transfers of a portfolio's exchanges in one coin, those that never left the portfolio: a
 * withdrawal and a deposit that are the same transaction, a withdrawal to an address of its wallets, and a deposit
 * from one. Such a transfer is neither a sale nor a purchase, whatever the exchanges' balances look like.
 */
internal object OwnMoves {
    /** Two amounts this near, as a part of the larger, are one, rounded by one of the exchanges. */
    private const val ROUNDING = 1e-6

    /** What each of [transfers], all of [coin], was within the portfolio with [wallets]; the others are left out. */
    fun of(coin: String, transfers: List<ExchangeTransfer>, wallets: List<OwnAddress>): Map<ExchangeTransfer, OwnMove> {
        val (incoming, outgoing) = transfers.sortedBy { it.time }.partition { it.incoming }
        val moves = LinkedHashMap<ExchangeTransfer, OwnMove>()
        for (deposit in incoming) {
            val pair = outgoing.firstOrNull { it !in moves && same(it, deposit) } ?: continue
            moves[pair] = OwnMove.ToExchange(deposit)
            moves[deposit] = OwnMove.FromExchange(pair)
        }
        val counted = wallets.filter { coin !in it.left }
        val own = counted.flatMapTo(HashSet<String?>()) { it.marks }
        for (withdrawal in outgoing) {
            if (withdrawal !in moves && withdrawal.mark.address in own) moves[withdrawal] = OwnMove.ToWallet
        }
        for (deposit in incoming.filter { it !in moves }) {
            when {
                deposit.mark.address in own -> moves[deposit] = OwnMove.FromWallet
                deposit.mark.address == null && counted.isNotEmpty() -> moves[deposit] = OwnMove.Unsaid
            }
        }
        return moves
    }

    /** Several withdrawals may be one transaction: the amount tells them apart. */
    private fun same(withdrawal: ExchangeTransfer, deposit: ExchangeTransfer) =
        withdrawal.mark.tx != null && withdrawal.mark.tx == deposit.mark.tx &&
            abs(withdrawal.quantity - deposit.quantity) <= withdrawal.quantity * ROUNDING
}
