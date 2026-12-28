package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.io.InterruptedIOException
import java.math.BigDecimal
import java.math.BigInteger

/**
 * Reads what a Bitcoin or Litecoin account holds: works out its addresses from its key on this phone and asks the
 * explorer about each, one after another; the key itself is not sent. Wallets give out a new address for every
 * payment, in order, so the last one is found when [GAP] in a row were never used (BIP-44, as wallets themselves
 * restore an account).
 */
internal class AccountReader(private val explorer: BitcoinReader) {
    /** What [key]'s account holds on [network], and its addresses that were ever paid to. */
    fun read(network: Network, key: AccountKey): NetworkReading.Read {
        val found = likeliest(network, key).firstNotNullOfOrNull { script ->
            branch(network, key, script, change = false).takeIf { it.isNotEmpty() }
                ?.let { it + branch(network, key, script, change = true) }
        }.orEmpty()
        val units = found.values.fold(BigInteger.ZERO, BigInteger::add)
        val holding = Holding(network.coin, BigDecimal(units, network.coin.decimals))
        return NetworkReading.Read(network, listOf(holding), used = found.keys.toList())
    }

    /**
     * The ways the account may write its addresses; when its key does not tell, those whose very first address was
     * paid to come before the others, so that the right one is found without asking about all.
     */
    private fun likeliest(network: Network, key: AccountKey): List<Script> {
        val scripts = key.scripts
        if (scripts.size == 1) return scripts
        val first = key.branch(change = false).child(0)
        val (paid, others) = scripts.partition { sums(network, key.address(it, first)).used }
        return paid + others
    }

    /** The units at each address of the branch that was ever paid to, written as [script]. */
    private fun branch(network: Network, key: AccountKey, script: Script, change: Boolean): Map<String, BigInteger> {
        val branch = key.branch(change)
        val found = LinkedHashMap<String, BigInteger>()
        var index = 0
        var unused = 0
        while (unused < GAP) {
            if (index == MOST) throw IOException("The account has more than $MOST addresses")
            val address = key.address(script, branch.child(index++))
            val sums = sums(network, address)
            if (sums.used) found[address] = sums.units
            unused = if (sums.used) 0 else unused + 1
        }
        return found
    }

    /** The sums of [address]; an account is many questions, and none is asked once the refresh was cancelled. */
    private fun sums(network: Network, address: String): BitcoinReader.Sums {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Cancelled")
        return explorer.sums(network, address)
    }

    companion object {
        /** How many unused addresses in a row end an account. */
        const val GAP = 20

        /** The most addresses of a branch that are asked about. */
        const val MOST = 1000
    }
}
