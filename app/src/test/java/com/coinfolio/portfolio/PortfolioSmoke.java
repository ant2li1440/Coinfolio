package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Standalone checks, runnable with only a JDK when Gradle dependencies are offline. */
public final class PortfolioSmoke {
    private static int checks;
    private static void equal(double expected, double actual, String label) {
        checks++;
        if (!Double.isFinite(actual) || Math.abs(expected - actual) > 1e-9)
            throw new AssertionError(label + ": expected " + expected + ", got " + actual);
    }
    private static void check(boolean condition, String label) {
        checks++;
        if (!condition) throw new AssertionError(label);
    }
    private static void rejected(Runnable operation, String label) {
        checks++;
        try { operation.run(); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid input accepted: " + label);
    }
    private static Portfolio.Purchase purchase(String id, String coin, double quantity,
                                                double price, double invested) {
        return new Portfolio.Purchase(id, coin, quantity, price, "2025-01-01", invested);
    }
    /** Runs every check below as one JUnit test (these checks were written as a main program). */
    @org.junit.Test public void allChecks() throws Exception { main(new String[0]); }

    public static void main(String[] args) {
        List<Portfolio.Holding> holdings = Portfolio.holdings(Arrays.asList(
            purchase("1", "bitcoin", 1, 100, 110),
            purchase("2", "bitcoin", 3, 200, 630),
            purchase("3", "ethereum", 2, 30, 65)
        ));
        check(holdings.size() == 2, "asset isolation");
        Portfolio.Holding btc = holdings.get(0), eth = holdings.get(1);
        equal(4, btc.quantity, "quantity");
        equal(740, btc.cost, "actual investment includes explicit amounts");
        equal(185, btc.average, "actual break-even");
        equal(175, btc.tradeAverage, "trade weighted average stays independent");
        equal(0, btc.quantity * btc.average - btc.cost, "no profit at break-even");
        equal(260, btc.quantity * 250 - btc.cost, "profit uses actual investment");
        equal(805, btc.cost + eth.cost, "overall invested");
        equal(275, btc.quantity * 250 + eth.quantity * 40 - btc.cost - eth.cost,
            "portfolio profit uses both actual amounts");
        Portfolio.Purchase legacy = new Portfolio.Purchase("old", "bitcoin", 2, 100, "2025-01-01");
        equal(200, legacy.invested, "legacy amount migration");
        equal(100, Portfolio.holdings(Collections.singletonList(legacy)).get(0).average,
            "legacy average unchanged");
        equal(100, new Portfolio.Holding("bitcoin", 2, 200).tradeAverage, "legacy holding constructor");
        Portfolio.Holding zero = Portfolio.holdings(Collections.singletonList(
            purchase("gift", "bitcoin", 2, 100, 0))).get(0);
        equal(0, zero.average, "explicit zero investment preserved");
        equal(100, zero.tradeAverage, "zero investment does not erase trade price");
        for (double value : new double[]{-1, Double.NaN, Double.POSITIVE_INFINITY, 1e31})
            rejected(() -> Portfolio.validate(purchase("x", "bitcoin", 1, 100, value)), "invested=" + value);
        Portfolio.validate(purchase("max", "bitcoin", 1, 100, 1e30));
        for (double value : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY, 1e16})
            rejected(() -> Portfolio.validate(purchase("x", "bitcoin", value, 100, 100)), "quantity=" + value);
        for (double value : new double[]{-1, Double.NaN, Double.POSITIVE_INFINITY, 1e16})
            rejected(() -> Portfolio.validate(purchase("x", "bitcoin", 1, value, 100)), "price=" + value);
        Portfolio.Asset dynamic = Portfolio.asset("custom-token.v2_1");
        check(dynamic != null && dynamic.symbol.equals("CUSTOM-TOKEN.V2_1"), "dynamic asset fallback");
        Portfolio.validate(purchase("custom", "custom-token.v2_1", 1, 10, 11));
        for (String coin : new String[]{null, "", "Bitcoin", "../coin", "coin/path", "coin?x=1", "bad coin"}) {
            rejected(() -> Portfolio.validate(purchase("x", coin, 1, 100, 100)), "coin=" + coin);
            check(Portfolio.asset(coin) == null, "invalid ID has no fallback");
        }
        Portfolio.validateAsset(new Portfolio.Asset("custom-token", "TK", "Custom Token", "◈"));
        rejected(() -> Portfolio.validateAsset(new Portfolio.Asset("custom-token", " ", "Token", "◈")), "blank symbol");
        rejected(() -> Portfolio.validateAsset(new Portfolio.Asset("custom-token", "TK", " ", "◈")), "blank name");
        check(Portfolio.displayDate("2024-02-29").equals("29-02-2024"), "day first display");
        check(Portfolio.parseDisplayDate("29-02-2024").equals("2024-02-29"), "day first parse");
        for (String date : new String[]{null, "", "29-02-2025", "31-04-2025", "1-02-2025", "2025-02-01", "01-01-0000"})
            rejected(() -> Portfolio.parseDisplayDate(date), "display date=" + date);
        for (String date : new String[]{"2025-02-29", "2024-02-30", "2025-13-01", "2025-2-01", "0000-01-01", LocalDate.now().plusDays(1).toString()})
            rejected(() -> Portfolio.validate(new Portfolio.Purchase("x", "bitcoin", 1, 100, date)), "stored date=" + date);
        check(Portfolio.holdings(Collections.emptyList()).isEmpty(), "empty portfolio");
        balanceOperationChecks();
        exactQuantityChecks();
        System.out.println("PASS: " + checks + " model checks (actual investment, averages, fees, corrections, balances, legacy data, strict dates)");
    }

    private static Portfolio.BalanceOperation operation(String id, String coin, String type,
                                                        double quantity) {
        return new Portfolio.BalanceOperation(id, coin, type, quantity, "2025-01-01", "");
    }

    private static void balanceOperationChecks() {
        final List<Portfolio.Purchase> dydx = Arrays.asList(
            purchase("dydx-1", "dydx-chain", 6.2, 3.1, 20),
            purchase("dydx-2", "dydx-chain", 12, 2.7, 33)
        );
        final Portfolio.Holding original = Portfolio.holdings(dydx).get(0);
        final Portfolio.Holding fee = Portfolio.holdings(dydx, Collections.singletonList(
            operation("fee", "dydx-chain", "fee", -1.5))).get(0);
        equal(18.2, fee.purchasedQuantity, "fees preserve bought quantity");
        equal(1.5, fee.feeQuantity, "fee shown as positive total");
        equal(16.7, fee.quantity, "6.2 + 12 - 1.5 net balance");
        equal(53, fee.cost, "fee does not rewrite invested amount");
        equal(original.tradeAverage, fee.tradeAverage, "fee does not rewrite trade average");
        equal(53 / 16.7, fee.average, "fee increases break-even on remaining coins");
        check(fee.balanceValid, "normal fee leaves valid balance");
        final Portfolio.Holding exhausted = Portfolio.holdings(dydx, Collections.singletonList(
            operation("all-fee", "dydx-chain", "fee", -18.2))).get(0);
        equal(0, exhausted.quantity, "full fee reduces balance to zero");
        equal(53, exhausted.cost, "zero balance retains sunk investment");
        equal(original.tradeAverage, exhausted.tradeAverage, "full fee keeps original trade average");
        check(Double.isNaN(exhausted.average), "zero balance has no break-even");
        check(exhausted.balanceValid, "zero balance is valid");
        final Portfolio.Holding corrected = Portfolio.holdings(dydx, Arrays.asList(
            operation("positive", "dydx-chain", "adjustment", 2),
            operation("negative", "dydx-chain", "adjustment", -0.5),
            operation("fee", "dydx-chain", "fee", -1.5))).get(0);
        equal(1.5, corrected.adjustmentQuantity, "corrections preserve signed total");
        equal(18.2, corrected.quantity, "positive and negative corrections combine with fees");
        equal(53, corrected.cost, "corrections never add invented investment");
        final List<Portfolio.BalanceOperation> overdraw = Collections.singletonList(
            operation("overdraw", "dydx-chain", "fee", -19));
        final Portfolio.Holding negative = Portfolio.holdings(dydx, overdraw).get(0);
        equal(-0.8, negative.quantity, "overdraw is retained instead of clamped");
        check(!negative.balanceValid, "overdraw is explicitly flagged");
        check(Double.isNaN(negative.average), "overdraw cannot fabricate break-even");
        rejected(() -> Portfolio.requireNonNegativeBalances(dydx, overdraw), "overdraw write guard");
        Portfolio.requireNonNegativeBalances(dydx, Collections.singletonList(operation("fee", "dydx-chain", "fee", -1.5)));

        final List<Portfolio.Holding> otherToken = Portfolio.holdings(Arrays.asList(
            purchase("asset", "dydx-chain", 10, 2, 23),
            purchase("gas", "ethereum", 1, 100, 100)
        ), Collections.singletonList(operation("gas-fee", "ethereum", "fee", -0.1)));
        equal(10, otherToken.get(0).quantity, "other-token fee does not reduce traded asset");
        equal(23, otherToken.get(0).cost, "other-token fee leaves purchase investment unchanged");
        equal(0.9, otherToken.get(1).quantity, "other-token fee reduces only its coin");
        equal(100, otherToken.get(1).cost, "other-token cost basis remains unchanged");

        final List<Portfolio.Holding> operationOnly = Portfolio.holdings(Collections.emptyList(), Arrays.asList(
            operation("incoming", "new-token", "adjustment", 2),
            operation("outgoing", "unfunded-token", "fee", -0.1)
        ));
        equal(2, operationOnly.get(0).quantity, "operation-only coin appears");
        equal(0, operationOnly.get(0).cost, "operation-only correction adds no cost");
        equal(0, operationOnly.get(0).average, "positive zero-cost holding breaks even at zero");
        check(Double.isNaN(operationOnly.get(0).tradeAverage), "operation-only coin has no trade average");
        check(!operationOnly.get(1).balanceValid, "unfunded other-token fee is flagged");

        final List<Portfolio.Purchase> decimals = Arrays.asList(
            purchase("decimal-1", "bitcoin", 0.1, 1, 0.1),
            purchase("decimal-2", "bitcoin", 0.2, 1, 0.2)
        );
        final Portfolio.Holding dust = Portfolio.holdings(decimals, Collections.singletonList(
            operation("decimal-fee", "bitcoin", "fee", -0.3))).get(0);
        equal(0, dust.quantity, "decimal cancellation dust becomes exact zero");
        check(dust.balanceValid && Double.isNaN(dust.average), "canceled dust is not overdraw or break-even");
        final Portfolio.Holding tiny = Portfolio.holdings(Collections.singletonList(
            purchase("tiny", "bitcoin", 1e-20, 1, 1e-20))).get(0);
        check(tiny.quantity == 1e-20, "no absolute epsilon erases genuine tiny holdings");
        final Portfolio.Holding invalidRatio = new Portfolio.Holding("bitcoin", Double.MIN_VALUE, 1, 1);
        check(Double.isNaN(invalidRatio.average) && Double.isNaN(invalidRatio.tradeAverage), "overflowing ratios are NaN, never infinity");
        rejected(() -> new Portfolio.Holding("bitcoin", Double.MAX_VALUE, 0, 0, 0, Double.MAX_VALUE), "net overflow");

        for (String type : new String[]{null, "", "sale", "Fee"})
            rejected(() -> Portfolio.validate(operation("bad", "bitcoin", type, -1)), "operation type=" + type);
        for (double quantity : new double[]{0, -0.0, 1, Double.NaN, Double.NEGATIVE_INFINITY, -1e16})
            rejected(() -> Portfolio.validate(operation("bad", "bitcoin", "fee", quantity)), "fee quantity=" + quantity);
        for (double quantity : new double[]{0, -0.0, Double.NaN, Double.POSITIVE_INFINITY, -1e16, 1e16})
            rejected(() -> Portfolio.validate(operation("bad", "bitcoin", "adjustment", quantity)), "adjustment quantity=" + quantity);
        for (String note : new String[]{null, new String(new char[501])})
            rejected(() -> Portfolio.validate(new Portfolio.BalanceOperation("bad", "bitcoin", "fee", -1, "2025-01-01", note)), "operation note");
        for (String date : new String[]{null, "2025-02-29", "01-01-2025", LocalDate.now().plusDays(1).toString()})
            rejected(() -> Portfolio.validate(new Portfolio.BalanceOperation("bad", "bitcoin", "fee", -1, date, "")), "operation date=" + date);
        rejected(() -> Portfolio.validate(operation("bad", "coin/path", "fee", -1)), "operation coin");
        rejected(() -> Portfolio.validate((Portfolio.BalanceOperation) null), "missing operation");
        rejected(() -> Portfolio.holdings(dydx, null), "missing operation list");
        Portfolio.validate(operation("max-fee", "bitcoin", "fee", -1e15));
        Portfolio.validate(operation("max-adjustment", "bitcoin", "adjustment", 1e15));
    }


    private static void exactQuantityChecks() {
        final List<Portfolio.BalanceOperation> canceling = Arrays.asList(
            operation("large-plus", "bitcoin", "adjustment", 1e15),
            operation("large-minus", "bitcoin", "adjustment", -1e15));
        final Portfolio.Holding genuine = Portfolio.holdings(Collections.singletonList(
            purchase("small", "bitcoin", 0.1, 100, 10)), canceling).get(0);
        check(genuine.quantity == 0.1, "large canceling corrections cannot erase bought 0.1");
        check(genuine.balanceValid, "genuine positive remainder remains valid");
        equal(100, genuine.average, "genuine remainder retains its break-even");
        final Portfolio.Holding remainder = Portfolio.holdings(Collections.singletonList(
            purchase("large", "bitcoin", 1e15, 0, 10)), Collections.singletonList(
            operation("almost-all", "bitcoin", "fee", -999999999999999.9))).get(0);
        check(remainder.quantity == 0.1, "nearly full large fee leaves exact decimal 0.1");
        equal(100, remainder.average, "large cancellation keeps finite correct break-even");
        final List<Portfolio.BalanceOperation> signed = Arrays.asList(
            operation("large-plus", "bitcoin", "adjustment", 1e15),
            operation("large-minus", "bitcoin", "adjustment", -1e15),
            operation("real-overdraw", "bitcoin", "fee", -0.2));
        final Portfolio.Holding negative = Portfolio.holdings(Collections.singletonList(
            purchase("small", "bitcoin", 0.1, 100, 10)), signed).get(0);
        check(negative.quantity == -0.1, "large history cannot erase true negative remainder");
        check(!negative.balanceValid && Double.isNaN(negative.average), "true small overdraw is flagged");
        rejected(() -> Portfolio.requireNonNegativeBalances(Collections.singletonList(
            purchase("small", "bitcoin", 0.1, 100, 10)), signed), "small true overdraw guard");
        final Portfolio.Holding tinyPositive = Portfolio.holdings(Collections.emptyList(), Arrays.asList(
            operation("large-plus", "bitcoin", "adjustment", 1e15),
            operation("tiny", "bitcoin", "adjustment", 1e-20),
            operation("large-minus", "bitcoin", "adjustment", -1e15))).get(0);
        check(tinyPositive.quantity == 1e-20, "exact net retains tiny real adjustment after cancellation");
        final Portfolio.Holding noCoins = Portfolio.holdings(Arrays.asList(
            purchase("decimal-1", "bitcoin", 0.1, 1, 0.1),
            purchase("decimal-2", "bitcoin", 0.2, 1, 0.2)), Collections.singletonList(
            operation("decimal-fee", "bitcoin", "fee", -0.3))).get(0);
        check(noCoins.quantity == 0 && noCoins.balanceValid, "original decimal 0.1+0.2-0.3 is exact zero");
        check(new Portfolio.Holding("bitcoin", 1e15, 10, 0, 999999999999999.9, 0).quantity == 0.1,
            "public aggregate constructor subtracts canonical decimals");
        check(Portfolio.quantityDifference(16.6, 18.2) == -1.6, "target correction has exact decimal -1.6");
        check(Portfolio.quantityDifference(18.2, 16.6) == 1.6, "target correction has exact decimal +1.6");
        check(Portfolio.quantityDifference(16.6, 16.6) == 0, "same target creates no second correction");
        for (double value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            rejected(() -> Portfolio.quantityDifference(value, 1), "invalid correction target");
            rejected(() -> Portfolio.quantityDifference(1, value), "invalid correction current");
        }
        rejected(() -> Portfolio.quantityDifference(Double.MAX_VALUE, -Double.MAX_VALUE), "correction delta overflow");
    }

}
