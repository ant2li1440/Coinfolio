package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.UserTexts
import org.junit.Assert.assertEquals
import org.junit.Test

/** A trades file's rows made into the records the ledger does not have yet. */
class TradeImportTest {
    private val bitcoin = Leg.Coin("bitcoin", "BTC")
    private val ether = Leg.Coin("ethereum", "ETH")
    private val xyz = Leg.Coin("xyz-token", "XYZ")
    private val euro = Leg.Money("EUR")
    private val empty = Ledger(emptySet(), emptySet(), emptySet())

    private val prices = DayPrices { leg, date ->
        mapOf(
            euro to "2024-03-10" to 1.1,
            bitcoin to "2024-03-10" to 60000.0,
            ether to "2024-03-10" to 3000.0,
            xyz to "2024-03-11" to 0.1,
        )[leg to date]
    }

    private fun records() = TradeRecords(TradeImport.SOURCE, "file", prices)

    private fun read(line: Int, paid: Amount, received: Amount, fee: Amount? = null, date: String = "2024-03-10") =
        FileRow.Read(line, Trade("key $line", date, paid, received, fee))

    private fun ledgerOf(plan: ImportPlan, coins: Set<String> = emptySet()) =
        Ledger(plan.purchases.map { it.id }.toSet(), plan.operations.map { it.id }.toSet(), coins)

    @Test fun recordsTheLedgerHasAreNotAddedAgain() {
        val rows = listOf(
            read(1, Amount(Leg.Usd, 600.0), Amount(bitcoin, 0.01)),
            read(2, Amount(ether, 1.0), Amount(Leg.Usd, 3000.0)),
        )
        val first = TradeImport.plan(rows, records(), empty)
        assertEquals(listOf("bitcoin"), first.purchases.map { it.coin })
        assertEquals(listOf("ethereum"), first.operations.map { it.coin })
        assertEquals(emptyList<LeftOut>(), first.leftOut)
        val again = TradeImport.plan(rows, records(), ledgerOf(first))
        assertEquals(0, again.purchases.size + again.operations.size)
        assertEquals(listOf(LeftOut.Known(1), LeftOut.Known(2)), again.leftOut)
    }

    @Test fun ofASwapOnlyTheHalfTheLedgerLacksIsAdded() {
        val rows = listOf(read(1, Amount(ether, 1.0), Amount(bitcoin, 0.05)))
        val swap = TradeImport.plan(rows, records(), empty)
        assertEquals(1, swap.purchases.size)
        assertEquals(1, swap.operations.size)
        val id = swap.purchases.single().id
        assertEquals(id, swap.operations.single().id)
        val halfThere = Ledger(setOf(id), emptySet(), emptySet())
        val rest = TradeImport.plan(rows, records(), halfThere)
        assertEquals(0, rest.purchases.size)
        assertEquals(listOf(id), rest.operations.map { it.id })
        assertEquals(emptyList<LeftOut>(), rest.leftOut)
    }

    @Test fun coinsTheUserDoesNotKeepAreAddedOnce() {
        val rows = listOf(
            read(1, Amount(Leg.Usd, 10.0), Amount(xyz, 100.0)),
            read(2, Amount(Leg.Usd, 20.0), Amount(xyz, 200.0)),
            read(3, Amount(Leg.Usd, 600.0), Amount(bitcoin, 0.01)),
            read(4, Amount(Leg.Usd, 5.0), Amount(Leg.Coin("pepe", "PEPE"), 1000.0)),
        )
        val plan = TradeImport.plan(rows, records(), Ledger(emptySet(), emptySet(), setOf("pepe")))
        val asset = plan.assets.single()
        assertEquals(listOf("xyz-token", "XYZ", "XYZ"), listOf(asset.id, asset.symbol, asset.name))
        Portfolio.validateAsset(asset)
        assertEquals(4, plan.purchases.size)
    }

    /** A coin the user found by a search keeps the name found; one the file names alone gets its symbol. */
    @Test fun aCoinAddedGetsTheNameFoundForIt() {
        val rows = listOf(
            read(1, Amount(Leg.Usd, 10.0), Amount(xyz, 100.0)),
            read(2, Amount(Leg.Usd, 5.0), Amount(Leg.Coin("abc-coin", "ABC"), 50.0)),
        )
        val plan = TradeImport.plan(rows, records(), empty, mapOf("xyz-token" to "XYZ Token", "other" to "Other"))
        assertEquals(
            listOf(listOf("xyz-token", "XYZ", "XYZ Token"), listOf("abc-coin", "ABC", "ABC")),
            plan.assets.map { listOf(it.id, it.symbol, it.name) },
        )
        plan.assets.forEach(Portfolio::validateAsset)
    }

    @Test fun aCoinOnlyPaidAFeeInIsNotAdded() {
        val rows = listOf(
            read(1, Amount(Leg.Usd, 600.0), Amount(bitcoin, 0.01), Amount(xyz, 10.0), date = "2024-03-11"),
            read(2, Amount(Leg.Usd, 600.0), Amount(bitcoin, 0.01), Amount(xyz, 10.0)),
        )
        val plan = TradeImport.plan(rows, records(), empty)
        assertEquals(emptyList<Portfolio.Asset>(), plan.assets)
        assertEquals(listOf(601.0), plan.purchases.map { it.invested })
        assertEquals(listOf(LeftOut.Unpriced(2, xyz, "2024-03-10")), plan.leftOut)
    }

    @Test fun tradesLeftOutSayWhy() {
        val skipped = FileRow.Skipped(5, RowProblem.NotATrade("Deposit"))
        val rows = listOf(
            read(1, Amount(Leg.Usd, 100.0), Amount(euro, 90.0)),
            read(2, Amount(Leg.Usd, 0.0), Amount(bitcoin, 0.01)),
            read(3, Amount(euro, 500.0), Amount(bitcoin, 0.01), date = "2024-03-11"),
            read(4, Amount(Leg.Usd, 1e20), Amount(bitcoin, 1e16)),
            skipped,
            read(6, Amount(Leg.Usd, 600.0), Amount(bitcoin, 0.01)),
            read(7, Amount(bitcoin, 1e16), Amount(Leg.Usd, 1e20)),
        )
        val plan = TradeImport.plan(rows, records(), empty)
        assertEquals(
            listOf(
                LeftOut.NoCoin(1),
                LeftOut.Invalid(2, null),
                LeftOut.Unpriced(3, euro, "2024-03-11"),
                LeftOut.Invalid(4, UserTexts.get(R.string.quantity_range)),
                LeftOut.NotATrade(5, RowProblem.NotATrade("Deposit")),
                LeftOut.Invalid(7, UserTexts.get(R.string.operation_quantity_range)),
            ),
            plan.leftOut,
        )
        assertEquals(1, plan.purchases.size)
    }

    @Test fun pricesNeededAreOfCurrenciesSwapsAndFeesInNeitherSide() {
        val rows = listOf(
            read(1, Amount(Leg.Usd, 600.0), Amount(bitcoin, 0.01), Amount(Leg.Usd, 1.0)),
            read(2, Amount(euro, 500.0), Amount(bitcoin, 0.01), Amount(euro, 1.0)),
            read(3, Amount(ether, 1.0), Amount(bitcoin, 0.05), Amount(xyz, 1.0), date = "2024-03-11"),
            read(4, Amount(bitcoin, 0.01), Amount(Leg.Usd, 600.0), Amount(bitcoin, 0.0001)),
            read(5, Amount(Leg.Usd, 100.0), Amount(euro, 90.0), date = "2024-03-12"),
            FileRow.Skipped(6, RowProblem.Empty(Role.TIME)),
            read(7, Amount(bitcoin, 0.01), Amount(euro, 550.0), Amount(Leg.Usd, 1.0), date = "2024-03-13"),
        )
        assertEquals(
            setOf(
                euro to "2024-03-10",
                ether to "2024-03-11",
                bitcoin to "2024-03-11",
                xyz to "2024-03-11",
                euro to "2024-03-13",
            ),
            TradeImport.pricesNeeded(rows),
        )
    }
}
