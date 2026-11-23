package com.coinfolio.portfolio;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class Aurora203Test {
    @Test public void topFiveAndRemainderUseTheCompletePortfolioDenominator() {
        List<Portfolio.Purchase> buys=new ArrayList<>();
        Map<String,Double> quotes=new HashMap<>();
        for(int i=1;i<=8;i++){
            String id="coin-"+i;
            buys.add(new Portfolio.Purchase("p"+i,id,1,3,"2025-04-03",3));
            quotes.put(id,(double)i);
        }
        PortfolioAnalytics.Snapshot full=PortfolioAnalytics.calculate(Portfolio.holdings(buys),quotes,null);
        List<AnalyticsBreakdown.Part> mix=AnalyticsBreakdown.parts(full,false);
        assertEquals(6,mix.size());
        assertEquals("coin-8",mix.get(0).coin);
        assertNull(mix.get(5).coin);
        assertEquals(6,mix.get(5).value,0);
        assertEquals(100,mix.stream().mapToDouble(p->p.share).sum(),1e-9);
        assertEquals(8,AnalyticsBreakdown.scale(full.rows),0);
        for(int i=0;i<4;i++)assertEquals("coin-8",AnalyticsBreakdown.order(full,i).get(0).coin);
        quotes.remove("coin-8");
        PortfolioAnalytics.Snapshot partial=PortfolioAnalytics.calculate(Portfolio.holdings(buys),quotes,null);
        assertTrue(AnalyticsBreakdown.parts(partial,false).isEmpty());
        assertEquals("coin-8",AnalyticsBreakdown.order(partial,0).get(7).coin);
        assertEquals(24,AnalyticsBreakdown.parts(partial,true).stream().mapToDouble(p->p.value).sum(),0);
    }
    @Test public void freshCacheAndDisabledAutomationSuppressNetwork() {
        long now=8000000, fresh=now-120000;
        assertFalse(QuoteRefreshPolicy.shouldFetch(false,true,true,now,fresh,5,Long.MAX_VALUE));
        assertTrue(QuoteRefreshPolicy.shouldFetch(false,true,false,now,fresh,5,Long.MAX_VALUE));
        assertTrue(QuoteRefreshPolicy.shouldFetch(false,true,true,now,now-300000,5,Long.MAX_VALUE));
        assertFalse(QuoteRefreshPolicy.shouldFetch(false,false,false,now,0,5,Long.MAX_VALUE));
        assertTrue(QuoteRefreshPolicy.shouldFetch(true,false,true,now,fresh,60,0));
        assertFalse(QuoteRefreshPolicy.shouldFetch(false,true,false,now,0,15,61000));
        assertEquals(0,QuoteRefreshPolicy.remaining(now,now+1,5));
        assertEquals(5,QuoteRefreshPolicy.minutes(23));
    }
    @Test public void observedRangesExcludeOutOfWindowAndFuturePoints() {
        long now=BalanceHistory.timestamp("2026-11-22T18:32:00Z"),day=86400000L;
        List<BalanceHistory.Record> values=new ArrayList<>();
        for(int d=-8;d<2;d++)values.add(new BalanceHistory.Record(now+d*day,80+d,73));
        assertEquals(2,HistoricalChartRange.observations(values,"1d",now).size());
        assertEquals(8,HistoricalChartRange.observations(values,"7d",now).size());
        assertEquals(9,HistoricalChartRange.observations(values,"all",now).size());
    }
}
