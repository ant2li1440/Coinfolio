package com.coinfolio.portfolio.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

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
        private final double baseGrowth;

        public Frame(List<Point> points, List<Trade> trades, long start, long end, boolean hourly) {
            this.points = Collections.unmodifiableList(points);
            this.trades = Collections.unmodifiableList(trades);
            this.start = start; this.end = end; this.hourly = hourly;
            Point first = firstValued();
            baseGrowth = first == null ? 1 : first.growth;
        }

        public Point firstValued() { for (Point p : points) if (p.valued()) return p; return null; }

        public Point lastValued() {
            for (int i = points.size() - 1; i >= 0; i--) if (points.get(i).valued()) return points.get(i);
            return null;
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

    private PerformanceSeries(List<Point> days, List<Point> hours, List<Trade> trades, long now) {
        this.days = days; this.hours = hours; this.trades = trades; this.now = now;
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
        Ledger ledger = new Ledger(buys, changes);
        Chain chain = new Chain();
        List<Point> days = new ArrayList<>();
        for (LocalDate day = LocalDate.parse(first); day.isBefore(today); day = day.plusDays(1)) {
            String date = day.toString();
            Flows cash = ledger.advanceThrough(date);
            Map<String, Quote> quotes = new HashMap<>();
            for (String c : ledger.coins()) quotes.put(c, dailyQuote(dailyPrices.get(c), day));
            days.add(chain.point((day.toEpochDay() + 1) * DAY_MS - 1, ledger, quotes, cash, coin, false));
        }
        Ledger todayLedger = ledger;
        Flows todayCash = todayLedger.advanceThrough(today.toString());
        Map<String, Quote> todayQuotes = new HashMap<>();
        boolean freshLive = quoteTime > 0 && now - quoteTime <= LIVE_FRESH_MS;
        long latestHour = Math.floorDiv(now, HOUR_MS) * HOUR_MS;
        for (String c : todayLedger.coins()) {
            Double price = livePrices.get(c);
            boolean usable = price != null && price > 0 && Double.isFinite(price);
            Quote q;
            if (usable && freshLive) q = new Quote(price, false);
            else {
                // A stale live quote must not override a newer market close.
                Quote hour = hourlyQuote(hourlyPrices.get(c), latestHour / 1000);
                if (hour != null && (!usable || quoteTime < latestHour - MAX_CARRY_HOURS * HOUR_MS)) q = hour;
                else if (usable) q = new Quote(price, true);
                else {
                    Quote day = dailyQuote(dailyPrices.get(c), today);
                    q = day == null ? null : new Quote(day.price, true);
                }
            }
            todayQuotes.put(c, q);
        }
        days.add(chain.point(now, todayLedger, todayQuotes, todayCash, coin, true));

        // ---- hourly points for the last 24 hours (ledger dates apply from 00:00 UTC)
        List<Point> hours = new ArrayList<>();
        long lastClose = Math.floorDiv(now, HOUR_MS) * HOUR_MS;
        Ledger hourLedger = new Ledger(buys, changes);
        Chain hourChain = new Chain();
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
        if (H_DAY.equals(horizon)) return new Frame(hours, tradesBetween(now - DAY_MS, now), now - DAY_MS, now, true);
        LocalDate today = LocalDate.ofEpochDay(Math.floorDiv(now, DAY_MS));
        LocalDate start;
        switch (horizon == null ? H_ALL : horizon) {
            case H_WEEK: start = today.minusDays(6); break;
            case H_MONTH: start = today.minusMonths(1).plusDays(1); break;
            case H_QUARTER: start = today.minusMonths(3).plusDays(1); break;
            case H_YEAR: start = today.minusYears(1).plusDays(1); break;
            case H_3Y: start = today.minusYears(3).plusDays(1); break;
            default: start = days.isEmpty() ? today : LocalDate.ofEpochDay(Math.floorDiv(days.get(0).at, DAY_MS));
        }
        long from = start.toEpochDay() * DAY_MS;
        List<Point> window = new ArrayList<>();
        for (Point p : days) if (p.at >= from) window.add(p);
        long first = days.isEmpty() ? from : Math.max(from, start.toEpochDay() * DAY_MS);
        return new Frame(window, tradesBetween(first, now), first, now, false);
    }

    private List<Trade> tradesBetween(long from, long to) {
        List<Trade> out = new ArrayList<>();
        for (Trade t : trades) if (t.at >= from - DAY_MS && t.at <= to) out.add(t);
        return out;
    }

    // ------------------------------------------------------------------ internals

    private static final class Quote {
        public final double price;
        public final boolean estimated;
        public Quote(double price, boolean estimated) { this.price = price; this.estimated = estimated; }
    }

    private static Quote dailyQuote(Map<String, Double> series, LocalDate day) {
        if (series == null) return null;
        for (int back = 0; back <= MAX_CARRY_DAYS; back++) {
            Double price = series.get(day.minusDays(back).toString());
            if (price != null && price > 0 && Double.isFinite(price)) return new Quote(price, back > 0);
        }
        return null;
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

    private static Quote hourlyQuote(Map<Long, Double> series, long closeSecond) {
        if (series == null) return null;
        for (int back = 0; back <= MAX_CARRY_HOURS; back++) {
            Double price = series.get(closeSecond - back * 3600L);
            if (price != null && price > 0 && Double.isFinite(price)) return new Quote(price, back > 0);
        }
        return null;
    }

    /** Cash and trades of the events applied in one step, per coin. */
    private static final class Flows {
        public final Map<String, Double> cash = new HashMap<>();
        public final Map<String, Double> bought = new HashMap<>();
        public final Map<String, Double> tradeValue = new HashMap<>();

        public final Map<String, Double> sold = new HashMap<>();
        public final Map<String, Double> saleValue = new HashMap<>();

        /** Quantity-weighted price of today's buys, else of today's sales, or null. */
        public Double tradePrice(String coin) {
            Double quantity = bought.get(coin), value = tradeValue.get(coin);
            if (quantity != null && quantity > 0 && value != null && value > 0) return value / quantity;
            quantity = sold.get(coin); value = saleValue.get(coin);
            return quantity == null || !(quantity > 0) || value == null || !(value > 0) ? null : value / quantity;
        }
    }

    /** Running per-coin totals, advanced one date at a time. */
    private static final class Ledger {
        private final List<Portfolio.Purchase> buys;
        private final List<Portfolio.BalanceOperation> changes;
        private final Map<String, Portfolio.Totals> totals = new LinkedHashMap<>();
        private final Map<String, Portfolio.Holding> holdings = new LinkedHashMap<>();
        private int nextBuy, nextChange;
        /** Realised profit of all coins so far, from sales at average cost. */
        public double realized() {
            double sum = 0;
            for (Portfolio.Holding h : holdings.values()) sum += h.realized;
            return sum;
        }

        public Ledger(List<Portfolio.Purchase> buys, List<Portfolio.BalanceOperation> changes) {
            this.buys = buys; this.changes = changes;
        }

        /** Applies every event dated on or before {@code date}, in date order. */
        public Flows advanceThrough(String date) {
            Flows flows = new Flows();
            java.util.Set<String> changed = new java.util.HashSet<>();
            while (true) {
                Portfolio.Purchase p = nextBuy < buys.size() && buys.get(nextBuy).date.compareTo(date) <= 0
                        ? buys.get(nextBuy) : null;
                Portfolio.BalanceOperation o = nextChange < changes.size()
                        && changes.get(nextChange).date.compareTo(date) <= 0 ? changes.get(nextChange) : null;
                if (p == null && o == null) break;
                if (p != null && (o == null || p.date.compareTo(o.date) <= 0)) {   // buys first on a date
                    nextBuy++;
                    totals.computeIfAbsent(p.coin, k -> new Portfolio.Totals()).add(p);
                    flows.cash.merge(p.coin, p.invested, Double::sum);
                    flows.bought.merge(p.coin, p.quantity, Double::sum);
                    flows.tradeValue.merge(p.coin, p.quantity * p.price, Double::sum);
                    changed.add(p.coin);
                } else {
                    nextChange++;
                    totals.computeIfAbsent(o.coin, k -> new Portfolio.Totals()).add(o);
                    if (o.isSale()) {
                        flows.cash.merge(o.coin, -o.proceeds, Double::sum);
                        flows.sold.merge(o.coin, o.soldQuantity(), Double::sum);
                        flows.saleValue.merge(o.coin, o.soldQuantity() * o.price, Double::sum);
                    }
                    changed.add(o.coin);
                }
            }
            for (String c : changed) holdings.put(c, totals.get(c).holding(c));
            return flows;
        }

        public Iterable<String> coins() { return holdings.keySet(); }
        public Portfolio.Holding holding(String coin) { return holdings.get(coin); }
    }

    /**
     * Chains time-weighted returns. A step with purchases is split at the purchase: the
     * bought coin's existing units are revalued at the known trade price, other coins at
     * the midpoint of their two valuations; new money then earns only what follows.
     * Coins that start or stop being valued (quote coverage) are left out of that step.
     */
    private static final class Chain {
        private double growth = 1;
        private final Map<String, Double> previousValue = new HashMap<>();
        private final Map<String, Double> previousQuantity = new HashMap<>();

        public Point point(long at, Ledger ledger, Map<String, Quote> quotes, Flows flows, String scope, boolean live) {
            double value = 0, invested = 0, gross = 0, v0 = 0, v1 = 0, middle = 0, flow = 0;
            boolean anyHeld = false, anyValued = false;
            TreeSet<String> excluded = new TreeSet<>(), estimated = new TreeSet<>();
            Map<String, Double> values = new HashMap<>(), quantities = new HashMap<>();
            Double price = null, average = null, quantity = null, cost = null;
            for (String c : ledger.coins()) {
                Portfolio.Holding h = ledger.holding(c);
                Quote q = quotes.get(c);
                if (scope != null) {
                    quantity = h.balanceValid ? h.quantity : null;
                    average = h.purchasedQuantity > 0 && Double.isFinite(h.tradeAverage) ? h.tradeAverage : null;
                    price = q == null ? null : q.price;
                    cost = h.cost;
                }
                quantities.put(c, h.balanceValid ? h.quantity : Double.NaN);
                Double coinValue;
                if (!h.balanceValid) coinValue = null;
                else if (h.quantity == 0) coinValue = 0.0;
                else coinValue = q == null ? null : h.quantity * q.price;
                if (coinValue != null && !Double.isFinite(coinValue)) coinValue = null;
                if (h.quantity != 0 || !h.balanceValid) anyHeld = true;
                if (coinValue == null) { excluded.add(c); continue; }
                if (h.quantity != 0) anyValued = true;
                if (q != null && q.estimated && h.quantity != 0) estimated.add(c);
                value += coinValue;
                invested += h.cost;
                gross += h.grossCost;
                values.put(c, coinValue);

                Double before = previousValue.get(c), heldBefore = previousQuantity.get(c);
                boolean wasHeld = heldBefore != null && heldBefore != 0;
                if (before == null && wasHeld) continue;      // just became valued: not a return
                double start = before == null ? 0 : before;
                boolean traded = flows.cash.containsKey(c);
                double net = flows.cash.getOrDefault(c, 0.0);           // buys in, sale proceeds out
                Double tradePrice = flows.tradePrice(c);
                v0 += start;
                v1 += coinValue;
                flow += net;
                if (!wasHeld) continue;                                  // nothing held before the trade
                if (traded) middle += tradePrice != null ? heldBefore * tradePrice : start;
                else middle += (start + coinValue) / 2;
            }
            double r;
            if (flow != 0) {
                // Split at the trade: holdings move to the trade price, then the new money
                // (or what is left after a sale) earns only what follows.
                double before = v0 > 0 ? middle / v0 : 1;
                double after = middle + flow > 0 ? v1 / (middle + flow) : 1;
                r = before * after - 1;
            } else {
                r = v0 > 0 ? v1 / v0 - 1 : 0;
            }
            if (Double.isFinite(r) && r > -1) growth *= 1 + r;
            previousValue.clear(); previousValue.putAll(values);
            previousQuantity.clear(); previousQuantity.putAll(quantities);
            Double shown = anyHeld && !anyValued ? null : Double.valueOf(value);
            if (scope != null && quantity != null && quantity > 0 && price == null) shown = null;
            return new Point(at, shown, invested, gross, ledger.realized(), growth, price, average, quantity, cost,
                    Collections.unmodifiableList(new ArrayList<>(excluded)),
                    Collections.unmodifiableList(new ArrayList<>(estimated)), live);
        }
    }
}
