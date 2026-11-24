package com.coinfolio.portfolio;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class HistorySeries {
    private static final long DAY = 86_400_000L;

    static final class Point {
        final long at;
        final Double value, quantity, average, price;
        final double invested;

        Point(long at, Double value, double invested, Double quantity, Double average, Double price) {
            this.at = at;
            this.value = value;
            this.invested = invested;
            this.quantity = quantity;
            this.average = average;
            this.price = price;
        }

        Double profit() { return value == null ? null : value - invested; }
        Double returnPercent() { return value == null || invested <= 0 ? null : 100 * ((value - invested) / invested); }
    }

    static final class Frame {
        final List<Point> points, drawing;
        final double minimum, maximum;
        final boolean falling, partial;
        final int known;

        Frame(List<Point> points) {
            this.points = points;
            double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
            Double first = null, last = null;
            int available = 0;
            for (Point p : points) {
                if (p.value == null) continue;
                if (first == null) first = p.value;
                last = p.value;
                low = Math.min(low, p.value);
                high = Math.max(high, p.value);
                available++;
            }
            known = available;
            minimum = available == 0 ? 0 : low;
            maximum = available == 0 ? 1 : high;
            falling = first != null && last < first;
            partial = available != points.size();
            drawing = sample(points);
        }
    }

    private final List<Point> days, hours;
    private final LocalDate today;

    private HistorySeries(List<Point> days,List<Point> hours, LocalDate today) {
        this.days = days;
        this.hours = hours;
        this.today = today;
    }

    static HistorySeries build(List<Portfolio.Purchase> purchases, List<Portfolio.BalanceOperation> operations,
                               Map<String, Map<String, Double>> daily, Map<String, Map<Long, Double>> hourly,
                               Map<String, Double> live, long quoteTime, long now, String coin) {
        LocalDate today = utcDay(now);
        HistoricalReconstruction.Result history = HistoricalReconstruction.reconstructCached(
                purchases,operations,daily,today.minusDays(1).toString(),coin);
        List<Point> days = new ArrayList<>();
        for (HistoricalReconstruction.Record r : history.records)
            days.add(new Point(r.at,r.totalValue,r.invested,r.quantity,r.tradeAverage,r.marketPrice));

        List<Portfolio.Purchase> buys = new ArrayList<>();
        List<Portfolio.BalanceOperation> changes = new ArrayList<>();
        for (Portfolio.Purchase p : purchases) if (coin == null || coin.equals(p.coin)) buys.add(p);
        for (Portfolio.BalanceOperation o : operations) if (coin == null || coin.equals(o.coin)) changes.add(o);
        boolean started = !days.isEmpty() || buys.stream().anyMatch(p -> p.date.compareTo(today.toString()) <= 0)
                || coin != null && changes.stream().anyMatch(o -> o.date.compareTo(today.toString()) <= 0);
        if (!started) return new HistorySeries(days,Collections.emptyList(),today);
        List<Portfolio.Purchase> currentBuys = new ArrayList<>();
        List<Portfolio.BalanceOperation> currentChanges = new ArrayList<>();
        for (Portfolio.Purchase p : buys) if (p.date.compareTo(today.toString()) <= 0) currentBuys.add(p);
        for (Portfolio.BalanceOperation o : changes) if (o.date.compareTo(today.toString()) <= 0) currentChanges.add(o);
        // Date-only operations cannot be placed at an earlier intraday timestamp.
        long latest = quoteTime > 0 && quoteTime <= now && utcDay(quoteTime).equals(today)
                && now-quoteTime <= 15*60_000L ? quoteTime : 0;
        boolean tradedToday = currentBuys.stream().anyMatch(p->today.toString().equals(p.date))
                || currentChanges.stream().anyMatch(o->today.toString().equals(o.date));
        if (latest > 0 && !tradedToday) {
            days.add(value(latest,Portfolio.holdings(currentBuys,currentChanges),live,coin,false));
        } else if (tradedToday || !days.isEmpty()) {
            days.add(value(now,Portfolio.holdings(currentBuys,currentChanges),Collections.emptyMap(),coin,true));
        }
        return new HistorySeries(Collections.unmodifiableList(days),hours(buys,changes,hourly,now,coin),today);
    }

    Frame frame(String horizon) {
        if (HistoricalChartRange.HORIZON_DAY.equals(horizon)) return new Frame(hours);
        if (HistoricalChartRange.HORIZON_ALL.equals(horizon)) return new Frame(days);
        LocalDate start;
        switch (horizon) {
            case "7d": start = today.minusDays(6); break;
            case "1m": start = today.minusMonths(1).plusDays(1); break;
            case "3m": start = today.minusMonths(3).plusDays(1); break;
            default: start = today.minusYears(1).plusDays(1);
        }
        long from = start.toEpochDay()*DAY;
        int first = 0;
        while (first < days.size() && days.get(first).at < from) first++;
        return new Frame(days.subList(first, days.size()));
    }

    private static List<Point> hours(List<Portfolio.Purchase> buys, List<Portfolio.BalanceOperation> changes,
                                     Map<String, Map<Long, Double>> prices,long now,String coin) {
        Set<String> eventDays = new HashSet<>();
        buys.forEach(p->eventDays.add(p.date));
        changes.forEach(o->eventDays.add(o.date));
        Map<String,List<Portfolio.Holding>> preceding = new HashMap<>();
        List<Point> out = new ArrayList<>();
        long last = now/1000/3600*3600;
        String first = buys.stream().map(p->p.date).min(String::compareTo).orElse(null);
        if (first == null && coin != null) first=changes.stream().map(o->o.date).min(String::compareTo).orElse(null);
        if (first == null) return out;
        for (long close = last-23*3600; close <= last; close+=3600) {
            String date = utcDay((close-1)*1000).toString();
            if (date.compareTo(first) < 0) continue;
            List<Portfolio.Holding> holdings = preceding.computeIfAbsent(date,key->{
                List<Portfolio.Purchase> priorBuys = new ArrayList<>();
                List<Portfolio.BalanceOperation> priorChanges = new ArrayList<>();
                for (Portfolio.Purchase p:buys) if(p.date.compareTo(key)<0) priorBuys.add(p);
                for (Portfolio.BalanceOperation o:changes) if(o.date.compareTo(key)<0) priorChanges.add(o);
                return Portfolio.holdings(priorBuys,priorChanges);
            });
            // Even the invested amount/quantity is uncertain on a day with a date-only operation.
            if (eventDays.contains(date)) {
                out.add(new Point(close*1000,null,Double.NaN,null,null,null));
                continue;
            }
            Map<String,Double> snapshot = new HashMap<>();
            for (Portfolio.Holding h:holdings) {
                Double price=prices.getOrDefault(h.coin,Collections.emptyMap()).get(close);
                if(price!=null)snapshot.put(h.coin,price);
            }
            out.add(value(close*1000,holdings,snapshot,coin,false));
        }
        return Collections.unmodifiableList(out);
    }

    private static Point value(long at,List<Portfolio.Holding> holdings,Map<String,Double> prices,
                               String coin,boolean forceGap) {
        PortfolioAnalytics.Snapshot value=PortfolioAnalytics.calculate(holdings,prices,Collections.emptyMap());
        Portfolio.Holding single=coin==null||holdings.isEmpty()?null:holdings.get(0);
        return new Point(at,forceGap?null:value.totalValue,value.invested,
                single==null||!single.balanceValid?null:single.quantity,
                single==null||single.purchasedQuantity<=0?null:single.tradeAverage,
                coin==null?null:prices.get(coin));
    }

    private static LocalDate utcDay(long time) {
        return Instant.ofEpochMilli(time).atOffset(ZoneOffset.UTC).toLocalDate();
    }

    /** Preserve peaks and valleys within each continuous segment. A gap always splits the path. */
    private static List<Point> sample(List<Point> points) {
        int step=Math.max(1, (points.size()+479)/480);
        List<Point> output=new ArrayList<>();
        for(int i=0;i<points.size();) {
            Point begin=points.get(i);
            if(begin.value==null) {
                output.add(begin);
                do {i++;} while(i<points.size()&&points.get(i).value==null);
                continue;
            }
            int end=i,minimum=i,maximum=i;
            while(end+1<points.size() && end-i+1<step && points.get(end+1).value!=null) {
                double value=points.get(++end).value;
                if(value<points.get(minimum).value)minimum=end;
                if(value>points.get(maximum).value)maximum=end;
            }
            output.add(begin);
            int lowIndex=Math.min(minimum,maximum), highIndex=Math.max(minimum,maximum);
            if(lowIndex>i&&lowIndex<end)output.add(points.get(lowIndex));
            if(highIndex>lowIndex&&highIndex<end)output.add(points.get(highIndex));
            if(end>i)output.add(points.get(end));
            i=end+1;
        }
        return output;
    }
}
