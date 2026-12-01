package com.coinfolio.portfolio;

import org.junit.Test;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public final class HistoryCoverageTest {
    private static final long NOW=Instant.parse("2026-11-25T14:41:00Z").toEpochMilli();
    private static final long DAY=86400;

    @Test public void aPartialDayRetainsKnownUsdButHasNoFullProfit() {
        List<Portfolio.Purchase> buys=List.of(
                new Portfolio.Purchase("first","bitcoin",2,10,"2021-10-30",20),
                new Portfolio.Purchase("second","bitcoin",3,12,"2024-01-01",36),
                new Portfolio.Purchase("late","ethereum",2,20,"2026-11-23",41));
        var changes=List.of(new Portfolio.BalanceOperation("adjust","bitcoin","adjustment",-1,"2026-11-24",""));
        var book=Map.of("bitcoin",Map.of("2021-10-30",15d,"2026-11-22",27d,"2026-11-23",30d,"2026-11-24",32d),
                "ethereum",Map.of("2026-11-24",27d));
        var history=HistoricalReconstruction.reconstruct(buys,changes,book,"2026-11-24",null);
        assertEquals("2021-10-30",history.firstDate);
        assertEquals(30,history.records.get(0).totalValue,0);
        var at=history.records.size();
        assertEquals(135,history.records.get(at-3).totalValue,0);
        assertNull(history.records.get(at-2).totalValue);
        assertEquals(150,history.records.get(at-2).knownValue,0);
        assertEquals(97,history.records.get(at-2).invested,0);
        assertEquals(182,history.records.get(at-1).totalValue,0);
        var daily=HistorySeries.build(buys,changes,book,Map.of(),Map.of(),0,NOW,null).frame("7d");
        var partial=daily.points.get(daily.points.size()-3);
        assertNull(partial.profit());
        assertNull(partial.returnPercent());
        assertEquals(List.of("ethereum"),partial.unavailable);
        assertFalse(partial.joins(daily.points.get(daily.points.size()-2)));
        var complete=daily.points.get(daily.points.size()-2);
        assertEquals(85,complete.profit(),0);
        assertEquals(100*85d/97,complete.returnPercent(),1e-10);
    }

    @Test public void snapshotsRetainRealTimeAndAnAbsentHourBreaksTheLine() {
        var frame=HistorySeries.observed(List.of(new BalanceHistory.Record(NOW-4_100_000,21,10),
                new BalanceHistory.Record(NOW-1_000_000,24,10)),List.of(),NOW);
        assertEquals(NOW-86_400_000,frame.start);
        assertEquals(NOW,frame.end);
        assertEquals(2,frame.known);
        var points=frame.points.stream().filter(p->p.value!=null).toArray(HistorySeries.Point[]::new);
        assertEquals(NOW-4_100_000,points[0].at);
        assertEquals(14,points[1].profit(),0);
        assertEquals(2,HistorySeries.observed(List.of(),List.of(
                new BalanceHistory.Record(NOW-4_100_000,21,10),
                new BalanceHistory.Record(NOW-1_000_000,24,10)),NOW).known);
        assertTrue(frame.partial);
    }

    @Test public void queueRetriesTemporaryErrorsAndDoesNotRefetchPersistedCandles() throws IOException {
        long day=LocalDate.parse("2026-11-25").toEpochDay()*DAY;
        var starts=Map.of("bitcoin",day-3*DAY);
        var store=new MemoryStore();
        int[] attempts={0};
        var loader=new AutomaticHistory(store,page->{
            if(attempts[0]++==0)throw new AutomaticHistory.ProviderFailure("temporary",503);
            return values(page);
        });
        assertFalse(loader.fill(starts,NOW,false,()->{},new HistoricalPriceClient.Cancellation()));
        assertEquals(2,attempts[0]);
        assertFalse(loader.fill(starts,NOW,false,()->{},new HistoricalPriceClient.Cancellation()));
        assertEquals(2,attempts[0]);
    }

    @Test public void respects429WhileTheOtherProviderStillFillsTheGap() throws IOException {
        long day=LocalDate.parse("2026-11-25").toEpochDay()*DAY;
        var starts=Map.of("bitcoin",day-2*DAY);
        var store=new MemoryStore();
        List<Integer> sources=new ArrayList<>();
        var loader=new AutomaticHistory(store,page->{
            sources.add(page.source);
            if(page.source==AutomaticHistory.BINANCE)throw new HistoryRateLimit(NOW+80_000L);
            return values(page);
        });
        assertTrue(loader.fill(starts,NOW,false,()->{},new HistoricalPriceClient.Cancellation()));
        assertEquals(List.of(AutomaticHistory.BINANCE,AutomaticHistory.COINBASE),sources);
        assertEquals(NOW+80_000,store.pauseUntil(AutomaticHistory.BINANCE));
        assertFalse(loader.fill(starts,NOW+1000,false,()->{},new HistoricalPriceClient.Cancellation()));
        assertEquals(List.of(AutomaticHistory.BINANCE,AutomaticHistory.COINBASE),sources);
    }

    @Test public void olderThanAYearComesFromBinanceThenCoinbase() throws IOException {
        long day=LocalDate.parse("2026-11-25").toEpochDay()*DAY;
        var starts=Map.of("bitcoin",day-1200*DAY);
        var store=new MemoryStore();
        List<AutomaticHistory.Page> pages=new ArrayList<>();
        var loader=new AutomaticHistory(store,page->{pages.add(page);return values(page);});
        assertFalse(loader.fill(starts,NOW,false,()->{},new HistoricalPriceClient.Cancellation()));
        assertTrue(pages.stream().allMatch(p->p.source==AutomaticHistory.BINANCE));
        assertTrue(store.prices.containsKey(day-1200*DAY));
        assertTrue(store.prices.containsKey(day-DAY));
    }

    @Test public void retriesRateLimitedRangeOnlyAfterCooldown() throws IOException {
        long day=LocalDate.parse("2026-11-25").toEpochDay()*DAY;
        var starts=Map.of("unmapped-test-coin",day-DAY);
        var store=new MemoryStore();
        int[] requests={0};
        var loader=new AutomaticHistory(store,page->{
            if(requests[0]++==0)throw new HistoryRateLimit(NOW+80_000L);
            return values(page);
        });
        assertTrue(loader.fill(starts,NOW,false,()->{},new HistoricalPriceClient.Cancellation()));
        assertTrue(loader.fill(starts,NOW+1_000,false,()->{},new HistoricalPriceClient.Cancellation()));
        assertEquals(1,requests[0]);
        assertFalse(loader.fill(starts,NOW+90_000,false,()->{},new HistoricalPriceClient.Cancellation()));
        assertEquals(2,requests[0]);
        assertEquals(20,store.prices.get(day-DAY),0);
    }

    private Map<Long,Double> values(AutomaticHistory.Page page){
        Map<Long,Double> prices=new HashMap<>();
        for(long at=page.from;at<=page.through;at+=page.step)prices.put(at,20d);
        return prices;
    }

    private static final class MemoryStore implements AutomaticHistory.Store {
        final Map<Long,Double> prices=new HashMap<>();
        final long[] cooldowns=new long[3];
        public Map<Long,Double> quotes(String coin,boolean hourly,long from,long to){return prices;}
        public boolean attempted(String coin,boolean hourly,int source,long point,long now){return false;}
        public void save(AutomaticHistory.Page page,Map<Long,Double> points,long retryAt){points.forEach(prices::putIfAbsent);}
        public long pauseUntil(int source){return cooldowns[source];}
        public void pause(int source,long until){cooldowns[source]=until;}
    }
}
