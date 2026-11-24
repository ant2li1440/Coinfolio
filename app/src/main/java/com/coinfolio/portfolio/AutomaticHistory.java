package com.coinfolio.portfolio;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Plans bounded, cancellable requests for gaps in an already loaded price book. */
final class AutomaticHistory {
    static final int COINBASE = 0, GECKO = 1;
    static final long HOUR = 3600;
    private static final long DAY = 86400;
    private static final long DAY_MS = DAY * 1000;
    private static final int MAX_PAGES = 500;
    private static final long MISSING_DAY_PAUSE = 7 * DAY_MS;

    interface Store {
        Map<Long, Double> quotes(String coin, boolean hourly, long from, long to);
        boolean attempted(String coin, boolean hourly, int source, long point, long now);
        void save(Page page, Map<Long, Double> points, long retryAt);
        long pauseUntil(int source);
        void pause(int source, long until);
    }

    interface Gateway {
        Map<Long, Double> fetch(Page page) throws IOException;
    }

    static final class Page {
        final String coin;
        final boolean hourly;
        final int source;
        final long from, through, step;

        Page(String coin, boolean hourly, int source, long from, long through) {
            this.coin = coin;
            this.hourly = hourly;
            this.source = source;
            this.from = from;
            this.through = through;
            step = hourly ? HOUR : DAY;
        }

        LocalDate firstDate() { return LocalDate.ofEpochDay(from / DAY); }
        LocalDate lastDate() { return LocalDate.ofEpochDay(through / DAY); }
    }

    private final Store store;
    private final Gateway gateway;

    AutomaticHistory(Store store, Gateway gateway) {
        this.store = store;
        this.gateway = gateway;
    }

    static Map<String, Long> starts(List<Portfolio.Purchase> purchases, List<Portfolio.BalanceOperation> operations) {
        Map<String, Long> first = new LinkedHashMap<>();
        purchases.forEach(p -> first.merge(p.coin, midnight(p.date), Math::min));
        operations.forEach(o -> first.merge(o.coin, midnight(o.date), Math::min));
        return first;
    }

    private static long midnight(String date) {
        return LocalDate.parse(date).toEpochDay() * DAY;
    }

    static Gateway providers(HistoricalPriceClient.Cancellation cancel) {
        CoinbaseHistoricalPriceClient.HistorySession coinbase = new CoinbaseHistoricalPriceClient.HistorySession(cancel);
        return page -> {
            if (page.hourly) return page.source == COINBASE
                    ? coinbase.hourly(page.coin, page.from, page.through)
                    : HistoricalPriceClient.fetchHourlyPage(page.coin, page.from, page.through,cancel);
            Map<String, Double> daily = page.source == COINBASE
                    ? coinbase.daily(page.coin, page.firstDate(), page.lastDate())
                    : HistoricalPriceClient.fetchDailyPage(page.coin, page.firstDate(), page.lastDate(), cancel);
            Map<Long, Double> points = new LinkedHashMap<>();
            daily.forEach((date, price) -> points.put(midnight(date), price));
            return points;
        };
    }

    Map<String, Map<String, Double>> daily(Map<String, Long> starts, long now) {
        Map<String, Map<String, Double>> result = new LinkedHashMap<>();
        long end = day(now) - DAY;
        starts.forEach((coin, first) -> {
            Map<String, Double> prices = new LinkedHashMap<>();
            store.quotes(coin, false, first, end).forEach((at, price) ->
                    prices.put(LocalDate.ofEpochDay(at / DAY).toString(), price));
            result.put(coin, Collections.unmodifiableMap(prices));
        });
        return Collections.unmodifiableMap(result);
    }

    Map<String, Map<Long, Double>> hourly(Map<String, Long> starts, long now) {
        long end = now / 1000 / HOUR * HOUR;
        Map<String, Map<Long, Double>> result = new LinkedHashMap<>();
        starts.forEach((coin, first) -> result.put(coin,
                Collections.unmodifiableMap(store.quotes(coin, true, end - 23*HOUR, end))));
        return Collections.unmodifiableMap(result);
    }

    boolean fill(Map<String, Long> starts, long now, boolean hourly, Runnable changed,
                 HistoricalPriceClient.Cancellation cancel) throws IOException {
        int pagesLeft = MAX_PAGES;
        boolean incomplete = false;
        for (int source : new int[]{COINBASE, GECKO}) {
            if (store.pauseUntil(source) > now) { incomplete = true; continue; }
            List<Page> pending = plan(starts, now, hourly, source);
            long nextRequest = 0;
            int consecutiveFailures=0;
            for (Page page : pending) {
                cancel.check();
                if (pagesLeft-- == 0) return true;
                long wait = nextRequest - System.nanoTime() / 1_000_000;
                if (wait > 0) cancel.pause(wait);
                nextRequest = System.nanoTime() / 1_000_000 + (source == GECKO ? 2500 : 400);
                try {
                    Map<Long, Double> prices = gateway.fetch(page);
                    cancel.check();
                    consecutiveFailures=0;
                    long pause = hourly ? 30 * 60_000L
                            : page.through >= day(now) - 2*DAY ? 6 * 60 * 60_000L : MISSING_DAY_PAUSE;
                    store.save(page, prices, now + pause);
                    if (!prices.isEmpty()) changed.run();
                } catch (HistoryRateLimit limit) {
                    store.pause(source, Math.max(limit.retryAt, now + 5 * 60_000L));
                    incomplete = true;
                    break;
                } catch (IOException failure) {
                    cancel.check();
                    // A lost connection, denied endpoint or failed identity is never treated as a
                    // missing candle. Retry on a later visit with cooldown, not in a request loop.
                    store.save(page, Collections.emptyMap(), now + 30 * 60_000L);
                    incomplete = true;
                    if (++consecutiveFailures>=3 || source == GECKO) {
                        store.pause(source, now + 5 * 60_000L);
                        break;
                    }
                }
            }
        }
        return incomplete;
    }

    private List<Page> plan(Map<String, Long> starts, long now, boolean hourly, int source) {
        long today = day(now);
        long end = hourly ? now / 1000 / HOUR * HOUR : today - DAY;
        long step = hourly ? HOUR : DAY;
        List<Page> pages = new ArrayList<>();
        for (Map.Entry<String, Long> entry : starts.entrySet()) {
            String coin = entry.getKey();
            if (source == COINBASE && !CoinbaseHistoricalPriceClient.hasMapping(coin)) continue;
            long minimum = hourly ? Math.max(end - 23*HOUR,entry.getValue()+HOUR) : Math.max(0, entry.getValue());
            if (source == GECKO && !hourly) minimum = Math.max(minimum, today - 365*DAY);
            Map<Long, Double> saved = store.quotes(coin, hourly, minimum, end);
            long through = -1;
            for (long point = end; point >= minimum; point -= step) {
                boolean needed = !saved.containsKey(point) && !store.attempted(coin, hourly, source, point, now);
                if (needed && through < 0) through = point;
                if (through >= 0 && (!needed || point == minimum || (through-point)/step == 298)) {
                    pages.add(new Page(coin, hourly, source, needed ? point : point+step, through));
                    through = -1;
                }
            }
        }
        Comparator<Page> recent=Comparator.comparingLong((Page p) -> p.through).reversed();
        if (source==GECKO) recent=Comparator.comparing((Page p)->CoinbaseHistoricalPriceClient.hasMapping(p.coin)).thenComparing(recent);
        pages.sort(recent);
        return pages;
    }

    private static long day(long now) { return Math.floorDiv(now, DAY_MS) * DAY; }
}
