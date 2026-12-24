package com.coinfolio.portfolio.domain;

import static com.coinfolio.portfolio.domain.MarketQuotes.dailyQuote;
import static com.coinfolio.portfolio.domain.MarketQuotes.hourlyQuote;
import static com.coinfolio.portfolio.domain.MarketQuotes.nowQuote;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.coinfolio.portfolio.domain.LedgerReplay.Flows;
import com.coinfolio.portfolio.domain.MarketQuotes.Quote;

/**
 * Portfolio performance over time, built only from the ledger and market quotes.
 *
 * <p>Every point values the holdings of that moment at market prices. Purchases are
 * cash flows, never growth: "invested" moves with them, profit is value minus invested,
 * and the time-weighted return (TWR) chains daily returns with flows removed.
 *
 * <p>A missing quote is carried forward for at most {@link #MAX_CARRY_DAYS} days and the
 * coin is reported as estimated. Beyond that the coin is excluded from value AND invested
 * on that day, so a missing quote never shows up as a fake crash or a fake profit.
 */
public final class PerformanceSeries {
    public static final long DAY_MS = 86_400_000L;
    public static final long HOUR_MS = 3_600_000L;
    public static final int MAX_CARRY_DAYS = 7;
    public static final int MAX_CARRY_HOURS = 3;
    /** Live quotes older than this still value today, but are reported as estimated. */
    public static final long LIVE_FRESH_MS = 6 * HOUR_MS;

    public static final String H_DAY = "1d", H_WEEK = "7d", H_MONTH = "1m", H_QUARTER = "3m",
            H_YEAR = "1y", H_3Y = "3y", H_ALL = "all";
    public static final String[] HORIZONS = {H_DAY, H_WEEK, H_MONTH, H_QUARTER, H_YEAR, H_3Y, H_ALL};

    public static boolean supported(String horizon) {
        for (String h : HORIZONS) if (h.equals(horizon)) return true;
        return false;
    }

    /** A purchase shown as a marker on the chart. */
    public static final class Trade {
        public final String coin, date;
        public final long at;
        public final double quantity, price, invested;

        public Trade(Portfolio.Purchase p) {
            coin = p.coin; date = p.date; quantity = p.quantity; price = p.price; invested = p.invested;
            at = LocalDate.parse(p.date).toEpochDay() * DAY_MS + DAY_MS / 2;
        }
    }

    public static final class Point {
        /** Valuation instant: end of a UTC day, an hourly close, or now for the live point. */
        public final long at;
        /** Market value of the valued holdings; null when nothing held could be valued. */
        public final Double value;
        /** Cost basis of the same valued holdings. */
        public final double invested;
        /** All money ever put into the valued coins, including the part already sold. */
        public final double grossInvested;
        /** Realised profit to date. Always 0 until sales are recorded in the ledger. */
        public final double realized;
        /** Growth factor of the time-weighted return since the first point. */
        public final double growth;
        /** Coin scope only: market price used, recorded trade average, net quantity, cost basis. */
        public final Double price, average, quantity, cost;
        /** Held coins left out of this point because no recent quote exists. */
        public final List<String> excluded;
        /** Held coins valued with a carried-forward (or stale live) quote. */
        public final List<String> estimated;
        public final boolean live;

        public Point(long at, Double value, double invested, double grossInvested, double realized, double growth,
              Double price, Double average, Double quantity, Double cost, List<String> excluded,
              List<String> estimated, boolean live) {
            this.at = at; this.value = value; this.invested = invested; this.grossInvested = grossInvested;
            this.realized = realized;
            this.growth = growth; this.price = price; this.average = average; this.quantity = quantity;
            this.cost = cost;
            this.excluded = excluded; this.estimated = estimated; this.live = live;
        }

        public boolean valued() { return value != null; }

        /** Coin scope: price at which the position breaks even, fees included. */
        public Double breakEven() {
            return quantity == null || !(quantity > 0) || cost == null || !(cost > 0) ? null : cost / quantity;
        }

        /** Total profit: unrealised (value - invested) plus realised. */
        public Double profit() { return value == null ? null : value - invested + realized; }

        /** Total profit relative to all money put into the valued coins, in percent. */
        public Double roi() {
            Double profit = profit();
            return profit == null || !(grossInvested > 0) ? null : 100 * profit / grossInvested;
        }
    }

    /** The points of one horizon, plus helpers that rebase period-relative figures. */
    public static final class Frame {
        public final List<Point> points;
        public final List<Trade> trades;
        public final long start, end;
        public final boolean hourly;
        /** A frame of a coin that is watched, not recorded (WatchSeries): its points say a price and nothing else. */
        public final boolean prices;
        private final double baseGrowth;

        public Frame(List<Point> points, List<Trade> trades, long start, long end, boolean hourly) {
            this(points, trades, start, end, hourly, false);
        }

        Frame(List<Point> points, List<Trade> trades, long start, long end, boolean hourly, boolean prices) {
            this.points = Collections.unmodifiableList(points);
            this.trades = Collections.unmodifiableList(trades);
            this.start = start; this.end = end; this.hourly = hourly; this.prices = prices;
            Point first = firstValued();
            baseGrowth = first == null ? 1 : first.growth;
        }

        public Point firstValued() { for (Point p : points) if (p.valued()) return p; return null; }

        /** The first point with a price. */
        public Point firstPriced() { for (Point p : points) if (p.price != null) return p; return null; }

        /** The first point this frame has something to draw at: a price for a frame of prices, else a value. */
        public Point firstShown() { return prices ? firstPriced() : firstValued(); }

        /** How the price at [p] differs from the first price of this frame, in percent; null without either. */
        public Double priceChange(Point p) {
            Point first = firstPriced();
            return p == null || p.price == null || first == null ? null : 100 * (p.price / first.price - 1);
        }

        public Point lastValued() {
            for (int i = points.size() - 1; i >= 0; i--) if (points.get(i).valued()) return points.get(i);
            return null;
        }

        /** How many days a frame of days is, from the day it starts to the day it ends. */
        public int days() {
            return (int) (Math.floorDiv(end, DAY_MS) - Math.floorDiv(start, DAY_MS)) + 1;
        }

        /** Time-weighted return since the start of this frame, in percent. */
        public Double twr(Point p) { return p == null || !p.valued() ? null : 100 * (p.growth / baseGrowth - 1); }

        /** Change in total profit since the start of this frame. */
        public Double profitChange(Point p) {
            Point first = firstValued();
            return p == null || first == null || !p.valued() ? null : p.profit() - first.profit();
        }

        public int nearest(long at) {
            if (points.isEmpty()) return -1;
            int low = 0, high = points.size() - 1;
            while (low < high) {
                int middle = (low + high) >>> 1;
                if (points.get(middle).at < at) low = middle + 1; else high = middle;
            }
            return low > 0 && at - points.get(low - 1).at < points.get(low).at - at ? low - 1 : low;
        }

        /** Profit earned inside each calendar bucket (day, week or month) of this frame. */
        public List<Bar> bars() {
            String unit = hourly ? null : (end - start <= 35 * DAY_MS ? "day"
                    : end - start <= 120 * DAY_MS ? "week" : end - start <= 6 * 366 * DAY_MS ? "month" : "quarter");
            List<Bar> out = new ArrayList<>();
            if (unit == null) return out;
            Double previousProfit = null;
            LocalDate bucket = null;
            Double bucketStart = null, bucketEnd = null;
            long bucketAt = 0;
            for (Point p : points) {
                if (!p.valued()) continue;
                LocalDate day = LocalDate.ofEpochDay(Math.floorDiv(p.live ? p.at : p.at - 1, DAY_MS));
                LocalDate key = bucketOf(day, unit);
                if (!key.equals(bucket)) {
                    if (bucket != null) out.add(new Bar(bucket, bucketAt, bucketEnd - bucketStart, unit));
                    bucket = key;
                    bucketStart = previousProfit == null ? p.profit() : previousProfit;
                    bucketAt = key.toEpochDay() * DAY_MS;
                }
                bucketEnd = p.profit();
                previousProfit = p.profit();
            }
            if (bucket != null) out.add(new Bar(bucket, bucketAt, bucketEnd - bucketStart, unit));
            return out;
        }

        private static LocalDate bucketOf(LocalDate day, String unit) {
            switch (unit) {
                case "week": return day.minusDays(day.getDayOfWeek().getValue() - 1);
                case "month": return day.withDayOfMonth(1);
                case "quarter": return LocalDate.of(day.getYear(), (day.getMonthValue() - 1) / 3 * 3 + 1, 1);
                default: return day;
            }
        }
    }

    public static final class Bar {
        public final LocalDate start;
        public final long at;
        public final double profit;
        public final String unit;
        public Bar(LocalDate start, long at, double profit, String unit) {
            this.start = start; this.at = at; this.profit = profit; this.unit = unit;
        }
    }

    private final List<Point> days, hours;
    private final List<Trade> trades;
    private final long now;
    /** The series of a watched coin (WatchSeries): its frames are of prices alone. */
    private final boolean prices;

    private PerformanceSeries(List<Point> days, List<Point> hours, List<Trade> trades, long now) {
        this.days = days; this.hours = hours; this.trades = trades; this.now = now; prices = false;
    }

    /** The series of a watched coin: the points of its [days] and [hours], which say a price and nothing else. */
    PerformanceSeries(List<Point> days, List<Point> hours, long now) {
        this.days = days; this.hours = hours; trades = Collections.emptyList(); this.now = now; prices = true;
    }

    /**
     * @param daily  coin -> ISO date -> USD close of that UTC day
     * @param hourly coin -> epoch second of the hourly close -> USD
     * @param live   coin -> latest USD quote, taken at {@code quoteTime}
     * @param coin   null for the whole portfolio, or one CoinGecko id
     */
    public static PerformanceSeries build(
            List<Portfolio.Purchase> purchases, List<Portfolio.BalanceOperation> operations,
            Map<String, Map<String, Double>> daily, Map<String, Map<Long, Double>> hourly,
            Map<String, Double> live, long quoteTime, long now, String coin) {
        List<Portfolio.Purchase> buys = new ArrayList<>();
        List<Portfolio.BalanceOperation> changes = new ArrayList<>();
        for (Portfolio.Purchase p : purchases) if (coin == null || coin.equals(p.coin)) buys.add(p);
        for (Portfolio.BalanceOperation o : operations) if (coin == null || coin.equals(o.coin)) changes.add(o);
        buys.sort((a, b) -> a.date.compareTo(b.date));
        changes.sort((a, b) -> {
            int order = a.date.compareTo(b.date);
            return order != 0 ? order
                    : Integer.compare(a.isIncome() ? 0 : a.isSale() ? 2 : 1, b.isIncome() ? 0 : b.isSale() ? 2 : 1);
        });
        List<Trade> trades = new ArrayList<>();
        for (Portfolio.Purchase p : buys) trades.add(new Trade(p));
        LocalDate today = LocalDate.ofEpochDay(Math.floorDiv(now, DAY_MS));
        String first = null;
        if (!buys.isEmpty()) first = buys.get(0).date;
        if (!changes.isEmpty() && (first == null || changes.get(0).date.compareTo(first) < 0)) {
            first = changes.get(0).date;
        }
        if (first == null || first.compareTo(today.toString()) > 0)
            return new PerformanceSeries(Collections.emptyList(), Collections.emptyList(), trades, now);

        Map<String, Map<String, Double>> dailyPrices = daily == null ? Collections.emptyMap() : daily;
        Map<String, Map<Long, Double>> hourlyPrices = hourly == null ? Collections.emptyMap() : hourly;
        Map<String, Double> livePrices = live == null ? Collections.emptyMap() : live;

        // ---- daily points: one per completed UTC day, then the live point for today
        LedgerReplay ledger = new LedgerReplay(buys, changes);
        ReturnChain chain = new ReturnChain();
        List<Point> days = new ArrayList<>();
        for (LocalDate day = LocalDate.parse(first); day.isBefore(today); day = day.plusDays(1)) {
            String date = day.toString();
            Flows cash = ledger.advanceThrough(date);
            Map<String, Quote> quotes = new HashMap<>();
            for (String c : ledger.coins()) quotes.put(c, dailyQuote(dailyPrices.get(c), day));
            days.add(chain.point((day.toEpochDay() + 1) * DAY_MS - 1, ledger, quotes, cash, coin, false));
        }
        LedgerReplay todayLedger = ledger;
        Flows todayCash = todayLedger.advanceThrough(today.toString());
        Map<String, Quote> todayQuotes = new HashMap<>();
        for (String c : todayLedger.coins()) {
            todayQuotes.put(c, nowQuote(livePrices.get(c), quoteTime, now, hourlyPrices.get(c), dailyPrices.get(c)));
        }
        days.add(chain.point(now, todayLedger, todayQuotes, todayCash, coin, true));

        // ---- hourly points for the last 24 hours (ledger dates apply from 00:00 UTC)
        List<Point> hours = new ArrayList<>();
        long lastClose = Math.floorDiv(now, HOUR_MS) * HOUR_MS;
        LedgerReplay hourLedger = new LedgerReplay(buys, changes);
        ReturnChain hourChain = new ReturnChain();
        for (long close = lastClose - 23 * HOUR_MS; close <= lastClose; close += HOUR_MS) {
            String date = LocalDate.ofEpochDay(Math.floorDiv(close - 1, DAY_MS)).toString();
            if (date.compareTo(first) < 0) continue;
            Flows cash = hourLedger.advanceThrough(date);
            Map<String, Quote> quotes = new HashMap<>();
            for (String c : hourLedger.coins()) quotes.put(c, hourlyQuote(hourlyPrices.get(c), close / 1000));
            hours.add(hourChain.point(close, hourLedger, quotes, cash, coin, false));
        }
        Flows lastCash = hourLedger.advanceThrough(today.toString());
        if (lastClose < now) hours.add(hourChain.point(now, hourLedger, todayQuotes, lastCash, coin, true));

        return new PerformanceSeries(Collections.unmodifiableList(days), Collections.unmodifiableList(hours),
                Collections.unmodifiableList(trades), now);
    }

    public boolean isEmpty() { return days.isEmpty(); }

    public Frame frame(String horizon) {
        if (H_DAY.equals(horizon)) {
            return new Frame(hours, tradesBetween(now - DAY_MS, now), now - DAY_MS, now, true, prices);
        }
        LocalDate today = today();
        LocalDate start;
        switch (horizon == null ? H_ALL : horizon) {
            case H_WEEK: start = today.minusDays(6); break;
            case H_MONTH: start = today.minusMonths(1).plusDays(1); break;
            case H_QUARTER: start = today.minusMonths(3).plusDays(1); break;
            case H_YEAR: start = today.minusYears(1).plusDays(1); break;
            case H_3Y: start = today.minusYears(3).plusDays(1); break;
            default: start = firstDay();
        }
        return since(start);
    }

    /**
     * The last [count] days, today among them, as a frame: for 7 the frame of the 7 day period, for [span] the
     * frame of the whole history. A window between the periods offered, as two fingers stretch the chart to it.
     */
    public Frame frame(int count) {
        return since(today().minusDays(Math.max(1, count) - 1L));
    }

    /**
     * [count] days that end [back] days before today: a window two fingers have stretched the chart to, and moved
     * into the past. It never starts before the history does (it then ends as much later), and with nothing before
     * today left out it is the frame of the last [count] days, today's live point among them. Its last point is
     * otherwise the close of its last day, and its return is counted from its first day, as a period's is.
     */
    public Frame frame(int count, int back) {
        int length = Math.max(1, Math.min(count, span()));
        int gone = Math.max(0, Math.min(back, span() - length));
        if (gone == 0) return frame(count);
        LocalDate last = today().minusDays(gone);
        long from = last.minusDays(length - 1L).toEpochDay() * DAY_MS, to = (last.toEpochDay() + 1) * DAY_MS - 1;
        List<Point> window = new ArrayList<>();
        for (Point p : days) if (p.at >= from && p.at <= to) window.add(p);
        return new Frame(window, tradesBetween(from, to), from, to, false, prices);
    }

    /** How many days the whole history is, from its first day to today; 1 without any. */
    public int span() {
        return (int) (today().toEpochDay() - firstDay().toEpochDay()) + 1;
    }

    private LocalDate today() {
        return LocalDate.ofEpochDay(Math.floorDiv(now, DAY_MS));
    }

    /** The day of the first point; today without any. */
    private LocalDate firstDay() {
        return days.isEmpty() ? today() : LocalDate.ofEpochDay(Math.floorDiv(days.get(0).at, DAY_MS));
    }

    /** The days from [start] on. */
    private Frame since(LocalDate start) {
        long from = start.toEpochDay() * DAY_MS;
        List<Point> window = new ArrayList<>();
        for (Point p : days) if (p.at >= from) window.add(p);
        long first = days.isEmpty() ? from : Math.max(from, start.toEpochDay() * DAY_MS);
        return new Frame(window, tradesBetween(first, now), first, now, false, prices);
    }

    private List<Trade> tradesBetween(long from, long to) {
        List<Trade> out = new ArrayList<>();
        for (Trade t : trades) if (t.at >= from - DAY_MS && t.at <= to) out.add(t);
        return out;
    }

    /**
     * Market price of [coin] at [at]: the hourly close at or just before it, else the close of
     * the previous UTC day. Null when neither is known.
     */
    public static Double priceAt(
            Map<String, Map<String, Double>> daily, Map<String, Map<Long, Double>> hourly, String coin, long at) {
        Quote hour = hourlyQuote(hourly == null ? null : hourly.get(coin), Math.floorDiv(at, HOUR_MS) * HOUR_MS / 1000);
        if (hour != null) return hour.price;
        LocalDate previousDay = LocalDate.ofEpochDay(Math.floorDiv(at, DAY_MS)).minusDays(1);
        Quote day = dailyQuote(daily == null ? null : daily.get(coin), previousDay);
        return day == null ? null : day.price;
    }
}
