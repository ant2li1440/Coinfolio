package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.*;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class PortfolioTest {
    private Portfolio.Purchase purchase(String coin, double quantity, double price, String date) {
        return new Portfolio.Purchase("test-id", coin, quantity, price, date);
    }

    @Test public void averageIsWeightedByQuantityAndCoinsAreSeparate() {
        List<Portfolio.Holding> holdings = Portfolio.holdings(Arrays.asList(
            purchase("bitcoin", 1, 100, "2025-01-01"),
            purchase("ethereum", 2, 30, "2025-01-02"),
            purchase("bitcoin", 3, 200, "2025-02-01")
        ));
        assertEquals(2, holdings.size());
        Portfolio.Holding btc = holdings.get(0);
        assertEquals("bitcoin", btc.coin);
        assertEquals(4, btc.quantity, 0);
        assertEquals(700, btc.cost, 0);
        assertEquals(175, btc.average, 0);
        assertEquals(300, btc.quantity * 250 - btc.cost, 0);
        assertEquals("ethereum", holdings.get(1).coin);
        assertEquals(30, holdings.get(1).average, 0);
    }

    @Test public void emptyPortfolioAndFreePurchasesAreValid() {
        assertTrue(Portfolio.holdings(Collections.emptyList()).isEmpty());
        Portfolio.Holding holding = Portfolio.holdings(Collections.singletonList(
            purchase("bitcoin", 0.00000001, 0, "2025-01-01")
        )).get(0);
        assertEquals(0, holding.cost, 0);
        assertEquals(0, holding.average, 0);
    }

    @Test public void quantityMustBePositiveFiniteAndBounded() {
        for (double q : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY, 1e16})
            rejected(purchase("bitcoin", q, 100, "2025-01-01"));
    }

    @Test public void priceMustBeNonNegativeFiniteAndBounded() {
        for (double price : new double[]{-1, Double.NaN, Double.POSITIVE_INFINITY, 1e16})
            rejected(purchase("bitcoin", 1, price, "2025-01-01"));
    }

    @Test public void validatesCalendarNotJustDateShape() {
        for (String date : new String[]{null, "", "2025-2-01", "2025-02-29", "2024-02-30", "2025-13-01", "0000-01-01", LocalDate.now().plusDays(1).toString()})
            rejected(purchase("bitcoin", 1, 100, date));
        Portfolio.validate(purchase("bitcoin", 1, 100, "2024-02-29"));
        Portfolio.validate(purchase("bitcoin", 1, 100, LocalDate.now().toString()));
    }

    @Test public void dynamicIdsHaveFallbackButUnsafeIdsAreRejected() {
        Portfolio.validate(purchase("custom-coin.v2_1", 1, 100, "2025-01-01"));
        Portfolio.Asset custom = Portfolio.asset("custom-coin.v2_1");
        assertEquals("custom-coin.v2_1", custom.id);
        assertEquals("CUSTOM-COIN.V2_1", custom.symbol);
        assertEquals("◈", custom.glyph);
        for (String id : new String[]{null, "", "-coin", "Bitcoin", "coin/other", "coin?key=1", "coin name", repeat('a', 129)}) {
            rejected(purchase(id, 1, 100, "2025-01-01"));
            assertNull(Portfolio.asset(id));
        }
        assertTrue(Portfolio.validCoinId(repeat('a', 128)));
        rejected(null);
        assertEquals(20, Portfolio.ASSETS.size());
    }

    @Test public void actualInvestmentControlsBreakEvenAndProfitIndependentlyOfTradePrices() {
        List<Portfolio.Holding> holdings = Portfolio.holdings(Arrays.asList(
            new Portfolio.Purchase("1", "bitcoin", 1, 100, "2025-01-01", 110),
            new Portfolio.Purchase("2", "bitcoin", 3, 200, "2025-02-01", 630),
            new Portfolio.Purchase("3", "ethereum", 2, 30, "2025-02-01", 65)
        ));
        Portfolio.Holding btc = holdings.get(0);
        assertEquals(740, btc.cost, 0);
        assertEquals(185, btc.average, 0);
        assertEquals(175, btc.tradeAverage, 0);
        assertEquals(260, btc.quantity * 250 - btc.cost, 0);
        assertEquals(0, btc.quantity * btc.average - btc.cost, 0);
        double invested = 0, currentValue = 0;
        for (Portfolio.Holding holding : holdings) {
            invested += holding.cost;
            currentValue += holding.quantity * (holding.coin.equals("bitcoin") ? 250 : 40);
        }
        assertEquals(805, invested, 0);
        assertEquals(275, currentValue - invested, 0);
    }

    @Test public void legacyConstructorsAndExplicitZeroAmountRemainValid() {
        Portfolio.Purchase legacy = purchase("bitcoin", 2, 100, "2025-01-01");
        assertEquals(200, legacy.invested, 0);
        Portfolio.Holding oldHolding = new Portfolio.Holding("bitcoin", 2, 200);
        assertEquals(100, oldHolding.average, 0);
        assertEquals(100, oldHolding.tradeAverage, 0);
        Portfolio.Holding free = Portfolio.holdings(Collections.singletonList(
            new Portfolio.Purchase("1", "bitcoin", 2, 100, "2025-01-01", 0)
        )).get(0);
        assertEquals(0, free.cost, 0);
        assertEquals(0, free.average, 0);
        assertEquals(100, free.tradeAverage, 0);
    }

    @Test public void actualInvestmentMustBeFiniteNonNegativeAndBounded() {
        for (double amount : new double[]{-1, Double.NaN, Double.POSITIVE_INFINITY, 1e31})
            rejected(new Portfolio.Purchase("1", "bitcoin", 1, 100, "2025-01-01", amount));
        Portfolio.validate(new Portfolio.Purchase("1", "bitcoin", 1, 100, "2025-01-01", 1e30));
    }

    @Test public void dayFirstDatesRoundTripStrictlyWithoutChangingStorageFormat() {
        assertEquals("29-02-2024", Portfolio.displayDate("2024-02-29"));
        assertEquals("2024-02-29", Portfolio.parseDisplayDate("29-02-2024"));
        assertEquals("2025-12-01", Portfolio.parseDisplayDate("01-12-2025"));
        for (String value : new String[]{null, "", "29-02-2025", "31-04-2025", "1-02-2025", "2025-02-01", "01-01-0000"}) {
            try {
                Portfolio.parseDisplayDate(value);
                fail("Expected invalid displayed date to be rejected");
            } catch (IllegalArgumentException expected) { }
        }
    }

    @Test public void customMetadataHasBoundedNamesAndSymbols() {
        Portfolio.validateAsset(new Portfolio.Asset("custom-token", "TKN", "Custom Token", "◈"));
        for (Portfolio.Asset asset : new Portfolio.Asset[]{
                null,
                new Portfolio.Asset("Invalid ID", "TKN", "Token", "◈"),
                new Portfolio.Asset("coin", " ", "Token", "◈"),
                new Portfolio.Asset("coin", repeat('X', 25), "Token", "◈"),
                new Portfolio.Asset("coin", "TKN", "  ", "◈"),
                new Portfolio.Asset("coin", "TKN", repeat('X', 101), "◈")}) {
            try {
                Portfolio.validateAsset(asset);
                fail("Expected invalid asset metadata to be rejected");
            } catch (IllegalArgumentException expected) { }
        }
    }

    @Test public void coinFeesReduceNetBalanceButPreserveInvestedAndTradeAverage() {
        List<Portfolio.Purchase> purchases = Arrays.asList(
            new Portfolio.Purchase("1", "dydx-chain", 6.2, 3.1, "2025-01-01", 20),
            new Portfolio.Purchase("2", "dydx-chain", 12, 2.7, "2025-01-02", 33));
        Portfolio.Holding before = Portfolio.holdings(purchases).get(0);
        Portfolio.Holding after = Portfolio.holdings(purchases, Collections.singletonList(
            operation("fee", "dydx-chain", "fee", -1.5))).get(0);
        assertEquals(18.2, after.purchasedQuantity, 1e-12);
        assertEquals(1.5, after.feeQuantity, 0);
        assertEquals(16.7, after.quantity, 1e-12);
        assertEquals(53, after.cost, 0);
        assertEquals(before.tradeAverage, after.tradeAverage, 0);
        assertEquals(53 / 16.7, after.average, 1e-12);
        assertTrue(after.balanceValid);
    }

    @Test public void fullFeeKeepsSunkCostAndRemovesBreakEven() {
        List<Portfolio.Purchase> purchases = Collections.singletonList(
            new Portfolio.Purchase("1", "bitcoin", 2, 10, "2025-01-01", 23));
        Portfolio.Holding holding = Portfolio.holdings(purchases, Collections.singletonList(
            operation("fee", "bitcoin", "fee", -2))).get(0);
        assertEquals(0, holding.quantity, 0);
        assertEquals(23, holding.cost, 0);
        assertEquals(10, holding.tradeAverage, 0);
        assertTrue(Double.isNaN(holding.average));
        assertTrue(holding.balanceValid);
    }

    @Test public void signedAdjustmentsAndOperationOnlyCoinsDoNotChangeCost() {
        List<Portfolio.Holding> holdings = Portfolio.holdings(Collections.emptyList(), Arrays.asList(
            operation("incoming", "custom-token", "adjustment", 5),
            operation("correction", "custom-token", "adjustment", -2),
            operation("fee", "custom-token", "fee", -1),
            operation("other", "other-token", "adjustment", 1)));
        Portfolio.Holding custom = holdings.get(0);
        assertEquals(0, custom.purchasedQuantity, 0);
        assertEquals(3, custom.adjustmentQuantity, 0);
        assertEquals(1, custom.feeQuantity, 0);
        assertEquals(2, custom.quantity, 0);
        assertEquals(0, custom.cost, 0);
        assertEquals(0, custom.average, 0);
        assertTrue(Double.isNaN(custom.tradeAverage));
        assertEquals("other-token", holdings.get(1).coin);
    }

    @Test public void otherTokenFeesOnlyAffectTheCoinUsedForTheFee() {
        List<Portfolio.Holding> holdings = Portfolio.holdings(Arrays.asList(
            new Portfolio.Purchase("1", "dydx-chain", 10, 2, "2025-01-01", 23),
            new Portfolio.Purchase("2", "ethereum", 1, 100, "2025-01-01", 100)),
            Collections.singletonList(operation("gas", "ethereum", "fee", -0.1)));
        assertEquals(10, holdings.get(0).quantity, 0);
        assertEquals(23, holdings.get(0).cost, 0);
        assertEquals(0.9, holdings.get(1).quantity, 1e-12);
        assertEquals(100, holdings.get(1).cost, 0);
    }

    @Test public void negativeBalancesAreRetainedAndWriteGuardRejectsThem() {
        List<Portfolio.Purchase> purchases = Collections.singletonList(
            new Portfolio.Purchase("1", "bitcoin", 2, 10, "2025-01-01", 23));
        List<Portfolio.BalanceOperation> operations = Collections.singletonList(
            operation("overdraw", "bitcoin", "fee", -3));
        Portfolio.Holding holding = Portfolio.holdings(purchases, operations).get(0);
        assertEquals(-1, holding.quantity, 0);
        assertFalse(holding.balanceValid);
        assertEquals(23, holding.cost, 0);
        assertTrue(Double.isNaN(holding.average));
        try {
            Portfolio.requireNonNegativeBalances(purchases, operations);
            fail("Expected an overdrawn balance to be rejected");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void numericalDustIsZeroButSmallGenuineBalancesSurvive() {
        Portfolio.Holding dust = Portfolio.holdings(Arrays.asList(
            new Portfolio.Purchase("1", "bitcoin", 0.1, 1, "2025-01-01"),
            new Portfolio.Purchase("2", "bitcoin", 0.2, 1, "2025-01-01")),
            Collections.singletonList(operation("fee", "bitcoin", "fee", -0.3))).get(0);
        assertEquals(0, dust.quantity, 0);
        assertTrue(dust.balanceValid);
        assertTrue(Double.isNaN(dust.average));
        Portfolio.Holding tiny = Portfolio.holdings(Collections.singletonList(
            new Portfolio.Purchase("tiny", "bitcoin", 1e-20, 1, "2025-01-01"))).get(0);
        assertEquals(1e-20, tiny.quantity, 0);
        Portfolio.Holding overflow = new Portfolio.Holding("bitcoin", Double.MIN_VALUE, 1, 1);
        assertTrue(Double.isNaN(overflow.average));
        assertTrue(Double.isNaN(overflow.tradeAverage));
    }

    @Test public void malformedBalanceOperationsAreRejected() {
        for (String type : new String[]{null, "", "sale", "Fee"})
            rejectedOperation(operation("bad", "bitcoin", type, -1));
        for (double quantity : new double[]{0, -0.0, 1, Double.NaN, Double.NEGATIVE_INFINITY, -1e16})
            rejectedOperation(operation("bad", "bitcoin", "fee", quantity));
        for (double quantity : new double[]{0, -0.0, Double.NaN, Double.POSITIVE_INFINITY, -1e16, 1e16})
            rejectedOperation(operation("bad", "bitcoin", "adjustment", quantity));
        rejectedOperation(new Portfolio.BalanceOperation("bad", "bitcoin", "fee", -1, "2025-02-29", ""));
        rejectedOperation(new Portfolio.BalanceOperation("bad", "bitcoin", "fee", -1, LocalDate.now().plusDays(1).toString(), ""));
        rejectedOperation(new Portfolio.BalanceOperation("bad", "bitcoin", "fee", -1, "2025-01-01", null));
        rejectedOperation(new Portfolio.BalanceOperation("bad", "bitcoin", "fee", -1, "2025-01-01", repeat('X', 501)));
        rejectedOperation(null);
        Portfolio.validate(operation("valid", "bitcoin", "fee", -1e15));
        Portfolio.validate(operation("valid", "bitcoin", "adjustment", 1e15));
    }

    @Test public void exactDecimalNetPreservesRealRemaindersAcrossLargeCancellations() {
        List<Portfolio.Purchase> small = Collections.singletonList(
            new Portfolio.Purchase("small", "bitcoin", 0.1, 100, "2025-01-01", 10));
        List<Portfolio.BalanceOperation> canceled = Arrays.asList(
            operation("positive", "bitcoin", "adjustment", 1e15),
            operation("negative", "bitcoin", "adjustment", -1e15));
        Portfolio.Holding holding = Portfolio.holdings(small, canceled).get(0);
        assertEquals(0.1, holding.quantity, 0);
        assertTrue(holding.balanceValid);
        assertEquals(100, holding.average, 0);
        Portfolio.Holding large = Portfolio.holdings(Collections.singletonList(
            new Portfolio.Purchase("large", "bitcoin", 1e15, 0, "2025-01-01", 10)),
            Collections.singletonList(operation("almost-all", "bitcoin", "fee", -999999999999999.9))).get(0);
        assertEquals(0.1, large.quantity, 0);
        assertEquals(100, large.average, 0);
    }

    @Test public void smallNegativeRemaindersAreNeverHiddenByLargeHistory() {
        List<Portfolio.Purchase> purchases = Collections.singletonList(
            new Portfolio.Purchase("small", "bitcoin", 0.1, 100, "2025-01-01", 10));
        List<Portfolio.BalanceOperation> operations = Arrays.asList(
            operation("positive", "bitcoin", "adjustment", 1e15),
            operation("negative", "bitcoin", "adjustment", -1e15),
            operation("fee", "bitcoin", "fee", -0.2));
        Portfolio.Holding holding = Portfolio.holdings(purchases, operations).get(0);
        assertEquals(-0.1, holding.quantity, 0);
        assertFalse(holding.balanceValid);
        assertTrue(Double.isNaN(holding.average));
    }

    @Test public void targetDifferenceUsesCanonicalDecimalValues() {
        assertEquals(-1.6, Portfolio.quantityDifference(16.6, 18.2), 0);
        assertEquals(1.6, Portfolio.quantityDifference(18.2, 16.6), 0);
        assertEquals(0, Portfolio.quantityDifference(16.6, 16.6), 0);
        try {
            Portfolio.quantityDifference(Double.NaN, 1);
            fail("Expected an invalid correction amount to be rejected");
        } catch (IllegalArgumentException expected) { }
    }

    private static Portfolio.BalanceOperation operation(String id, String coin, String type, double quantity) {
        return new Portfolio.BalanceOperation(id, coin, type, quantity, "2025-01-01", "");
    }

    private static void rejectedOperation(Portfolio.BalanceOperation operation) {
        try {
            Portfolio.validate(operation);
            fail("Expected invalid operation to be rejected");
        } catch (IllegalArgumentException expected) {
            assertFalse(expected.getMessage().isEmpty());
        }
    }

    private static String repeat(char c, int count) {
        char[] value = new char[count];
        java.util.Arrays.fill(value, c);
        return new String(value);
    }

    private void rejected(Portfolio.Purchase purchase) {
        try {
            Portfolio.validate(purchase);
            fail("Expected invalid purchase to be rejected");
        } catch (IllegalArgumentException expected) {
            assertFalse(expected.getMessage().isEmpty());
        }
    }
}
