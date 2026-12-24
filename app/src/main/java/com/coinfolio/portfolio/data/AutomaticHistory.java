package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.*;

import com.coinfolio.portfolio.domain.*;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Plans bounded, cancellable requests for gaps in an already loaded price book. */
public final class AutomaticHistory {
    public static final int COINBASE = 0, GECKO = 1, BINANCE = 2;
    private static final int SOURCES = 3;
    public static final long HOUR = 3600;
    private static final long DAY = 86400;
    private static final long DAY_MS = DAY * 1000;
    private static final int MAX_PAGES = 320;
    public static final long MAX_SESSION_MILLIS = 120_000;
    private static final int RECENT_DAYS = 30;
    private static final long MISSING_DAY_PAUSE = 7 * DAY_MS;

    public interface Store {
        public Map<Long, Double> quotes(String coin, boolean hourly, long from, long to);
        public boolean attempted(String coin, boolean hourly, int source, long point, long now);
        public void save(Page page, Map<Long, Double> points, long retryAt);
        public long pauseUntil(int source);
        public void pause(int source, long until);
    }

    public interface Gateway {
        public Map<Long, Double> fetch(Page page) throws IOException;

        /** How many milliseconds apart the requests to {@code source} go, so that it does not answer with its limit. */
        default long spacing(int source) {
            return source==GECKO?2500:source==BINANCE?250:450;
        }
    }

    public static final class Page {
        public final String coin;
        public final boolean hourly;
        public final int source;
        public final long from, through, step;

        public Page(String coin, boolean hourly, int source, long from, long through) {
            this.coin = coin;
            this.hourly = hourly;
            this.source = source;
            this.from = from;
            this.through = through;
            step = hourly ? HOUR : DAY;
        }

        public LocalDate firstDate() { return LocalDate.ofEpochDay(from / DAY); }
        public LocalDate lastDate() { return LocalDate.ofEpochDay(through / DAY); }
    }

    private final Store store;
    private final Gateway gateway;

    public AutomaticHistory(Store store, Gateway gateway) {
        this.store = store;
        this.gateway = gateway;
    }

    public static Map<String, Long> starts(
            List<Portfolio.Purchase> purchases, List<Portfolio.BalanceOperation> operations) {
        Map<String, Long> first = new LinkedHashMap<>();
        purchases.forEach(p -> first.merge(p.coin, midnight(p.date), Math::min));
        operations.forEach(o -> first.merge(o.coin, midnight(o.date), Math::min));
        return first;
    }

    private static long midnight(String date) {
        return LocalDate.parse(date).toEpochDay() * DAY;
    }

    public static Gateway providers(HistoricalPriceClient.Cancellation cancel) {
        CoinbaseHistoricalPriceClient.HistorySession coinbase =
            new CoinbaseHistoricalPriceClient.HistorySession(cancel);
        return page -> {
            if (page.source == BINANCE) {
                if (page.hourly) return BinanceHistoryClient.hourly(page.coin, page.from, page.through, cancel);
                Map<Long, Double> points = new LinkedHashMap<>();
                BinanceHistoryClient.daily(page.coin, page.firstDate(), page.lastDate(), cancel)
                        .forEach((date, price) -> points.put(midnight(date), price));
                return points;
            }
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

    public Map<String, Map<String, Double>> daily(Map<String, Long> starts, long now) {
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

    public Map<String, Map<Long, Double>> hourly(Map<String, Long> starts, long now) {
        long end = now / 1000 / HOUR * HOUR;
        Map<String, Map<Long, Double>> result = new LinkedHashMap<>();
        starts.forEach((coin, first) -> result.put(coin,
                Collections.unmodifiableMap(store.quotes(coin, true, end - 23*HOUR, end))));
        return Collections.unmodifiableMap(result);
    }

    public static class ProviderFailure extends IOException {
        public final int status;
        public ProviderFailure(String message,int status){super(message);this.status=status;}
    }

    public enum Status { DONE, LIMIT, RETRY, CONTINUE }

    public static final class Outcome {
        public Status status=Status.DONE;
        public int processed;
        /** The pages whose answer is kept (prices, or that the provider has none): what the next session skips. */
        public int saved;
        public long retryAt;
        /** The session stopped at its limit of pages or time with pages still to ask for. */
        public boolean hasDeferredRequests;
    }

    public boolean fill(Map<String, Long> starts, long now, boolean hourly, Runnable changed,
                 HistoricalPriceClient.Cancellation cancel) throws IOException {
        Run run=new Run(now,cancel,changed);
        run.stage(starts,hourly,hourly?0:day(now)-365*DAY,hourly?now/1000/HOUR*HOUR:day(now)-DAY);
        // Older than a year: CoinGecko's free API stops there, Binance and Coinbase do not.
        if(!hourly)run.stage(starts,false,0,day(now)-366*DAY,BINANCE,COINBASE);
        return run.outcome.status!=Status.DONE;
    }

    public Outcome refresh(Map<String, Long> starts,long now,boolean hourlyFirst,Runnable changed,
                    HistoricalPriceClient.Cancellation cancel) throws IOException {
        Run run=new Run(now,cancel,changed);
        long today=day(now), latestHour=now/1000/HOUR*HOUR;
        if(hourlyFirst)run.stage(starts,true,0,latestHour);
        run.stage(starts,false,today-RECENT_DAYS*DAY,today-DAY);
        if(!hourlyFirst)run.stage(starts,true,0,latestHour);
        run.stage(starts,false,today-365*DAY,today-(RECENT_DAYS+1)*DAY);
        run.stage(starts,false,0,today-366*DAY,BINANCE,COINBASE);
        return run.outcome;
    }

    private final class Run {
        public final Outcome outcome=new Outcome();
        public final long now,deadline=System.nanoTime()+MAX_SESSION_MILLIS*1_000_000L;
        public final long[] nextRequest=new long[SOURCES];
        public final int[] failures=new int[SOURCES];
        public final boolean[] suspended=new boolean[SOURCES];
        public final java.util.Set<String> absentAssets=new java.util.HashSet<>();
        public final HistoricalPriceClient.Cancellation cancel;
        public final Runnable changed;
        public Run(long now,HistoricalPriceClient.Cancellation cancel,Runnable changed){
            this.now=now;this.cancel=cancel;this.changed=changed;
        }

        public void stage(Map<String, Long> starts, boolean hourly, long floor, long ceiling, int... providers)
                throws IOException {
            for(int source:providers.length==0?new int[]{BINANCE,COINBASE,GECKO}:providers){
                if(suspended[source])continue;
                long paused=store.pauseUntil(source);
                List<Page> pending=plan(starts,now,hourly,source,floor,ceiling);
                if(pending.isEmpty())continue;
                if(paused>now){
                    outcome.status=Status.LIMIT;outcome.retryAt=Math.max(outcome.retryAt,paused);
                    suspended[source]=true;continue;
                }
                for(Page page:pending){
                    if(absentAssets.contains(source+"/"+page.coin))continue;
                    cancel.check();
                    if(outcome.processed>=MAX_PAGES || System.nanoTime()>=deadline){
                        outcome.hasDeferredRequests=true;
                        if(outcome.status==Status.DONE)outcome.status=Status.CONTINUE;
                        return;
                    }
                    try {
                        Map<Long,Double> prices=fetchPage(page);
                        failures[source]=0;
                        cancel.check();
                        long pause=hourly?30*60_000L:
                                page.through>=day(now)-2*DAY?6*60*60_000L:MISSING_DAY_PAUSE;
                        store.save(page,prices,now+pause);
                        outcome.saved++;
                    }catch(HistoryRateLimit limit){
                        long retryAt=Math.max(now+60_000,limit.retryAt);
                        store.pause(source,retryAt);
                        outcome.status=Status.LIMIT;outcome.retryAt=Math.max(outcome.retryAt,retryAt);
                        suspended[source]=true;
                    }catch(IOException unavailable){
                        cancel.check();
                        int code=unavailable instanceof ProviderFailure?((ProviderFailure)unavailable).status:0;
                        if(code==404){
                            absentAssets.add(source+"/"+page.coin);
                            store.save(page,Collections.emptyMap(),now+MISSING_DAY_PAUSE);
                            outcome.saved++;
                        }else{
                            if(outcome.status!=Status.LIMIT)outcome.status=Status.RETRY;
                            if(code==401||code==403||++failures[source]>=3)suspended[source]=true;
                        }
                    }
                    outcome.processed++;
                    changed.run();
                    if(suspended[source])break;
                }
            }
        }

        private Map<Long, Double> fetchPage(Page page) throws IOException {
            int source=page.source;
            for(int attempt=0;;attempt++){
                long wait=nextRequest[source]-System.nanoTime()/1_000_000;
                if(wait>0)cancel.pause(wait);
                nextRequest[source]=System.nanoTime()/1_000_000+gateway.spacing(source);
                try{return gateway.fetch(page);}
                catch(HistoryRateLimit limit){throw limit;}
                catch(IOException temporary){
                    cancel.check();
                    int code=temporary instanceof ProviderFailure?((ProviderFailure)temporary).status:0;
                    if(attempt!=0||System.nanoTime()>=deadline||code>=400&&code<500)throw temporary;
                    cancel.pause(900);
                }
            }
        }
    }

    private List<Page> plan(Map<String, Long> starts, long now, boolean hourly, int source,long floor,long ceiling) {
        long end = ceiling;
        long step = hourly ? HOUR : DAY;
        List<Page> pages = new ArrayList<>();
        for (Map.Entry<String, Long> entry : starts.entrySet()) {
            String coin = entry.getKey();
            if (source == COINBASE && !CoinbaseHistoricalPriceClient.hasMapping(coin)) continue;
            if (source == BINANCE && !BinanceHistoryClient.hasMapping(coin)) continue;
            long minimum = hourly ? Math.max(end - 23*HOUR,entry.getValue()+HOUR) : Math.max(0, entry.getValue());
            minimum=Math.max(minimum,floor);
            if(minimum>end)continue;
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
        if (source==GECKO) recent=Comparator.comparing((Page p)->CoinbaseHistoricalPriceClient.hasMapping(p.coin)
                || BinanceHistoryClient.hasMapping(p.coin)).thenComparing(recent);
        pages.sort(recent);
        return pages;
    }

    private static long day(long now) { return Math.floorDiv(now, DAY_MS) * DAY; }
}
