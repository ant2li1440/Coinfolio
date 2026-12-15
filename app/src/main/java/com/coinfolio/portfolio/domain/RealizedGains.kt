package com.coinfolio.portfolio.domain

/** Which coins a sale takes: the oldest first, the newest first, or a share of all at their average cost. */
enum class CostMethod { FIFO, LIFO, AVERAGE }

/**
 * What sales realised and what income came, in USD, for a report: each sale (the coin given in a swap too, at the
 * value the swap was saved with) with what it brought, what its coins cost and the gain, and each income at its
 * value on the day it came. Only a calculation, no advice. The app's own figures stay at the average cost.
 *
 * Coins paid as fees and coins written off by an adjustment leave every open lot in proportion and their cost stays
 * with the coins left, as the app counts them; coins added by an adjustment are a lot that cost nothing. AVERAGE
 * counts with the app's own totals (CoinTotals), so its gains are the app's realised result without the income.
 */
class RealizedGains private constructor(val sales: List<Sale>, val incomes: List<Income>) {
    /** A sale of [quantity] coins on [date] that brought [proceeds] and took coins that cost [cost]. */
    class Sale(
        val id: String,
        val coin: String,
        val date: String,
        val quantity: Double,
        val proceeds: Double,
        val cost: Double,
    ) {
        val gain: Double get() = proceeds - cost
    }

    /** Coins received on [date] (staking, an airdrop): their [value] then is income and their cost. */
    class Income(val id: String, val coin: String, val date: String, val quantity: Double, val value: Double)

    val proceeds: Double = sales.sumOf { it.proceeds }
    val cost: Double = sales.sumOf { it.cost }
    val gain: Double get() = proceeds - cost
    val income: Double = incomes.sumOf { it.value }

    /** The sales and income of the calendar [year]; the coins they took keep the cost they had before it. */
    fun inYear(year: Int): RealizedGains {
        val prefix = "$year-"
        return RealizedGains(sales.filter { it.date.startsWith(prefix) }, incomes.filter { it.date.startsWith(prefix) })
    }

    /** The open lots of one coin for FIFO or LIFO: quantity and cost of each, oldest first. */
    private class Lots(private val newestFirst: Boolean) {
        private val open = ArrayList<DoubleArray>()

        fun add(quantity: Double, cost: Double) {
            open += doubleArrayOf(quantity, cost)
        }

        /** [removed] coins leave every lot in proportion; the lots keep their cost. */
        fun shrink(removed: Double) {
            val held = open.sumOf { it[QUANTITY] }
            if (held <= 0) return
            val kept = ((held - removed) / held).coerceAtLeast(0.0)
            for (lot in open) lot[QUANTITY] *= kept
        }

        /** Takes [quantity] coins from the lots in the method's order; the cost of the coins taken. */
        fun take(quantity: Double): Double {
            var left = quantity
            var taken = 0.0
            val order = if (newestFirst) open.indices.reversed() else open.indices
            for (i in order) {
                val lot = open[i]
                val part = minOf(left, lot[QUANTITY])
                if (part <= 0) continue
                if (part >= lot[QUANTITY]) {
                    taken += lot[COST]
                    lot[QUANTITY] = 0.0
                    lot[COST] = 0.0
                } else {
                    val cost = lot[COST] * part / lot[QUANTITY]
                    lot[QUANTITY] -= part
                    lot[COST] -= cost
                    taken += cost
                }
                left -= part
            }
            open.removeAll { it[QUANTITY] <= 0 && it[COST] <= 0 }
            return taken
        }
    }

    /** Counts one coin's events, in the ledger's order, by [method]. */
    private class Coin(private val method: CostMethod) {
        private val totals = CoinTotals()
        private val lots = Lots(method == CostMethod.LIFO)

        fun add(purchase: Portfolio.Purchase) {
            totals.add(purchase)
            lots.add(purchase.quantity, purchase.invested)
        }

        /** The cost of the coins a sale takes; null for any other operation. */
        fun add(operation: Portfolio.BalanceOperation): Double? {
            val before = if (operation.isSale && method == CostMethod.AVERAGE) totals.holding("").realized else 0.0
            totals.add(operation)
            return when {
                operation.isSale && method == CostMethod.AVERAGE ->
                    operation.proceeds - (totals.holding("").realized - before)
                operation.isSale -> lots.take(operation.soldQuantity())
                else -> {
                    if (operation.isIncome) {
                        lots.add(operation.quantity, operation.proceeds)
                    } else if (operation.quantity > 0) {
                        lots.add(operation.quantity, 0.0)
                    } else {
                        lots.shrink(-operation.quantity)
                    }
                    null
                }
            }
        }
    }

    companion object {
        private const val QUANTITY = 0
        private const val COST = 1

        /** Same day: purchases and income, then fees and adjustments, then sales, as the app orders them. */
        private fun rank(event: Any): Int = when {
            event is Portfolio.BalanceOperation && event.isSale -> 2
            event is Portfolio.BalanceOperation && !event.isIncome -> 1
            else -> 0
        }

        private fun date(event: Any): String =
            if (event is Portfolio.Purchase) event.date else (event as Portfolio.BalanceOperation).date

        /** Every sale and income of [purchases] and [operations], the coins each sale takes chosen by [method]. */
        @JvmStatic
        fun count(
            purchases: List<Portfolio.Purchase>,
            operations: List<Portfolio.BalanceOperation>,
            method: CostMethod,
        ): RealizedGains {
            val events = (purchases + operations).sortedWith(compareBy<Any>({ date(it) }, { rank(it) }))
            val coins = HashMap<String, Coin>()
            val sales = ArrayList<Sale>()
            val incomes = ArrayList<Income>()
            for (event in events) {
                if (event is Portfolio.Purchase) {
                    coins.getOrPut(event.coin) { Coin(method) }.add(event)
                    continue
                }
                val operation = event as Portfolio.BalanceOperation
                val cost = coins.getOrPut(operation.coin) { Coin(method) }.add(operation)
                if (cost != null) {
                    sales += Sale(
                        operation.id, operation.coin, operation.date, operation.soldQuantity(), operation.proceeds,
                        cost,
                    )
                } else if (operation.isIncome) {
                    incomes += Income(
                        operation.id, operation.coin, operation.date, operation.quantity, operation.proceeds,
                    )
                }
            }
            return RealizedGains(sales, incomes)
        }
    }
}
