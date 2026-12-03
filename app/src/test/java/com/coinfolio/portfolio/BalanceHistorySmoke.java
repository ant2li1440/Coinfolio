package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Standalone observation-history checks; no Android, Firebase or synthetic price data. */
public final class BalanceHistorySmoke {
    private static int checks;
    private static final long DAY = 86_400_000L;

    private static void check(boolean condition, String label) {
        checks++;
        if (!condition) throw new AssertionError(label);
    }
    private static void equal(double expected, double actual, String label) {
        check(Double.isFinite(actual) && Math.abs(expected - actual) < 0.00000001,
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
    private static long time(String iso) { return BalanceHistory.timestamp(iso); }
    private static long noon(String date) { return time(date + "T12:00:00.000Z"); }
    private static BalanceHistory.Record rec(String date, double value, double invested) {
        return new BalanceHistory.Record(noon(date), value, invested);
    }
    private static List<String> keys(List<BalanceHistory.Bucket> buckets) {
        List<String> result = new ArrayList<>();
        for (BalanceHistory.Bucket bucket : buckets) result.add(bucket.key);
        return result;
    }
    private static PortfolioAnalytics.Snapshot valued(double value, double invested) {
        return PortfolioAnalytics.calculate(
            Collections.singletonList(new Portfolio.Holding("bitcoin", 1, invested)),
            Collections.singletonMap("bitcoin", value), Collections.emptyMap());
    }

    /** Runs every check below as one JUnit test (these checks were written as a main program). */
    @org.junit.Test public void allChecks() throws Exception { main(new String[0]); }

    public static void main(String[] args) {
        constantsAndStrictInstants();
        normalizationAndIsolation();
        completeObservationsOnly();
        calendarBucketsAndRealGaps();
        weeklyAndMonthlyLastObservations();
        boundedRetention();
        immutableDtosAndOutputs();
        System.out.println("PASS: " + checks + " balance-history checks (strict UTC instants, complete observations, daily replacement, last-observed week/month buckets, real gaps, cost pairing, retention, immutability)");
    }

    private static void constantsAndStrictInstants() {
        check(BalanceHistory.MAX_RECORDS == 400 && BalanceHistory.MAX_BUCKETS == 400,
            "retention matches approved browser model");
        check("UTC".equals(BalanceHistory.TIME_ZONE), "explicit UTC calendar");
        check("day".equals(BalanceHistory.PERIOD_DAY) && "week".equals(BalanceHistory.PERIOD_WEEK)
            && "month".equals(BalanceHistory.PERIOD_MONTH), "period protocol");
        check(time("2026-11-03T20:00:00.001+02:00") == time("2026-11-03T18:00:00.001Z"),
            "timezone offset identifies the same instant");
        check(time("2024-02-29T10:20:30.5Z") == time("2024-02-29T10:20:30.500Z"),
            "fractional seconds are milliseconds");
        check(time("1969-12-31T23:59:59.999Z") == -1, "negative epoch is valid");
        check(time("0001-01-01T00:00:00Z") == -62_135_596_800_000L, "minimum supported calendar year");
        check(time("9999-12-31T23:59:59.999Z") == 253_402_300_799_999L, "maximum supported calendar year");
        for (String invalid : new String[]{null, "", "2026-11-03", "2026-11-03T12:00:00",
            "2026-02-29T12:00:00Z", "1900-02-29T12:00:00Z", "2026-04-31T12:00:00Z",
            "0000-01-01T00:00:00Z", "2026-01-01T24:00:00Z", "2026-01-01T00:60:00Z",
            "2026-01-01T00:00:60Z", "2026-01-01T00:00:00+24:00", "2026-01-01T00:00:00.0001Z"})
            rejects(() -> time(invalid), "invalid or timezone-less ISO instant " + invalid);
        for (double invalid : new double[]{-1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            rejects(() -> new BalanceHistory.Record(noon("2026-11-01"), invalid, 1), "invalid current value");
            rejects(() -> new BalanceHistory.Record(noon("2026-11-01"), 1, invalid), "invalid invested value");
        }
        rejects(() -> new BalanceHistory.Record(-62_135_596_800_001L, 1, 1), "time before supported calendar range");
        rejects(() -> new BalanceHistory.Record(253_402_300_800_000L, 1, 1), "time after supported calendar range");
        equal(0, new BalanceHistory.Record(noon("2026-11-01"), 0, 0).totalValue,
            "zero valuation is a legitimate observation");
    }

    private static void normalizationAndIsolation() {
        List<BalanceHistory.Record> input = new ArrayList<>(Arrays.asList(
            new BalanceHistory.Record(time("2026-11-03T09:00:00Z"), 120, 95),
            rec("2026-11-01", 100, 80),
            new BalanceHistory.Record(time("2026-11-03T20:00:00.001+02:00"), 130, 100),
            new BalanceHistory.Record(time("2026-11-03T18:00:00.001Z"), 135, 101)));
        List<BalanceHistory.Record> normalized = BalanceHistory.normalize(input);
        check(input.size() == 4 && input.get(0).totalValue == 120, "normalization does not reorder input");
        check(normalized.size() == 2, "only last observed record remains for each UTC day");
        check(normalized.get(0).at == noon("2026-11-01"), "normalized observation order is ascending");
        equal(135, normalized.get(1).totalValue, "same-instant last input wins deterministically");
        equal(101, normalized.get(1).invested, "investment stays paired to the chosen observation");
        input.clear();check(normalized.size() == 2, "normalized result does not retain input list");
        List<BalanceHistory.Record> aroundEpoch = BalanceHistory.normalize(Arrays.asList(
            new BalanceHistory.Record(0, 2, 2), new BalanceHistory.Record(-1, 1, 1)));
        check(aroundEpoch.size() == 2 && aroundEpoch.get(0).at == -1,
            "UTC day grouping uses floor division before Unix epoch");
        rejects(() -> BalanceHistory.normalize(null), "null history list");
        rejects(() -> BalanceHistory.normalize(Collections.singletonList(null)), "null observation");
        check(BalanceHistory.normalize(Collections.emptyList()).isEmpty(), "empty history stays empty");
    }

    private static void completeObservationsOnly() {
        final long morning = time("2026-11-01T10:00:00Z"), evening = time("2026-11-01T20:00:00Z");
        List<BalanceHistory.Record> original = BalanceHistory.observe(Collections.emptyList(), valued(100, 90), morning);
        List<BalanceHistory.Record> newer = BalanceHistory.observe(original, valued(140, 120), evening);
        check(original.size() == 1 && original.get(0).at == morning, "observe leaves prior history intact");
        check(newer.size() == 1 && newer.get(0).at == evening, "same-day fresh quote replaces earlier point");
        equal(140, newer.get(0).totalValue, "replacement uses complete current value");
        equal(120, newer.get(0).invested, "replacement includes investment at the same time");
        List<BalanceHistory.Record> older = BalanceHistory.observe(newer, valued(80, 70), morning - 1);
        check(older.size() == 1 && older.get(0).at == evening, "out-of-order older observation cannot replace latest point");
        equal(140, older.get(0).totalValue, "older quote does not move observed balance backwards");
        List<BalanceHistory.Record> sameTime = BalanceHistory.observe(newer, valued(142, 121), evening);
        equal(142, sameTime.get(0).totalValue, "same timestamp can refresh the latest observation");

        PortfolioAnalytics.Snapshot partial = PortfolioAnalytics.calculate(Arrays.asList(
            new Portfolio.Holding("bitcoin", 1, 100), new Portfolio.Holding("ethereum", 2, 70)),
            Collections.singletonMap("bitcoin", 110.0), Collections.emptyMap());
        check(!partial.complete && partial.totalValue == null, "fixture really has a missing quote");
        rejects(() -> BalanceHistory.observe(newer, partial, noon("2026-11-02")), "known subset valuation");
        rejects(() -> BalanceHistory.observe(newer, null, noon("2026-11-02")), "null snapshot");
        PortfolioAnalytics.Snapshot invalidBalance = PortfolioAnalytics.calculate(
            Collections.singletonList(new Portfolio.Holding("bitcoin", 1, 10, 10, 2, 0)),
            Collections.singletonMap("bitcoin", 100.0), Collections.emptyMap());
        check(!invalidBalance.complete, "negative balance is incomplete");
        rejects(() -> BalanceHistory.observe(newer, invalidBalance, noon("2026-11-02")), "invalid balance snapshot");
        PortfolioAnalytics.Snapshot overflow = PortfolioAnalytics.calculate(Arrays.asList(
            new Portfolio.Holding("bitcoin", 1, Double.MAX_VALUE, 0),
            new Portfolio.Holding("ethereum", 1, Double.MAX_VALUE, 0)),
            Map.of("bitcoin", 1.0, "ethereum", 1.0), Collections.emptyMap());
        check(!overflow.complete, "overflow valuation fixture is incomplete");
        rejects(() -> BalanceHistory.observe(newer, overflow, noon("2026-11-02")), "overflow investment");

        PortfolioAnalytics.Snapshot consumed = PortfolioAnalytics.calculate(
            Collections.singletonList(new Portfolio.Holding("bitcoin", 0, 50)), Collections.emptyMap(), null);
        List<BalanceHistory.Record> zero = BalanceHistory.observe(Collections.emptyList(), consumed, noon("2026-11-02"));
        equal(0, zero.get(0).totalValue, "zero net quantity is recorded as zero, without needing quote");
        equal(50, zero.get(0).invested, "zero balance keeps sunk investment");
        PortfolioAnalytics.Snapshot empty = PortfolioAnalytics.calculate(Collections.emptyList(), null, null);
        List<BalanceHistory.Record> emptyObserved = BalanceHistory.observe(Collections.emptyList(), empty, noon("2026-11-02"));
        equal(0, emptyObserved.get(0).invested, "complete empty portfolio can be observed as zero");
        List<BalanceHistory.Record> funding = BalanceHistory.observe(original, valued(150, 200), noon("2026-11-02"));
        equal(200, funding.get(1).invested, "new funding is an independent investment line, not inferred market profit");
        equal(150, funding.get(1).totalValue, "balance observation preserves portfolio value after funding");
    }

    private static void calendarBucketsAndRealGaps() {
        List<BalanceHistory.Record> input = Arrays.asList(
            new BalanceHistory.Record(time("2026-11-01T08:00:00Z"), 100, 80),
            new BalanceHistory.Record(time("2026-11-01T20:00:00Z"), 110, 85),
            rec("2026-11-03", 140, 120));
        List<BalanceHistory.Bucket> buckets = BalanceHistory.aggregate(input, BalanceHistory.PERIOD_DAY);
        check(keys(buckets).equals(Arrays.asList("2026-11-01", "2026-11-02", "2026-11-03")), "daily chronological bucket keys");
        equal(110, buckets.get(0).totalValue, "daily uses last observation rather than sum or average");
        equal(85, buckets.get(0).invested, "daily investment is from selected observation");
        check(buckets.get(0).at == time("2026-11-01T20:00:00Z"), "actual observation time is not a fabricated close");
        check(buckets.get(0).start == time("2026-11-01T00:00:00Z") && buckets.get(0).end == buckets.get(1).start,
            "daily UTC boundaries are contiguous");
        BalanceHistory.Bucket gap = buckets.get(1);
        check(!gap.observed && gap.at == null && gap.totalValue == null && gap.invested == null,
            "unobserved day is an explicit null gap for both chart lines");
        check(buckets.get(0).observed && buckets.get(2).observed, "actual observations remain visible around the gap");
        equal(140, buckets.get(2).totalValue, "missing day never forward-fills next actual point");
        List<BalanceHistory.Bucket> offset = BalanceHistory.aggregate(Arrays.asList(
            new BalanceHistory.Record(time("2026-11-02T00:30:00+02:00"), 10, 8),
            new BalanceHistory.Record(time("2026-11-02T23:30:00-02:00"), 20, 15)), "day");
        check(keys(offset).equals(Arrays.asList("2026-11-01", "2026-11-02", "2026-11-03")), "offset inputs use actual UTC day");
        check(offset.get(1).totalValue == null, "timezone conversion does not invent middle-day observation");
        List<BalanceHistory.Bucket> first = BalanceHistory.aggregate(Collections.singletonList(rec("2026-11-06", 100, 130)), "day");
        check(first.size() == 1 && "2026-11-06".equals(first.get(0).key), "new real history starts at first actual observation");
        equal(130, first.get(0).invested, "first observation cost can exceed value without invented prior returns");
        check(BalanceHistory.aggregate(Collections.emptyList(), "day").isEmpty(), "empty data has no invented date range");
        for (String invalid : new String[]{null, "", "year", "DAY"})
            rejects(() -> BalanceHistory.aggregate(input, invalid), "invalid period " + invalid);
    }

    private static void weeklyAndMonthlyLastObservations() {
        List<BalanceHistory.Bucket> weeks = BalanceHistory.aggregate(Arrays.asList(
            rec("2026-10-25", 10, 8), rec("2026-10-26", 20, 15),
            rec("2026-11-01", 40, 30), rec("2026-11-16", 80, 60)), "week");
        check(keys(weeks).equals(Arrays.asList("2026-10-19", "2026-10-26", "2026-11-02", "2026-11-09", "2026-11-16")), "Monday-based weekly buckets cross month correctly");
        equal(40, weeks.get(1).totalValue, "weekly value is last observed Sunday, not Monday or sum");
        equal(30, weeks.get(1).invested, "weekly investment comes from same Sunday observation");
        check(weeks.get(1).at == noon("2026-11-01"), "weekly record retains actual instant");
        check(!weeks.get(2).observed && !weeks.get(3).observed, "unobserved weeks are real gaps");
        for (BalanceHistory.Bucket bucket : weeks) check(bucket.end - bucket.start == 7 * DAY, "week has seven UTC days");
        List<BalanceHistory.Bucket> months = BalanceHistory.aggregate(Arrays.asList(
            rec("2023-12-31", 10, 8), rec("2024-02-01", 20, 15),
            rec("2024-02-29", 30, 25), rec("2024-03-01", 40, 35)), "month");
        check(keys(months).equals(Arrays.asList("2023-12", "2024-01", "2024-02", "2024-03")), "month keys cross year and leap-month boundaries");
        check(!months.get(1).observed && months.get(1).totalValue == null, "unobserved January is not interpolated");
        equal(30, months.get(2).totalValue, "month retains last actual February observation");
        equal(25, months.get(2).invested, "month retains paired investment");
        check(months.get(2).end - months.get(2).start == 29 * DAY, "leap February has29 UTC days");
        check(months.get(0).end - months.get(0).start == 31 * DAY, "December has31 UTC days");
    }

    private static void boundedRetention() {
        long start = noon("2020-01-01");List<BalanceHistory.Record> input = new ArrayList<>();
        for (int i = 0; i < 450; i++) input.add(new BalanceHistory.Record(start + i * DAY, i, i + 1));
        Collections.reverse(input);List<BalanceHistory.Record> kept = BalanceHistory.normalize(input);
        check(kept.size() == 400 && kept.get(0).at == start + 50 * DAY, "last400 observed days retained after sorting");
        equal(449, kept.get(399).totalValue, "newest observation retained");
        List<BalanceHistory.Record> appended = BalanceHistory.observe(kept, valued(1000, 900), start + 450 * DAY);
        check(appended.size() == 400 && appended.get(0).at == start + 51 * DAY, "adding a new day evicts exactly oldest retained observation");
        equal(1000, appended.get(399).totalValue, "new day current value retained");
        List<BalanceHistory.Bucket> sparse = BalanceHistory.aggregate(Arrays.asList(
            rec("2000-01-01", 1, 1), rec("2026-11-06", 2, 2)), "day");
        check(sparse.size() == 400, "sparse calendar range is bounded to400 latest buckets");
        int observed = 0;for (BalanceHistory.Bucket bucket : sparse) if (bucket.observed) observed++;
        check(observed == 1, "bounded sparse calendar does not fabricate observations");
        equal(2, sparse.get(399).totalValue, "sparse range keeps latest actual endpoint");
        check("2026-11-06".equals(sparse.get(399).key), "sparse calendar ends at latest observed day");
    }

    private static void immutableDtosAndOutputs() {
        List<BalanceHistory.Record> rows = BalanceHistory.normalize(Collections.singletonList(rec("2026-11-06", 10, 8)));
        immutable(() -> rows.add(rec("2026-11-07", 20, 10)), "record result list");
        immutable(() -> rows.set(0, rec("2026-11-07", 20, 10)), "record result replacement");
        List<BalanceHistory.Bucket> buckets = BalanceHistory.aggregate(rows, "day");
        immutable(buckets::clear, "bucket result list");
        for (Class<?> dto : new Class<?>[]{BalanceHistory.Record.class, BalanceHistory.Bucket.class}) {
            for (Field field : dto.getFields())
                if (!Modifier.isStatic(field.getModifiers())) check(Modifier.isFinal(field.getModifiers()), dto.getSimpleName() + "." + field.getName() + " is final");
        }
    }
}
