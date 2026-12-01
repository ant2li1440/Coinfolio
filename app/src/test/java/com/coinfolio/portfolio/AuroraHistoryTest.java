package com.coinfolio.portfolio;

import static org.junit.Assert.*;

import java.time.Instant;
import java.util.*;
import org.junit.Test;

public class AuroraHistoryTest {
    private static final long NOW=Instant.parse("2026-11-24T15:30:00Z").toEpochMilli();
    private static final long DAY=86400;
    private static Portfolio.Purchase buy(String id,String coin,String date,double quantity,double price,double actual){
        return new Portfolio.Purchase(id,coin,quantity,price,date,actual);
    }

    @Test public void latePurchaseFeesAndMissingPrices() {
        List<Portfolio.Purchase> ledger=Arrays.asList(buy("b","bitcoin","2021-10-30",2,10,22),
                buy("e","ethereum","2024-02-21",3,7,24));
        List<Portfolio.BalanceOperation> fees=Collections.singletonList(
                new Portfolio.BalanceOperation("fee","bitcoin","fee",-.25,"2024-02-22",""));
        Map<String,Map<String,Double>> quotes=new HashMap<>();
        Map<String,Double> bitcoin=new HashMap<>();
        bitcoin.put("2021-10-30",12d);bitcoin.put("2024-02-21",20d);
        bitcoin.put("2024-02-22",21d);
        quotes.put("bitcoin",bitcoin);
        quotes.put("ethereum",Collections.singletonMap("2024-02-22",10d));
        HistoricalReconstruction.Result r=HistoricalReconstruction.reconstructCached(ledger,fees,quotes,"2024-02-22",null);
        HistoricalReconstruction.Record first=r.records.get(0), incomplete=r.records.get(r.records.size()-2),last=r.records.get(r.records.size()-1);
        assertEquals("2021-10-30",r.firstDate);
        assertEquals(24,first.totalValue,0); assertEquals(22,first.invested,0);
        assertNull(incomplete.totalValue); assertEquals(Collections.singletonList("ethereum"),incomplete.missingCoins);
        assertEquals(66.75,last.totalValue,0); assertEquals(46,last.invested,0);
        HistoricalReconstruction.Result eth=HistoricalReconstruction.reconstructCached(ledger,fees,quotes,"2024-02-22","ethereum");
        assertEquals(2,eth.records.size());
        assertEquals(3,eth.records.get(1).quantity,0);
        assertEquals(7,eth.records.get(1).tradeAverage,0);
        assertEquals(10,eth.records.get(1).marketPrice,0);
    }

    @Test public void incrementalPlanSkipsStoredCandlesAndHonorsServerBackoff() throws Exception {
        MemoryStore store=new MemoryStore();
        long today=NOW/1000/DAY*DAY;
        Map<String,Long> starts=Collections.singletonMap("bitcoin",today-3*DAY);
        List<AutomaticHistory.Page> requests=new ArrayList<>();
        AutomaticHistory engine=new AutomaticHistory(store,p->{
            requests.add(p);
            Map<Long,Double> data=new HashMap<>();
            for(long day=p.from;day<=p.through;day+=p.step)data.put(day,200d);
            return data;
        });
        HistoricalPriceClient.Cancellation token=new HistoricalPriceClient.Cancellation();
        store.prices.put(today-2*DAY,201d);
        assertFalse(engine.fill(starts,NOW,false,()->{},token));
        assertEquals(2,requests.size());
        assertEquals(201d,store.prices.get(today-2*DAY),0);
        assertFalse(engine.fill(starts,NOW,false,()->{},token));
        assertEquals(2,requests.size());
        MemoryStore rate=new MemoryStore();
        AutomaticHistory denied=new AutomaticHistory(rate,p->{throw new HistoryRateLimit(NOW+8*60_000L);});
        assertTrue(denied.fill(starts,NOW,false,()->{},token));
        assertEquals(NOW+8*60_000L,rate.pauseUntil(AutomaticHistory.COINBASE));
        assertEquals(NOW+8*60_000L,rate.pauseUntil(AutomaticHistory.GECKO));
        assertEquals(NOW+8*60_000L,rate.pauseUntil(AutomaticHistory.BINANCE));
    }

    private static final class MemoryStore implements AutomaticHistory.Store {
        final Map<Long,Double> prices=new HashMap<>();
        final long[] pause=new long[3];
        public Map<Long,Double> quotes(String coin,boolean hourly,long from,long to) {return prices;}
        public boolean attempted(String coin,boolean hourly,int source,long point,long now){return false;}
        public void save(AutomaticHistory.Page page,Map<Long,Double> points,long retryAt){points.forEach(prices::putIfAbsent);}
        public long pauseUntil(int source){return pause[source];}
        public void pause(int source,long until){pause[source]=until;}
    }
}
