package com.coinfolio.portfolio;

import org.junit.Test;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class UnifiedHistoryTest {
    private static final long NOW=at("2026-11-25T13:45:00Z");
    private static final long DAY=86_400_000L;
    private static final long HOUR=3_600_000L;
    private static final String BTC="bitcoin";
    private static final Portfolio.Purchase BUY=new Portfolio.Purchase("first",BTC,1,12800,"2021-10-30",12800);
    private static final String HOLDINGS=BalanceHistory.composition(Portfolio.holdings(List.of(BUY)));

    @Test public void preferredObservationsRetainExactTimeAndDoNotExpandTheAxisWithCost() {
        var earlier=logged("2026-11-23T23:00:00Z",2801,HOLDINGS);
        var later=logged("2026-11-23T23:42:00Z",2804,HOLDINGS);
        var sameInstant=logged("2026-11-23T23:42:00Z",9999,null);
        var changedHoldings=logged("2026-11-24T22:00:00Z",9000,
                BalanceHistory.composition(List.of(new Portfolio.Holding(BTC,2,12800))));
        var wrongCost=new BalanceHistory.Record(at("2026-11-24T22:30:00Z"),9500,12801,HOLDINGS);
        var frame=series(Map.of("2026-11-22",2790d,"2026-11-23",2802d,"2026-11-24",2820d),
                Map.of(),List.of(earlier,changedHoldings),
                List.of(earlier,later,sameInstant,wrongCost)).frame("7d");
        var preferred=day(frame,"2026-11-23");
        assertEquals(HistorySeries.Source.OBSERVATION,preferred.source);
        assertEquals(later.at,preferred.at);
        assertEquals(2804,preferred.value,0);
        assertEquals(12800,preferred.invested,0);
        assertEquals(-9996,preferred.profit(),0);
        assertEquals(-78.09375,preferred.returnPercent(),1e-10);
        assertEquals(3,frame.known);
        assertEquals(2790,frame.minimum,0);
        assertEquals(2820,frame.maximum,0);
        assertTrue(preferred.joins(day(frame,"2026-11-24")));
        assertEquals(preferred,frame.points.get(frame.nearest(later.at)));
    }

    @Test public void disagreementAndMissingDaysSplitSegmentsWithoutRewritingPrices() {
        var divergent=logged("2026-11-22T23:55:00Z",190,HOLDINGS);
        var frame=series(Map.of("2026-11-21",100d,"2026-11-22",102d,"2026-11-24",110d),
                Map.of(),List.of(divergent),List.of()).frame("1m");
        var previous=day(frame,"2026-11-21");
        var selected=day(frame,"2026-11-22");
        var missing=day(frame,"2026-11-23");
        var next=day(frame,"2026-11-24");
        assertEquals(1,frame.disagreements);
        assertEquals(190,selected.value,0);
        assertTrue(selected.discrepancy);
        assertFalse(previous.joins(selected));
        assertNull(missing.knownValue);
        assertNull(missing.profit());
        assertFalse(selected.joins(next));
        assertEquals(frame.points.get(frame.onDay(at("2026-11-23T00:00:00Z"))),missing);
        assertEquals(at("2026-10-26T00:00:00Z"),frame.start);
    }

    @Test public void archivedSnapshotsStayDistinctFromCompleteAndPartialRows() {
        var archive=logged("2026-11-20T21:00:00Z",2600,null);
        var next=logged("2026-11-21T21:00:00Z",2650,null);
        var other=new Portfolio.Purchase("second","ethereum",2,50,"2026-11-22",100);
        var marked=new BalanceHistory.Record(at("2026-11-23T23:00:00Z"),3800,12900,
                BalanceHistory.composition(Portfolio.holdings(List.of(BUY,other))));
        var frame=HistorySeries.build(List.of(BUY,other),List.of(),
                Map.of(BTC,Map.of("2026-11-22",2700d,"2026-11-23",2740d)),
                Map.of(),Map.of(),0,NOW,null,List.of(archive,next,marked),List.of()).frame("1y");
        var old=day(frame,"2026-11-20");
        assertEquals(HistorySeries.Source.LEGACY_OBSERVATION,old.source);
        assertEquals(2600,old.knownValue,0);
        assertNull(old.value);
        assertNull(old.profit());
        assertFalse(old.joins(day(frame,"2026-11-21")));
        var partial=day(frame,"2026-11-22");
        assertEquals(2700,partial.knownValue,0);
        assertNull(partial.profit());
        var preferred=day(frame,"2026-11-23");
        assertEquals(3800,preferred.value,0);
        assertEquals(-9100,preferred.profit(),0);
        assertFalse(partial.joins(preferred));
        assertTrue(frame.partial);
        assertTrue(frame.start<archive.at);
    }

    @Test public void availableIntradayCapturesKeepTheirCadenceAndSurviveMissingCandles() {
        var first=logged("2026-11-25T13:05:00Z",2800,HOLDINGS);
        var second=logged("2026-11-25T13:25:00Z",2825,HOLDINGS);
        var frame=series(Map.of(),Map.of((NOW/HOUR)*HOUR/1000,2790d),List.of(second),
                List.of(first,first,second)).frame("1d");
        var displayed=frame.points.stream().filter(p->p.knownValue!=null).toList();
        assertEquals(3,displayed.size());
        assertEquals(first.at,displayed.get(1).at);
        assertEquals(second.at,displayed.get(2).at);
        assertFalse(displayed.get(0).joins(displayed.get(1)));
        assertTrue(displayed.get(1).joins(displayed.get(2)));
        assertEquals(first.at,frame.points.get(frame.nearest(first.at+180_000)).at);
        assertEquals(NOW-DAY,frame.start);
    }

    @Test public void dateOnlyAdjustmentCanBeConfirmedByCaptureOfAnActualBalance() {
        var change=new Portfolio.BalanceOperation("fee",BTC,"fee",-0.1,"2026-11-25","");
        String after=BalanceHistory.composition(Portfolio.holdings(List.of(BUY),List.of(change)));
        var realized=logged("2026-11-25T13:26:00Z",2520,after);
        var offLedger=logged("2026-11-25T13:29:00Z",9000,
                BalanceHistory.composition(List.of(new Portfolio.Holding(BTC,0.4,12800))));
        var frame=HistorySeries.build(List.of(BUY),List.of(change),Map.of(),Map.of(),Map.of(),0,NOW,null,
                List.of(realized),List.of(realized,offLedger)).frame("1d");
        var point=frame.points.get(frame.lastKnown);
        assertEquals(1,frame.complete);
        assertEquals(realized.at,point.at);
        assertEquals(2520,point.value,0);
        assertEquals(-10280,point.profit(),0);
        assertEquals(frame.minimum,frame.maximum,0);
    }

    private static HistorySeries series(Map<String,Double> days,Map<Long,Double> hours,
                                        List<BalanceHistory.Record> saved,List<BalanceHistory.Record> recent) {
        return HistorySeries.build(List.of(BUY),List.of(),Map.of(BTC,days),Map.of(BTC,hours),Map.of(),0,NOW,null,saved,recent);
    }

    private static BalanceHistory.Record logged(String stamp,double value,String proof){
        return new BalanceHistory.Record(at(stamp),value,12800,proof);
    }

    private static HistorySeries.Point day(HistorySeries.Frame frame,String day){
        long start=LocalDate.parse(day).toEpochDay()*DAY;
        return frame.points.get(frame.onDay(start));
    }

    private static long at(String stamp){return Instant.parse(stamp).toEpochMilli();}
}
