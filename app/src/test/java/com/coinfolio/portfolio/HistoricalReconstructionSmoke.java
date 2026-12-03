package com.coinfolio.portfolio;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/** Standalone reconstruction checks; no Android, network, observations or persistence. */
public final class HistoricalReconstructionSmoke {
    private static int checks;
    private static final long DAY = 86_400_000L;
    private static final List<String> NONE = Collections.emptyList();

    private static void check(boolean condition, String label) {
        checks++;
        if (!condition) throw new AssertionError(label);
    }
    private static void equal(double expected, Double actual, String label) {
        check(actual != null && Double.isFinite(actual) && Math.abs(expected - actual) < 0.00000001,
            label + ": expected " + expected + ", got " + actual);
    }
    private static void rejects(Runnable action, String label) {
        checks++;
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Accepted " + label);
    }
    private static void immutable(Runnable action, String label) {
        checks++;
        try { action.run(); } catch (UnsupportedOperationException expected) { return; }
        throw new AssertionError("Mutable " + label);
    }
    private static Portfolio.Purchase buy(String id, String coin, double qty, double price, String date, double cash) {
        return new Portfolio.Purchase(id, coin, qty, price, date, cash);
    }
    private static Portfolio.BalanceOperation op(String id, String coin, String type, double qty, String date) {
        return new Portfolio.BalanceOperation(id, coin, type, qty, date, "");
    }
    private static HistoricalReconstruction.Result reconstruct(List<Portfolio.Purchase> buys,
            List<Portfolio.BalanceOperation> ops, Map<String, Map<String, Double>> prices, String end, String coin) {
        return HistoricalReconstruction.reconstruct(buys, ops, prices, end, coin);
    }
    private static HistoricalReconstruction.Record rec(String date, Double value, double cash) {
        return new HistoricalReconstruction.Record(date, value, cash, null,
            value == null ? Collections.singletonList("bitcoin") : NONE, NONE);
    }
    private static long midnight(String date) { return LocalDate.parse(date).toEpochDay() * DAY; }
    private static Map<String, Double> quotes(String first, int count) {
        Map<String, Double> prices = new LinkedHashMap<>();
        LocalDate day = LocalDate.parse(first);
        for (int i = 0; i < count; i++) prices.put(day.plusDays(i).toString(), 1.0);
        return prices;
    }

    /** Runs every check below as one JUnit test (these checks were written as a main program). */
    @org.junit.Test public void allChecks() throws Exception { main(new String[0]); }

    public static void main(String[] args) {
        actualCashAndDatedDecimalBalance();
        missingPricesNeverInventMarketValues();
        zeroAndNegativeHistoricalBalances();
        scopeAndOriginalLedgerOrder();
        strictUtcCalendarAndBuckets();
        inputValidationAndBounds();
        immutableDtosAndInputIsolation();
        System.out.println("PASS: " + checks + " historical-reconstruction checks (actual cash, canonical decimal prefixes, missing quotes, zero/negative balances, scoped history, UTC calendar, last-calendar buckets, limits, immutability)");
    }

    private static void actualCashAndDatedDecimalBalance() {
        List<Portfolio.Purchase> buys = Arrays.asList(
            buy("d1", "dydx", 6.2, 2.0, "2024-02-27", 19.75),
            buy("d2", "dydx", 12, 3.0, "2024-02-28", 42.25));
        List<Portfolio.BalanceOperation> ops = Collections.singletonList(op("fee", "dydx", "fee", -1.5, "2024-02-29"));
        Map<String, Map<String, Double>> prices = Map.of("dydx", Map.of(
            "2024-02-27", 10.0, "2024-02-28", 11.0, "2024-02-29", 12.0, "2024-03-01", 13.0));
        HistoricalReconstruction.Result result = reconstruct(buys, ops, prices, "2024-03-01", "dydx");
        check("2024-02-27".equals(result.firstDate) && "2024-03-01".equals(result.endDate), "requested UTC range");
        check(result.totalDays == 4 && result.completeDays == 4 && result.records.size() == 4, "leap day is reconstructed");
        check(result.coinIds.equals(Collections.singletonList("dydx")), "dynamic CoinGecko ID retained");
        equal(6.2, result.records.get(0).quantity, "first day has only first dated purchase");
        equal(18.2, result.records.get(1).quantity, "second purchase arrives on its own date");
        check(Double.doubleToLongBits(result.records.get(2).quantity) == Double.doubleToLongBits(16.7), "6.2 + 12 - 1.5 has canonical decimal net");
        equal(19.75, result.records.get(0).invested, "cash is explicit invested, not quantity times recorded trade price");
        equal(62, result.records.get(1).invested, "actual cash accumulates by dated prefix");
        equal(62, result.records.get(2).invested, "fee changes quantity without changing cash");
        equal(200.4, result.records.get(2).totalValue, "market value uses actual daily price and net quantity");
        equal(217.1, result.records.get(3).totalValue, "quantity persists, each date uses its own quote");
        for (HistoricalReconstruction.Record record : result.records)
            check(record.at == midnight(record.date) + DAY - 1, "record is the last UTC millisecond of its date");
        HistoricalReconstruction.Result full = reconstruct(buys, ops, prices, "2024-03-01", null);
        check(full.records.get(0).quantity == null, "portfolio quantity is not added across unlike coins");
        equal(217.1, full.records.get(3).totalValue, "full value matches single-asset scoped value");
    }

    private static void missingPricesNeverInventMarketValues() {
        List<Portfolio.Purchase> buys = Arrays.asList(
            buy("b", "bitcoin", 2, 10, "2024-02-27", 25),
            buy("e", "ethereum", 3, 10, "2024-02-28", 37));
        Map<String, Map<String, Double>> prices = Map.of(
            "bitcoin", Map.of("2024-02-27", 100.0, "2024-02-28", 110.0, "2024-03-01", 130.0),
            "ethereum", Map.of("2024-02-28", 20.0, "2024-02-29", 21.0, "2024-03-01", 22.0));
        HistoricalReconstruction.Result result = reconstruct(buys, Collections.emptyList(), prices, "2024-03-01", null);
        equal(200, result.records.get(0).totalValue, "unheld future asset does not need a price");
        equal(280, result.records.get(1).totalValue, "both held assets are included");
        HistoricalReconstruction.Record gap = result.records.get(2);
        check(gap.totalValue == null && gap.missingCoins.equals(Collections.singletonList("bitcoin")), "known subset is not published as total portfolio value");
        equal(62, gap.invested, "investment remains continuous when market value is unknown");
        equal(326, result.records.get(3).totalValue, "later quote resumes value without interpolation");
        check(result.completeDays == 3 && result.totalDays == 4, "coverage counts complete market days");
        check(result.coinIds.equals(Arrays.asList("bitcoin", "ethereum")), "output coin IDs are sorted");
        HistoricalReconstruction.Result none = reconstruct(buys, Collections.emptyList(), Collections.emptyMap(), "2024-03-01", null);
        check(none.completeDays == 0 && none.records.get(3).totalValue == null, "empty price book creates gaps, not simulated values");
        equal(62, none.records.get(3).invested, "cash history does not depend on quotes");
    }

    private static void zeroAndNegativeHistoricalBalances() {
        List<Portfolio.Purchase> buys = Collections.singletonList(buy("b", "bitcoin", 1, 1, "2024-01-01", 20));
        HistoricalReconstruction.Result zero = reconstruct(buys,
            Collections.singletonList(op("fee", "bitcoin", "fee", -1, "2024-01-02")),
            Collections.emptyMap(), "2024-01-03", "bitcoin");
        check(zero.records.get(0).totalValue == null, "positive holding needs a quote");
        equal(0, zero.records.get(1).totalValue, "zero quantity has zero value without quote");
        equal(0, zero.records.get(2).quantity, "zero is a valid scoped quantity");
        equal(20, zero.records.get(2).invested, "zero balance retains sunk investment");
        check(zero.records.get(1).missingCoins.isEmpty() && zero.completeDays == 2, "zero quantity is complete without a price");

        List<Portfolio.BalanceOperation> ops = Arrays.asList(
            op("overdraw", "bitcoin", "adjustment", -2, "2024-01-02"),
            op("repair", "bitcoin", "adjustment", 2, "2024-01-03"));
        HistoricalReconstruction.Result repaired = reconstruct(buys, ops,
            Map.of("bitcoin", Map.of("2024-01-01", 10.0, "2024-01-02", 11.0, "2024-01-03", 12.0)),
            "2024-01-03", "bitcoin");
        HistoricalReconstruction.Record invalid = repaired.records.get(1);
        check(invalid.totalValue == null && invalid.quantity == null, "past negative balance remains a gap after later repair");
        check(invalid.invalidCoins.equals(Collections.singletonList("bitcoin")) && invalid.missingCoins.isEmpty(), "negative balance reason is explicit");
        equal(20, invalid.invested, "negative balance never erases invested cash");
        equal(1, repaired.records.get(2).quantity, "later correction restores canonical balance");
        equal(12, repaired.records.get(2).totalValue, "later repair restores valuation from that date onward");

        HistoricalReconstruction.Result overflow = reconstruct(
            Collections.singletonList(buy("huge", "bitcoin", 2, 0, "2024-01-01", 1)), Collections.emptyList(),
            Map.of("bitcoin", Map.of("2024-01-01", Double.MAX_VALUE)), "2024-01-01", null);
        check(overflow.records.get(0).totalValue == null && overflow.records.get(0).invalidCoins.equals(Collections.singletonList("bitcoin")), "individual valuation overflow is a gap");
        HistoricalReconstruction.Result totalOverflow = reconstruct(Arrays.asList(
            buy("one", "bitcoin", 1, 0, "2024-01-01", 1), buy("two", "ethereum", 1, 0, "2024-01-01", 1)),
            Collections.emptyList(), Map.of("bitcoin", Map.of("2024-01-01", Double.MAX_VALUE),
                "ethereum", Map.of("2024-01-01", Double.MAX_VALUE)), "2024-01-01", null);
        check(totalOverflow.records.get(0).totalValue == null
            && totalOverflow.records.get(0).invalidCoins.equals(Arrays.asList("bitcoin", "ethereum")), "finite asset values whose sum overflows also create an explicit gap");
    }

    private static void scopeAndOriginalLedgerOrder() {
        List<Portfolio.Purchase> buys = Arrays.asList(
            buy("later", "bitcoin", 2, 1, "2024-01-04", 11),
            buy("first", "ethereum", 1, 1, "2024-01-03", 7),
            buy("future", "bitcoin", 100, 1, "2024-01-06", 99));
        List<Portfolio.BalanceOperation> ops = Arrays.asList(
            op("earlier", "bitcoin", "adjustment", 3, "2024-01-01"),
            op("fee", "bitcoin", "fee", -1, "2024-01-02"));
        Map<String, Map<String, Double>> prices = Map.of("bitcoin", quotes("2024-01-01", 5), "ethereum", quotes("2024-01-03", 3));
        HistoricalReconstruction.Result full = reconstruct(buys, ops, prices, "2024-01-05", null);
        check("2024-01-03".equals(full.firstDate) && full.totalDays == 3, "full history starts at earliest buy, not an earlier balance operation");
        equal(3, full.records.get(0).totalValue, "operations before the first purchase are included in its prefix");
        equal(18, full.records.get(2).invested, "future-dated buys beyond requested end are excluded");
        HistoricalReconstruction.Result coin = reconstruct(buys, ops, prices, "2024-01-05", "bitcoin");
        check("2024-01-01".equals(coin.firstDate) && coin.totalDays == 5, "scoped history starts at earliest event for its coin");
        equal(0, coin.records.get(0).invested, "adjustment-only start has zero invested cash");
        equal(3, coin.records.get(0).quantity, "scoped adjustment is effective on its own date");
        equal(2, coin.records.get(1).quantity, "scoped fee is effective on its own date");
        equal(4, coin.records.get(3).quantity, "later purchase combines with earlier operations");
        equal(11, coin.records.get(4).invested, "scoped cash excludes other coins");
        HistoricalReconstruction.Result absent = reconstruct(buys, ops, prices, "2024-01-05", "solana");
        check(absent.records.isEmpty() && absent.firstDate == null && absent.coinIds.isEmpty()
            && absent.totalDays == 0 && absent.completeDays == 0, "unknown scoped asset produces empty series");
        HistoricalReconstruction.Result opOnly = reconstruct(Collections.emptyList(), ops, prices, "2024-01-05", null);
        check(opOnly.records.isEmpty(), "full portfolio without a purchase has no invented first investment day");

        // Prefixes must use canonical holdings, not a running double net or sorted ledger mutation.
        List<Portfolio.Purchase> cancellation = Collections.singletonList(buy("tiny", "bitcoin", 1e-10, 0, "2024-01-01", 1));
        List<Portfolio.BalanceOperation> cancellationOps = Arrays.asList(
            op("plus", "bitcoin", "adjustment", 1e15, "2024-01-01"),
            op("minus", "bitcoin", "adjustment", -1e15, "2024-01-02"));
        HistoricalReconstruction.Result canonical = reconstruct(cancellation, cancellationOps,
            Map.of("bitcoin", quotes("2024-01-01", 2)), "2024-01-02", "bitcoin");
        check(Double.doubleToLongBits(canonical.records.get(1).quantity) == Double.doubleToLongBits(1e-10), "large canceling quantities do not erase a real decimal remainder");
    }

    private static void strictUtcCalendarAndBuckets() {
        List<HistoricalReconstruction.Record> rows = Arrays.asList(
            rec("2024-02-28", 20.0, 15), rec("2024-02-29", null, 17),
            rec("2024-03-01", 30.0, 21), rec("2024-03-03", null, 25));
        List<HistoricalReconstruction.Bucket> months = HistoricalReconstruction.aggregate(rows, "month");
        check(months.size() == 2 && "2024-02".equals(months.get(0).key), "calendar months include leap February");
        HistoricalReconstruction.Bucket february = months.get(0);
        check(february.end - february.start == 29 * DAY, "UTC leap February has 29 days");
        check(!february.observed && february.totalValue == null && "2024-02-29".equals(february.date), "month uses last calendar record even when its market quote is missing");
        equal(17, february.invested, "month keeps actual cash paired to the last calendar record");
        check(february.at == midnight("2024-03-01") - 1, "month retains selected record end-day instant");
        List<HistoricalReconstruction.Bucket> weeks = HistoricalReconstruction.aggregate(rows, "week");
        check(weeks.size() == 1 && "2024-02-26".equals(weeks.get(0).key), "Monday UTC week crosses month boundary");
        check(weeks.get(0).totalValue == null && "2024-03-03".equals(weeks.get(0).date), "week never falls back to an older known value");
        equal(25, weeks.get(0).invested, "weekly investment uses same final calendar day");
        List<HistoricalReconstruction.Bucket> days = HistoricalReconstruction.aggregate(rows, "day");
        check(days.size() == 5 && days.get(3).date == null && days.get(3).invested == null && days.get(3).at == null, "sparse missing calendar day is a true empty bucket");
        check(days.get(1).date != null && days.get(1).invested != null && !days.get(1).observed, "known investment survives a market-price gap");
        check(HistoricalReconstruction.aggregate(Collections.emptyList()).isEmpty(), "empty aggregate stays empty");
        List<HistoricalReconstruction.Bucket> duplicate = HistoricalReconstruction.aggregate(Arrays.asList(
            rec("2024-01-02", 20.0, 10), rec("2024-01-01", 10.0, 5), rec("2024-01-02", null, 30)), "day");
        check("2024-01-01".equals(duplicate.get(0).key) && duplicate.get(1).totalValue == null, "sorts dates and last same-date input wins, even null");
        equal(30, duplicate.get(1).invested, "duplicate day's latest investment remains paired");
        check(rec("0001-01-01", 1.0, 1).at == -62_135_510_400_001L, "year one is parsed as year one");
        check(rec("9999-12-31", 1.0, 1).at == 253_402_300_799_999L, "year 9999 remains within supported calendar");
        for (String bad : new String[]{null, "", "0000-01-01", "2024-2-01", "2023-02-29", "1900-02-29", "2024-04-31", "2024-01-01T00:00:00Z", "+2024-01-01", "10000-01-01"})
            rejects(() -> rec(bad, 1.0, 1), "strict date " + bad);
        rejects(() -> new HistoricalReconstruction.Record("2024-01-01", midnight("2024-01-01"), 1.0, 1, null, NONE, NONE), "record instant must be the exact UTC daily close");
        for (String period : new String[]{null, "", "year", "DAY"})
            rejects(() -> HistoricalReconstruction.aggregate(rows, period), "period " + period);

        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"));
            String localToday = LocalDate.now().toString();
            HistoricalReconstruction.Result localFuture = reconstruct(Arrays.asList(
                buy("old", "bitcoin", 1, 1, "2024-01-01", 3),
                buy("local-today", "bitcoin", 10, 1, localToday, 50)), Collections.emptyList(),
                Map.of("bitcoin", Map.of("2024-01-01", 4.0)), "2024-01-01", "bitcoin");
            equal(3, localFuture.records.get(0).invested, "valid UTC+14 local-today purchase cannot block older history");
            equal(4, localFuture.records.get(0).totalValue, "local-today record is excluded by completed UTC cutoff");
            HistoricalReconstruction.Result defaultEnd = reconstruct(Collections.emptyList(), Collections.emptyList(), Collections.emptyMap(), null, null);
            check(LocalDate.now(ZoneOffset.UTC).minusDays(1).toString().equals(defaultEnd.endDate), "default end is yesterday UTC, not local yesterday");
        } finally { TimeZone.setDefault(original); }
        String todayUTC = LocalDate.now(ZoneOffset.UTC).toString();
        rejects(() -> reconstruct(Collections.emptyList(), Collections.emptyList(), Collections.emptyMap(), todayUTC, null), "today UTC is incomplete");
    }

    private static void inputValidationAndBounds() {
        List<Portfolio.Purchase> one = Collections.singletonList(buy("b", "bitcoin", 1, 1, "2024-01-01", 2));
        for (double price : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY})
            rejects(() -> reconstruct(one, Collections.emptyList(), Map.of("bitcoin", Map.of("2024-01-01", price)), "2024-01-01", null), "nonpositive/nonfinite historical quote");
        rejects(() -> reconstruct(one, Collections.emptyList(), Map.of("bitcoin", Map.of("2024-02-30", 1.0)), "2024-01-01", null), "invalid price date outside output range is still rejected");
        rejects(() -> reconstruct(one, Collections.emptyList(), Map.of("Invalid", Map.of()), "2024-01-01", null), "invalid price-book coin ID");
        rejects(() -> reconstruct(null, Collections.emptyList(), Map.of(), "2024-01-01", null), "null purchases");
        rejects(() -> reconstruct(one, null, Map.of(), "2024-01-01", null), "null operations");
        rejects(() -> reconstruct(one, Collections.emptyList(), null, "2024-01-01", null), "null price book");
        rejects(() -> reconstruct(one, Collections.emptyList(), Map.of(), "2024-01-01", "BTC"), "invalid scope ID");
        rejects(() -> reconstruct(Arrays.asList(one.get(0), one.get(0)), Collections.emptyList(), Map.of(), "2024-01-01", null), "duplicate purchase IDs");
        check(reconstruct(Arrays.asList(buy("_native", "bitcoin", 1, 0, "2024-01-01", 2),
            buy("-native", "bitcoin", 1, 0, "2024-01-01", 3)), Collections.emptyList(),
            Map.of("bitcoin", Map.of("2024-01-01", 1.0)), "2024-01-01", null).records.get(0).invested == 5,
            "IDs already accepted by native storage remain valid for reconstruction");
        Portfolio.BalanceOperation operation = op("op", "bitcoin", "fee", -1, "2024-01-01");
        rejects(() -> reconstruct(one, Arrays.asList(operation, operation), Map.of(), "2024-01-01", null), "duplicate operation IDs");
        rejects(() -> reconstruct(Collections.singletonList(buy("nan", "bitcoin", 1, 1, "2024-01-01", Double.NaN)), Collections.emptyList(), Map.of(), "2024-01-01", null), "invalid actual invested amount");
        rejects(() -> reconstruct(one, Collections.singletonList(op("fee", "bitcoin", "fee", 1, "2024-01-01")), Map.of(), "2024-01-01", null), "positive fee");
        rejects(() -> reconstruct(one, Collections.singletonList(op("bad", "bitcoin", "transfer", 1, "2024-01-01")), Map.of(), "2024-01-01", null), "unknown operation type");
        rejects(() -> reconstruct(Collections.singletonList(buy("future", "bitcoin", 1, 1, LocalDate.now(ZoneOffset.UTC).plusDays(2).toString(), 1)), Collections.emptyList(), Map.of(), "2024-01-01", null), "future ledger record outside requested range still rejected");

        LocalDate end = LocalDate.of(2024, 12, 31);
        List<Portfolio.Purchase> maxRange = Collections.singletonList(buy("range", "bitcoin", 1, 0, end.minusDays(HistoricalReconstruction.MAX_DAYS - 1).toString(), 1));
        check(reconstruct(maxRange, Collections.emptyList(), Map.of(), end.toString(), null).totalDays == HistoricalReconstruction.MAX_DAYS, "maximum calendar days accepted");
        rejects(() -> reconstruct(Collections.singletonList(buy("range", "bitcoin", 1, 0, end.minusDays(HistoricalReconstruction.MAX_DAYS).toString(), 1)), Collections.emptyList(), Map.of(), end.toString(), null), "over the maximum calendar days");
        rejects(() -> HistoricalReconstruction.aggregate(Arrays.asList(rec(end.minusDays(HistoricalReconstruction.MAX_DAYS).toString(), 1.0, 1), rec(end.toString(), 2.0, 2)), "month"), "sparse record span beyond calendar bound");
        rejects(() -> HistoricalReconstruction.aggregate(Collections.nCopies(HistoricalReconstruction.MAX_DAYS+1, rec("2024-01-01", 1.0, 1)), "day"), "aggregate record count beyond bound");
        rejects(() -> reconstruct(Collections.nCopies(10001, one.get(0)), Collections.emptyList(), Map.of(), "2024-01-01", null), "ledger event bound");

        List<Portfolio.BalanceOperation> manyOps = new ArrayList<>();
        for (int i = 0; i < 10000; i++) manyOps.add(op("o" + i, "bitcoin", "adjustment", 1, "2024-01-01"));
        check(reconstruct(Collections.emptyList(), manyOps, Map.of(), "2024-01-01", null).records.isEmpty(), "10000 validated ledger events accepted");
        List<Portfolio.BalanceOperation> manyCoins = new ArrayList<>();
        for (int i = 0; i < 500; i++) manyCoins.add(op("c" + i, "coin-" + i, "adjustment", 1, "2024-01-01"));
        check(reconstruct(Collections.emptyList(), manyCoins, Map.of(), "2024-01-01", null).records.isEmpty(), "500 ledger coins accepted");
        manyCoins.add(op("extra", "coin-extra", "adjustment", 1, "2024-01-01"));
        rejects(() -> reconstruct(Collections.emptyList(), manyCoins, Map.of(), "2024-01-01", null), "501 ledger coins");
        rejects(() -> reconstruct(one, Collections.emptyList(), Map.of("bitcoin", quotes("1900-01-01", HistoricalReconstruction.MAX_DAYS + 1)), "2024-01-01", null), "per-coin price date bound");
        Map<String, Map<String, Double>> manyPrices = new LinkedHashMap<>();
        Map<String, Double> fourHundredPrices = quotes("2023-01-01", 400);
        for (int i = 0; i < 500; i++) manyPrices.put("coin-" + i, fourHundredPrices);
        check(reconstruct(Collections.emptyList(), Collections.emptyList(), manyPrices, "2024-01-01", null).records.isEmpty(), "200000 prices and 500 price-book coins accepted");
        manyPrices.put("coin-0", quotes("2023-01-01", 401));
        rejects(() -> reconstruct(Collections.emptyList(), Collections.emptyList(), manyPrices, "2024-01-01", null), "200001 historical price points");
        manyPrices.put("coin-extra", Map.of());
        rejects(() -> reconstruct(Collections.emptyList(), Collections.emptyList(), manyPrices, "2024-01-01", null), "501 price-book coins");
    }

    private static void immutableDtosAndInputIsolation() {
        List<Portfolio.Purchase> buys = new ArrayList<>(Collections.singletonList(buy("b", "bitcoin", 1, 1, "2024-01-01", 5)));
        List<Portfolio.BalanceOperation> ops = new ArrayList<>();
        Map<String, Double> coinPrices = new LinkedHashMap<>(Map.of("2024-01-01", 10.0));
        Map<String, Map<String, Double>> prices = new LinkedHashMap<>(); prices.put("bitcoin", coinPrices);
        HistoricalReconstruction.Result result = reconstruct(buys, ops, prices, "2024-01-02", "bitcoin");
        buys.clear(); ops.add(op("fee", "bitcoin", "fee", -1, "2024-01-01")); coinPrices.clear(); prices.clear();
        equal(10, result.records.get(0).totalValue, "later input map/list changes do not alter reconstructed values");
        equal(5, result.records.get(0).invested, "later input changes do not alter reconstructed cash");
        immutable(result.records::clear, "result records");
        immutable(result.coinIds::clear, "result coin IDs");
        immutable(() -> result.records.get(1).missingCoins.add("ethereum"), "record missing coin IDs");
        immutable(() -> result.records.get(0).invalidCoins.add("bitcoin"), "record invalid coin IDs");
        List<String> missing = new ArrayList<>(Arrays.asList("ethereum", "bitcoin"));
        HistoricalReconstruction.Record copied = new HistoricalReconstruction.Record("2024-01-01", null, 1, null, missing, NONE);
        missing.clear(); check(copied.missingCoins.equals(Arrays.asList("bitcoin", "ethereum")), "DTO copies and sorts caller's coin list");
        rejects(() -> new HistoricalReconstruction.Record("2024-01-01", 1.0, 1, null, Collections.singletonList("bitcoin"), NONE), "known total with missing-coin marker");
        rejects(() -> new HistoricalReconstruction.Record("2024-01-01", null, 1, null, Arrays.asList("bitcoin", "bitcoin"), NONE), "duplicate missing coin IDs");
        List<HistoricalReconstruction.Record> inputRows = new ArrayList<>(result.records);
        List<HistoricalReconstruction.Bucket> buckets = HistoricalReconstruction.aggregate(inputRows, "day");
        inputRows.clear(); check(buckets.size() == 2, "aggregation copies caller's record list");
        immutable(buckets::clear, "bucket output");
        immutable(() -> buckets.get(1).missingCoins.add("ethereum"), "bucket missing coin IDs");
        for (Class<?> dto : new Class<?>[]{HistoricalReconstruction.Result.class, HistoricalReconstruction.Record.class, HistoricalReconstruction.Bucket.class})
            for (Field field : dto.getFields())
                if (!Modifier.isStatic(field.getModifiers()))
                    check(Modifier.isFinal(field.getModifiers()), dto.getSimpleName() + "." + field.getName() + " is final");
    }
}
