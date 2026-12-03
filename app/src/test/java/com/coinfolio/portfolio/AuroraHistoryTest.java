package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import com.coinfolio.portfolio.domain.*;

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
