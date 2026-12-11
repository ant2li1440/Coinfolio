package com.coinfolio.portfolio.domain;

import com.coinfolio.portfolio.R;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Actual complete valuation observations; never reconstructs unobserved prices. */
public final class BalanceHistory {
    private BalanceHistory() {}

    public static final int MAX_RECORDS = 400;
    public static final int MAX_BUCKETS = 400;
    public static final String TIME_ZONE = "UTC";
    public static final String PERIOD_DAY = "day";
    public static final String PERIOD_WEEK = "week";
    public static final String PERIOD_MONTH = "month";
    private static final long DAY_MILLIS = 86_400_000L;
    private static final long MIN_TIME = -62_135_596_800_000L;
    private static final long MAX_TIME = 253_402_300_799_999L;
    private static final Pattern ISO_TIME = Pattern.compile(
        "^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d{1,3}))?(Z|([+-])(\\d{2}):(\\d{2}))$");

    public static final class Record {
        /** Actual observation instant in epoch milliseconds, independent of device timezone. */
        public final long at;
        public final double totalValue;
        /** Actual investment at this SAME observation, not a later cost amount. */
        public final double invested;
        /** Local proof of the asset quantities at capture time; absent in older records. */
        public final String composition;

        public Record(long at, double totalValue, double invested) {
            this(at,totalValue,invested,null);
        }

        public Record(long at,double totalValue,double invested,String composition) {
            validateTime(at);
            if (!money(totalValue) || !money(invested))
                throw new IllegalArgumentException(
                        UserTexts.get(R.string.history_needs_full_value));
            if(composition!=null && !composition.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException(UserTexts.get(R.string.history_invalid_composition));
            this.at = at;
            this.totalValue = totalValue;
            this.invested = invested;
            this.composition = composition;
        }
    }

    public static String composition(Iterable<Portfolio.Holding> holdings) {
        Map<String,Double> balances=new TreeMap<>();
        for(Portfolio.Holding holding:holdings){
            if(!holding.balanceValid || !money(holding.quantity))return null;
            if(holding.quantity>0)balances.put(holding.coin,holding.quantity);
        }
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            balances.forEach((coin,quantity)->digest.update((coin+"="+Double.toHexString(quantity)+"\n")
                    .getBytes(StandardCharsets.US_ASCII)));
            StringBuilder hex=new StringBuilder(64);
            for (byte b : digest.digest())
                hex.append(Character.forDigit((b >>> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            return hex.toString();
        }catch(NoSuchAlgorithmException unavailable){throw new IllegalStateException(unavailable);}
    }

    public static final class Bucket {
        /** UTC calendar day/week start (yyyy-MM-dd), or month (yyyy-MM). */
        public final String key;
        public final long start;
        /** Exclusive calendar boundary, not the observation timestamp. */
        public final long end;
        public final boolean observed;
        public final Long at;
        public final Double totalValue;
        public final Double invested;

        private Bucket(String key, long start, long end, Record record) {
            this.key = key;
            this.start = start;
            this.end = end;
            this.observed = record != null;
            this.at = record == null ? null : record.at;
            this.totalValue = record == null ? null : record.totalValue;
            this.invested = record == null ? null : record.invested;
        }
    }

    /** Strict ISO instant with a timezone; does not normalize invalid calendar dates. */
    public static long timestamp(String iso) {
        Matcher match = iso == null ? null : ISO_TIME.matcher(iso);
        if (match == null || !match.matches())
            throw new IllegalArgumentException(UserTexts.get(R.string.history_iso_time));
        try {
            int year = Integer.parseInt(match.group(1));
            if (year < 1) throw new DateTimeException("Year is outside supported range");
            String fraction = match.group(7);
            int millis = fraction == null ? 0 : Integer.parseInt((fraction + "00").substring(0, 3));
            LocalDateTime local = LocalDateTime.of(year, Integer.parseInt(match.group(2)),
                Integer.parseInt(match.group(3)), Integer.parseInt(match.group(4)),
                Integer.parseInt(match.group(5)), Integer.parseInt(match.group(6)), millis * 1_000_000);
            int offsetMinutes = 0;
            if (!"Z".equals(match.group(8))) {
                int hour = Integer.parseInt(match.group(10)), minute = Integer.parseInt(match.group(11));
                if (hour > 23 || minute > 59) throw new DateTimeException("Invalid timezone");
                offsetMinutes = (hour * 60 + minute) * ("-".equals(match.group(9)) ? -1 : 1);
            }
            long at = local.toInstant(ZoneOffset.UTC).toEpochMilli() - offsetMinutes * 60_000L;
            validateTime(at);
            return at;
        } catch (DateTimeException | NumberFormatException ex) {
            throw new IllegalArgumentException(UserTexts.get(R.string.history_invalid_date), ex);
        }
    }

    /** Immutable, sorted UTC daily-last records. Equal timestamps use the last input entry. */
    public static List<Record> normalize(List<Record> records) {
        if (records == null) throw new IllegalArgumentException(UserTexts.get(R.string.history_not_list));
        TreeMap<Long, Record> latestPerDay = new TreeMap<>();
        for (Record record : records) {
            if (record == null) throw new IllegalArgumentException(UserTexts.get(R.string.history_invalid_record));
            long day = Math.floorDiv(record.at, DAY_MILLIS);
            Record previous = latestPerDay.get(day);
            if (previous == null || record.at >= previous.at) latestPerDay.put(day, record);
        }
        List<Record> ordered = new ArrayList<>(latestPerDay.values());
        if (ordered.size() > MAX_RECORDS)
            ordered = new ArrayList<>(ordered.subList(ordered.size() - MAX_RECORDS, ordered.size()));
        return Collections.unmodifiableList(ordered);
    }

    /** Incomplete, stale or otherwise unsuitable quotes must never be saved as a zero value. */
    public static List<Record> observe(List<Record> records, PortfolioAnalytics.Snapshot snapshot, long at) {
        if (snapshot == null || !snapshot.complete || snapshot.totalValue == null
                || !money(snapshot.totalValue) || !money(snapshot.invested))
            throw new IllegalArgumentException(UserTexts.get(R.string.history_incomplete_valuation));
        List<Record> result = new ArrayList<>(normalize(records));
        result.add(new Record(at, snapshot.totalValue, snapshot.invested));
        return normalize(result);
    }

    /** Calendar LAST observations, with explicit null gaps; never a sum, return or daily close. */
    public static List<Bucket> aggregate(List<Record> records, String period) {
        validatePeriod(period);
        List<Record> observations = normalize(records);
        if (observations.isEmpty()) return Collections.emptyList();
        Map<LocalDate, Record> latest = new HashMap<>();
        for (Record record : observations) latest.put(bucketStart(record.at, period), record);
        LocalDate first = bucketStart(observations.get(0).at, period);
        LocalDate cursor = bucketStart(observations.get(observations.size() - 1).at, period);
        List<LocalDate> starts = new ArrayList<>();
        while (!cursor.isBefore(first) && starts.size() < MAX_BUCKETS) {
            starts.add(cursor);
            cursor = nextBucket(cursor, period, -1);
        }
        Collections.reverse(starts);
        List<Bucket> result = new ArrayList<>();
        for (LocalDate start : starts) {
            String key = start.toString();
            if (PERIOD_MONTH.equals(period)) key = key.substring(0, 7);
            result.add(new Bucket(key, midnight(start), midnight(nextBucket(start, period, 1)), latest.get(start)));
        }
        return Collections.unmodifiableList(result);
    }

    public static void validatePeriod(String period) {
        if (!PERIOD_DAY.equals(period) && !PERIOD_WEEK.equals(period) && !PERIOD_MONTH.equals(period))
            throw new IllegalArgumentException(UserTexts.get(R.string.history_period_choice));
    }

    private static boolean money(double value) { return Double.isFinite(value) && value >= 0; }
    private static void validateTime(long at) {
        if (at < MIN_TIME || at > MAX_TIME)
            throw new IllegalArgumentException(UserTexts.get(R.string.history_invalid_time));
    }
    private static LocalDate bucketStart(long at, String period) {
        LocalDate date = Instant.ofEpochMilli(at).atOffset(ZoneOffset.UTC).toLocalDate();
        if (PERIOD_WEEK.equals(period)) return date.minusDays(date.getDayOfWeek().getValue() - 1);
        return PERIOD_MONTH.equals(period) ? date.withDayOfMonth(1) : date;
    }
    private static LocalDate nextBucket(LocalDate start, String period, int step) {
        if (PERIOD_DAY.equals(period)) return start.plusDays(step);
        if (PERIOD_WEEK.equals(period)) return start.plusWeeks(step);
        return start.plusMonths(step);
    }
    private static long midnight(LocalDate date) {
        return date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();
    }
}
