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
        HistorySeries.Point point=new HistorySeries.Point(last.at,last.totalValue,last.invested,null,null,null);
        assertEquals(20.75,point.profit(),0);
        assertEquals(45.10869565,point.returnPercent(),1e-8);
        HistoricalReconstruction.Result eth=HistoricalReconstruction.reconstructCached(ledger,fees,quotes,"2024-02-22","ethereum");
        assertEquals(2,eth.records.size());
        assertEquals(3,eth.records.get(1).quantity,0);
        assertEquals(7,eth.records.get(1).tradeAverage,0);
        assertEquals(10,eth.records.get(1).marketPrice,0);
    }

    @Test public void allSixRangesAndNoInventedIntradayTrades() {
        List<Portfolio.Purchase> ledger=Arrays.asList(buy("b","bitcoin","2014-01-01",1,50,50),
                buy("later","bitcoin","2026-11-24",1,70,70));
        Map<String,Map<String,Double>> daily=Collections.singletonMap("bitcoin",
                Collections.singletonMap("2014-01-01",50d));
        long last=NOW/3_600_000*3600;
        Map<String,Map<Long,Double>> hourly=Collections.singletonMap("bitcoin",
                Map.of(last-17*3600,65d,last-3600,71d));
        HistorySeries series=HistorySeries.build(ledger,Collections.emptyList(),daily,hourly,
                Collections.singletonMap("bitcoin",70d),NOW,NOW,"bitcoin");
        assertEquals(2,series.frame("all").known);
        assertEquals(140d,series.frame("all").points.get(series.frame("all").points.size()-1).value,0);
        assertEquals(1,series.frame("1d").known);
        assertNull(series.frame("1d").points.get(22).value);
        assertEquals(65d,series.frame("1d").points.get(6).value,0);
        assertTrue(series.frame("all").points.size()>3660);
        assertEquals(7,series.frame("7d").points.size());
        assertEquals(31,series.frame("1m").points.size());
        assertEquals(92,series.frame("3m").points.size());
        assertEquals(365,series.frame("1y").points.size());
        List<Portfolio.Purchase> unchanged=ledger.subList(0,1);
        HistorySeries known=HistorySeries.build(unchanged,Collections.emptyList(),daily,hourly,
                Collections.emptyMap(),0,NOW,"bitcoin");
        assertEquals(2,known.frame("1d").known);
        assertEquals(24,known.frame("1d").points.size());
        assertTrue(known.frame("1d").partial);
    }

    @Test public void renderingKeepsEdgesExtremaAndGaps() {
        List<HistorySeries.Point> data = new ArrayList<>();
        for(int i=0;i<4000;i++)data.add(new HistorySeries.Point(i,i==2000?null:i==1500?65d:i==3999?2d:3d,1,null,null,null));
        HistorySeries.Frame f=new HistorySeries.Frame(data);
        assertTrue(f.falling);assertTrue(f.partial);assertEquals(65,f.maximum,0);
        assertEquals(4000,f.points.size());
        assertTrue(f.drawing.size()<2000);
        assertTrue(f.drawing.stream().anyMatch(p->p.at==2000&&p.value==null));
        assertTrue(f.drawing.stream().anyMatch(p->p.at==1500&&p.value==65));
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
