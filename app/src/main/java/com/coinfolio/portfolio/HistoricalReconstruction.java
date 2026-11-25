package com.coinfolio.portfolio;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Daily UTC end-of-day USD reconstruction, independent of observations and Android. */
public final class HistoricalReconstruction {
    private HistoricalReconstruction() {}

    public static final int MAX_DAYS = 36_600;
    public static final int MAX_COINS = 500;
    public static final int MAX_LEDGER_EVENTS = 10000;
    public static final int MAX_PRICE_POINTS = 200_000;
    public static final String TIME_ZONE = "UTC";
    public static final String PERIOD_DAY = "day";
    public static final String PERIOD_WEEK = "week";
    public static final String PERIOD_MONTH = "month";
    private static final long DAY_MILLIS = 86_400_000L;

    public static final class Record {
        public final String date;
        /** Last millisecond of this calendar day in UTC. */
        public final long at;
        /** Null when any held asset has an unknown or invalid value. */
        public final Double totalValue, knownValue;
        /** Actual cash invested by this day, independent of market-price availability. */
        public final double invested;
        /** Only populated for a scoped asset; null for a negative historical balance. */
        public final Double quantity;
        public final Double tradeAverage, marketPrice;
        public final List<String> missingCoins;
        public final List<String> invalidCoins;
        final String composition;

        public Record(String date, long at, Double totalValue, double invested, Double quantity,
                      List<String> missingCoins, List<String> invalidCoins) {
            this(date, at, totalValue, invested, quantity, null, null, missingCoins, invalidCoins,totalValue,null);
        }

        private Record(String date, long at, Double totalValue, double invested, Double quantity,
                       Double tradeAverage, Double marketPrice, List<String> missingCoins, List<String> invalidCoins,
                       Double knownValue,String composition) {
            if (at != dayEnd(parseDate(date)) || (totalValue != null && !money(totalValue))
                    || !money(invested) || (quantity != null && !money(quantity))) throw invalid();
            List<String> missing = coinList(missingCoins), bad = coinList(invalidCoins);
            if (totalValue != null && (!missing.isEmpty() || !bad.isEmpty())) throw invalid();
            this.date = date;
            this.at = at;
            this.totalValue = totalValue;
            this.knownValue = knownValue;
            this.invested = invested;
            this.quantity = quantity;
            this.tradeAverage = tradeAverage;
            this.marketPrice = marketPrice;
            this.missingCoins = missing;
            this.invalidCoins = bad;
            this.composition = composition;
        }

        public Record(String date, Double totalValue, double invested, Double quantity,
                      List<String> missingCoins, List<String> invalidCoins) {
            this(date, dayEnd(parseDate(date)), totalValue, invested, quantity, missingCoins, invalidCoins);
        }
    }

    public static final class Result {
        public final List<Record> records;
        public final String firstDate;
        public final String endDate;
        public final List<String> coinIds;
        public final int completeDays;
        public final int totalDays;

        private Result(List<Record> records, String firstDate, String endDate,
                       List<String> coinIds, int completeDays, int totalDays) {
            this.records = immutable(records);
            this.firstDate = firstDate;
            this.endDate = endDate;
            this.coinIds = immutable(coinIds);
            this.completeDays = completeDays;
            this.totalDays = totalDays;
        }
    }

    public static final class Bucket {
        public final String key;
        public final long start;
        /** Exclusive UTC calendar boundary. */
        public final long end;
        public final Long at;
        public final String date;
        /** A record exists and its market value is complete. Investment may exist in a gap. */
        public final boolean observed;
        public final Double totalValue;
        public final Double invested;
        public final Double quantity;
        public final List<String> missingCoins;
        public final List<String> invalidCoins;

        private Bucket(LocalDate start, LocalDate end, String period, Record record) {
            this.key = PERIOD_MONTH.equals(period) ? start.toString().substring(0, 7) : start.toString();
            this.start = midnight(start);
            this.end = midnight(end);
            this.at = record == null ? null : record.at;
            this.date = record == null ? null : record.date;
            this.observed = record != null && record.totalValue != null;
            this.totalValue = record == null ? null : record.totalValue;
            this.invested = record == null ? null : record.invested;
            this.quantity = record == null ? null : record.quantity;
            this.missingCoins = record == null ? Collections.emptyList() : record.missingCoins;
            this.invalidCoins = record == null ? Collections.emptyList() : record.invalidCoins;
        }
    }

    /**
     * Quotes are positive, finite USD prices for the END of each named UTC day.
     * A null endDate selects yesterday UTC; a null coinId reconstructs the full portfolio.
     * Input collections and all returned collections are isolated from one another.
     */
    public static Result reconstruct(List<Portfolio.Purchase> purchases,
                                     List<Portfolio.BalanceOperation> operations,
                                     Map<String, Map<String, Double>> priceBook,
                                     String endDate, String coinId) {
        return reconstructCached(purchases, operations, copyPrices(priceBook), endDate, coinId);
    }

    static Result reconstructCached(List<Portfolio.Purchase> purchases,
                                    List<Portfolio.BalanceOperation> operations,
                                    Map<String, Map<String, Double>> prices,
                                    String endDate, String coinId) {
        LocalDate utcToday = LocalDate.now(ZoneOffset.UTC);
        LocalDate localToday = LocalDate.now();
        LocalDate yesterday = utcToday.minusDays(1);
        LocalDate end = endDate == null ? yesterday : parseDate(endDate);
        if (end.isAfter(yesterday))
            throw new IllegalArgumentException("Исторический расчёт доступен только до вчерашнего дня UTC включительно.");
        if (coinId != null && !Portfolio.validCoinId(coinId)) throw invalid();
        if (purchases == null || operations == null
                || (long) purchases.size() + operations.size() > MAX_LEDGER_EVENTS)
            throw new IllegalArgumentException("В историческом расчёте слишком много операций или не указан журнал.");

        // A valid local-today record in UTC+14 must not invalidate earlier UTC history.
        LocalDate ledgerToday = localToday.isAfter(utcToday) ? localToday : utcToday;
        List<Portfolio.Purchase> buys = new ArrayList<>();
        List<Portfolio.BalanceOperation> changes = new ArrayList<>();
        Set<String> buyIds = new HashSet<>(), operationIds = new HashSet<>(), allCoins = new HashSet<>();
        TreeSet<String> coins = new TreeSet<>();
        String first = null;
        String endISO = end.toString();
        for (Portfolio.Purchase source : purchases) {
            validatePurchase(source, ledgerToday);
            if (!buyIds.add(source.id))
                throw new IllegalArgumentException("В журнале повторяется идентификатор покупки.");
            allCoins.add(source.coin);
            if (source.date.compareTo(endISO) <= 0 && (coinId == null || coinId.equals(source.coin))) {
                buys.add(new Portfolio.Purchase(source.id, source.coin, source.quantity, source.price,
                    source.date, source.invested));
                coins.add(source.coin);
                if (first == null || source.date.compareTo(first) < 0) first = source.date;
            }
        }
        for (Portfolio.BalanceOperation source : operations) {
            validateOperation(source, ledgerToday);
            if (!operationIds.add(source.id))
                throw new IllegalArgumentException("В журнале повторяется идентификатор операции.");
            allCoins.add(source.coin);
            if (source.date.compareTo(endISO) <= 0 && (coinId == null || coinId.equals(source.coin))) {
                changes.add(new Portfolio.BalanceOperation(source.id, source.coin, source.type,
                    source.quantity, source.date, source.note));
                coins.add(source.coin);
                if (coinId != null && (first == null || source.date.compareTo(first) < 0)) first = source.date;
            }
        }
        if (allCoins.size() > MAX_COINS)
            throw new IllegalArgumentException("В историческом расчёте слишком много монет.");
        if (first == null)
            return new Result(Collections.emptyList(), null, endISO, Collections.emptyList(), 0, 0);
        LocalDate start = parseDate(first);
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        if (days > MAX_DAYS)
            throw new IllegalArgumentException("Исторический расчёт ограничен " + MAX_DAYS + " календарными днями.");

        buys.sort(java.util.Comparator.comparing(p -> p.date));
        changes.sort(java.util.Comparator.comparing(o -> o.date));
        Map<String, Portfolio.Totals> ledger = new LinkedHashMap<>();
        Map<String, Portfolio.Holding> holdings = new LinkedHashMap<>();
        List<Record> records = new ArrayList<>((int) days);
        int nextBuy = 0, nextOperation = 0, completeDays = 0;
        String composition=null;
        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            String date = day.toString();
            Set<String> changed = new HashSet<>();
            while (nextBuy < buys.size() && buys.get(nextBuy).date.compareTo(date) <= 0) {
                Portfolio.Purchase purchase = buys.get(nextBuy++);
                ledger.computeIfAbsent(purchase.coin, ignored -> new Portfolio.Totals()).add(purchase);
                changed.add(purchase.coin);
            }
            while (nextOperation < changes.size() && changes.get(nextOperation).date.compareTo(date) <= 0) {
                Portfolio.BalanceOperation operation = changes.get(nextOperation++);
                ledger.computeIfAbsent(operation.coin, ignored -> new Portfolio.Totals()).add(operation);
                changed.add(operation.coin);
            }
            for (String coin : changed) holdings.put(coin, ledger.get(coin).holding(coin));
            if(!changed.isEmpty())composition=BalanceHistory.composition(holdings.values());
            List<String> missing = new ArrayList<>(), bad = new ArrayList<>();
            List<Double> costs = new ArrayList<>(), values = new ArrayList<>();
            Double quantity = coinId == null ? null : 0.0;
            Double average = null, market = null;
            int pricedPositions = 0;
            for (Portfolio.Holding holding : holdings.values()) {
                costs.add(holding.cost);
                if (!holding.balanceValid || !money(holding.quantity)) {
                    bad.add(holding.coin);
                    if (coinId != null) quantity = null;
                    continue;
                }
                Map<String, Double> coinPrices = prices.get(holding.coin);
                Double quote = coinPrices == null ? null : coinPrices.get(date);
                if (coinId != null) {
                    quantity = holding.quantity;
                    average = holding.purchasedQuantity > 0 ? holding.tradeAverage : null;
                    market = quote;
                }
                if (holding.quantity == 0) { values.add(0.0); continue; }
                if (quote == null) { missing.add(holding.coin); continue; }
                double value = holding.quantity * quote;
                if (!money(value)) bad.add(holding.coin);
                else {values.add(value);pricedPositions++;}
            }
            Double invested = compensated(costs);
            if (invested == null || !money(invested))
                throw new IllegalArgumentException("Сумма фактических вложений выходит за допустимый диапазон.");
            Double subtotal = compensated(values);
            Double total = missing.isEmpty() && bad.isEmpty() ? subtotal : null;
            Double known = total != null ? total : pricedPositions > 0 ? subtotal : null;
            if (total == null && missing.isEmpty() && bad.isEmpty())
                for (Portfolio.Holding holding : holdings.values())
                    if (holding.quantity > 0) bad.add(holding.coin);
            if (total != null) completeDays++;
            records.add(new Record(date, dayEnd(day), total, invested,quantity,average,market,missing,bad,known,composition));
        }
        return new Result(records, first, endISO, new ArrayList<>(coins), completeDays, (int) days);
    }

    /** Last calendar record of each bucket wins, including a null market value. */
    public static List<Bucket> aggregate(List<Record> records, String period) {
        if (!PERIOD_DAY.equals(period) && !PERIOD_WEEK.equals(period) && !PERIOD_MONTH.equals(period))
            throw new IllegalArgumentException("Период истории должен быть day, week или month.");
        if (records == null || records.size() > MAX_DAYS) throw invalid();
        TreeMap<LocalDate, Record> days = new TreeMap<>();
        for (Record value : records) {
            if (value == null) throw invalid();
            Record copy = new Record(value.date, value.at, value.totalValue, value.invested,
                value.quantity, value.missingCoins, value.invalidCoins);
            days.put(parseDate(copy.date), copy);
        }
        if (days.isEmpty()) return Collections.emptyList();
        if (ChronoUnit.DAYS.between(days.firstKey(), days.lastKey()) + 1 > MAX_DAYS)
            throw new IllegalArgumentException("Исторический расчёт ограничен " + MAX_DAYS + " календарными днями.");
        Map<LocalDate, Record> latest = new TreeMap<>();
        for (Map.Entry<LocalDate, Record> entry : days.entrySet())
            latest.put(bucketStart(entry.getKey(), period), entry.getValue());
        LocalDate first = bucketStart(days.firstKey(), period), last = bucketStart(days.lastKey(), period);
        List<Bucket> result = new ArrayList<>();
        for (LocalDate start = first; !start.isAfter(last); start = nextBucket(start, period))
            result.add(new Bucket(start, nextBucket(start, period), period, latest.get(start)));
        return immutable(result);
    }

    public static List<Bucket> aggregate(List<Record> records) { return aggregate(records, PERIOD_DAY); }

    private static LocalDate bucketStart(LocalDate date, String period) {
        if (PERIOD_WEEK.equals(period)) return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        if (PERIOD_MONTH.equals(period)) return date.withDayOfMonth(1);
        return date;
    }

    private static LocalDate nextBucket(LocalDate date, String period) {
        if (PERIOD_WEEK.equals(period)) return date.plusWeeks(1);
        if (PERIOD_MONTH.equals(period)) return date.plusMonths(1);
        return date.plusDays(1);
    }

    private static void validatePurchase(Portfolio.Purchase purchase, LocalDate today) {
        if (purchase == null || !Portfolio.validCoinId(purchase.coin)
                || purchase.id == null || !purchase.id.matches("[A-Za-z0-9_-][A-Za-z0-9._-]{0,127}")
                || !Double.isFinite(purchase.quantity) || purchase.quantity <= 0 || purchase.quantity > Portfolio.MAX_INPUT
                || !money(purchase.price) || purchase.price > Portfolio.MAX_INPUT
                || !Double.isFinite(purchase.quantity * purchase.price)
                || !money(purchase.invested) || purchase.invested > Portfolio.MAX_INVESTED)
            throw invalid();
        if (parseDate(purchase.date).isAfter(today))
            throw new IllegalArgumentException("Дата покупки должна быть не позднее сегодняшнего дня.");
    }

    private static void validateOperation(Portfolio.BalanceOperation operation, LocalDate today) {
        if (operation == null || !Portfolio.validCoinId(operation.coin)
                || operation.id == null || !operation.id.matches("[A-Za-z0-9_-]{1,128}")
                || (!"fee".equals(operation.type) && !"adjustment".equals(operation.type))
                || !Double.isFinite(operation.quantity) || operation.quantity == 0
                || Math.abs(operation.quantity) > Portfolio.MAX_INPUT
                || ("fee".equals(operation.type) && operation.quantity >= 0)
                || operation.note == null || operation.note.length() > 500)
            throw invalid();
        if (parseDate(operation.date).isAfter(today))
            throw new IllegalArgumentException("Дата операции должна быть не позднее сегодняшнего дня.");
    }

    private static Map<String, Map<String, Double>> copyPrices(Map<String, Map<String, Double>> priceBook) {
        if (priceBook == null || priceBook.size() > MAX_COINS) throw invalid();
        Map<String, Map<String, Double>> result = new LinkedHashMap<>();
        long points = 0;
        for (Map.Entry<String, Map<String, Double>> entry : priceBook.entrySet()) {
            if (!Portfolio.validCoinId(entry.getKey()) || entry.getValue() == null) throw invalid();
            Map<String, Double> values = entry.getValue();
            points += values.size();
            if (values.size() > MAX_DAYS || points > MAX_PRICE_POINTS)
                throw new IllegalArgumentException("Превышен допустимый объём исторических цен.");
            Map<String, Double> prices = new LinkedHashMap<>();
            for (Map.Entry<String, Double> quote : values.entrySet()) {
                parseDate(quote.getKey());
                if (quote.getValue() == null || !Double.isFinite(quote.getValue()) || quote.getValue() <= 0)
                    throw new IllegalArgumentException("Историческая цена должна быть положительным числом USD.");
                prices.put(quote.getKey(), quote.getValue());
            }
            result.put(entry.getKey(), Collections.unmodifiableMap(prices));
        }
        return Collections.unmodifiableMap(result);
    }

    private static List<String> coinList(List<String> values) {
        if (values == null || values.size() > MAX_COINS) throw invalid();
        TreeSet<String> result = new TreeSet<>();
        for (String id : values)
            if (!Portfolio.validCoinId(id) || !result.add(id)) throw invalid();
        return immutable(new ArrayList<>(result));
    }

    private static Double compensated(List<Double> values) {
        double sum = 0, correction = 0;
        for (double value : values) {
            double next = sum + value;
            if (!Double.isFinite(next)) return null;
            correction += Math.abs(sum) >= Math.abs(value) ? (sum - next) + value : (value - next) + sum;
            if (!Double.isFinite(correction)) return null;
            sum = next;
        }
        double total = sum + correction;
        return Double.isFinite(total) ? total : null;
    }

    private static LocalDate parseDate(String date) {
        if (date == null || !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
            throw new IllegalArgumentException("Укажите существующую календарную дату ГГГГ-ММ-ДД.");
        try {
            LocalDate parsed = LocalDate.parse(date);
            if (parsed.getYear() < 1) throw new DateTimeException("Year is outside supported range");
            return parsed;
        } catch (DateTimeException error) {
            throw new IllegalArgumentException("Укажите существующую календарную дату ГГГГ-ММ-ДД.", error);
        }
    }

    private static long midnight(LocalDate date) { return date.toEpochDay() * DAY_MILLIS; }
    private static long dayEnd(LocalDate date) { return midnight(date) + DAY_MILLIS - 1; }
    private static boolean money(double value) { return Double.isFinite(value) && value >= 0; }
    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Некорректные данные исторического расчёта.");
    }
    private static <T> List<T> immutable(List<T> values) {
        return Collections.unmodifiableList(new ArrayList<>(values));
    }
}
