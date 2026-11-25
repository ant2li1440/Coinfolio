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
        final Double value, knownValue, quantity, average, price;
        final List<String> unavailable;
        final double invested;

        Point(long at, Double value, double invested, Double quantity, Double average, Double price) {
            this(at, value, invested, quantity, average, price, value, Collections.emptyList());
        }

        Point(long at, Double value, double invested, Double quantity, Double average, Double price,
              Double knownValue, List<String> unavailable) {
            this.at = at;
            this.value = value;
            this.knownValue=knownValue;
            this.unavailable=unavailable;
            this.invested = invested;
            this.quantity = quantity;
            this.average = average;
            this.price = price;
        }

        boolean joins(Point next) {
            return knownValue!=null && next.knownValue!=null
                    && (value==null)==(next.value==null) && unavailable.equals(next.unavailable);
        }

        Double profit() { return value == null ? null : value - invested; }
        Double returnPercent() { return value == null || invested <= 0 ? null : 100 * ((value - invested) / invested); }
    }

    static final class Frame {
        final List<Point> points, drawing;
        final double minimum, maximum;
        final boolean falling, partial;
        final int known, complete, lastKnown;
        final long start, end;

        Frame(List<Point> points) {
            this(points,points.isEmpty()?0:points.get(0).at,
                    points.isEmpty()?0:points.get(points.size()-1).at);
        }

        Frame(List<Point> points,long start,long end) {
            this.points = points;
            this.start=start;
            this.end=end;
            double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
            Double first = null, last = null;
            int available = 0, full=0, latest = -1;
            for (int i=0;i<points.size();i++) {
                Point p=points.get(i);
                if (p.knownValue == null) continue;
                if (p.value != null) {
                    if (first == null) first = p.value;
                    last = p.value;
                    full++;
                }
                low = Math.min(low, p.knownValue);
                high = Math.max(high, p.knownValue);
                available++;latest=i;
            }
            known = available;
            lastKnown = latest;
            minimum = available == 0 ? 0 : low;
            maximum = available == 0 ? 1 : high;
            falling = first != null && last < first;
            complete=full;
            partial = full != points.size();
            drawing = sample(points);
        }
    }

    private final List<Point> days, hours;
    private final LocalDate today;
    private final long now;

    private HistorySeries(List<Point> days,List<Point> hours, LocalDate today,long now) {
        this.days = days;
        this.hours = hours;
        this.today = today;this.now=now;
    }

    static HistorySeries build(List<Portfolio.Purchase> purchases, List<Portfolio.BalanceOperation> operations,
                               Map<String, Map<String, Double>> daily, Map<String, Map<Long, Double>> hourly,
                               Map<String, Double> live, long quoteTime, long now, String coin) {
        LocalDate today = utcDay(now);
        HistoricalReconstruction.Result history = HistoricalReconstruction.reconstructCached(
                purchases,operations,daily,today.minusDays(1).toString(),coin);
        List<Point> days = new ArrayList<>();
        for (HistoricalReconstruction.Record r : history.records) {
            List<String> unavailable=new ArrayList<>(r.missingCoins);
            unavailable.addAll(r.invalidCoins);
            Collections.sort(unavailable);
            days.add(new Point(r.at,r.totalValue,r.invested,r.quantity,r.tradeAverage,r.marketPrice,
                    r.knownValue,unavailable));
        }

        List<Portfolio.Purchase> buys = new ArrayList<>();
        List<Portfolio.BalanceOperation> changes = new ArrayList<>();
        for (Portfolio.Purchase p : purchases) if (coin == null || coin.equals(p.coin)) buys.add(p);
        for (Portfolio.BalanceOperation o : operations) if (coin == null || coin.equals(o.coin)) changes.add(o);
        boolean started = !days.isEmpty() || buys.stream().anyMatch(p -> p.date.compareTo(today.toString()) <= 0)
                || coin != null && changes.stream().anyMatch(o -> o.date.compareTo(today.toString()) <= 0);
        if (!started) return new HistorySeries(days,Collections.emptyList(),today,now);
        List<Portfolio.Purchase> currentBuys = new ArrayList<>();
        List<Portfolio.BalanceOperation> currentChanges = new ArrayList<>();
        for (Portfolio.Purchase p : buys) if (p.date.compareTo(today.toString()) <= 0) currentBuys.add(p);
        for (Portfolio.BalanceOperation o : changes) if (o.date.compareTo(today.toString()) <= 0) currentChanges.add(o);
        // The final daily point is the current ledger valued now, with a recent market quote.
        // That quote never enters the historical daily or hourly reconstruction.
        boolean fresh = quoteTime > 0 && quoteTime <= now && utcDay(quoteTime).equals(today)
                && now-quoteTime <= 15*60_000L;
        days.add(value(now,Portfolio.holdings(currentBuys,currentChanges),
                fresh?live:Collections.emptyMap(),coin,!fresh));
        return new HistorySeries(Collections.unmodifiableList(days),hours(buys,changes,hourly,now,coin),today,now);
    }

    Frame frame(String horizon) {
        if (HistoricalChartRange.HORIZON_DAY.equals(horizon)) return new Frame(hours,now-DAY,now);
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
        return new Frame(days.subList(first, days.size()),from,now);
    }

    private static List<Point> hours(List<Portfolio.Purchase> buys, List<Portfolio.BalanceOperation> changes,
                                     Map<String, Map<Long, Double>> prices,long now,String coin) {
        Map<String,Set<String>> eventDays = new HashMap<>();
        buys.forEach(p->eventDays.computeIfAbsent(p.date,key->new HashSet<>()).add(p.coin));
        changes.forEach(o->eventDays.computeIfAbsent(o.date,key->new HashSet<>()).add(o.coin));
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
            Set<String> uncertain=eventDays.getOrDefault(date,Collections.emptySet());
            Map<String,Double> snapshot = new HashMap<>();
            for (Portfolio.Holding h:holdings) {
                Double price=prices.getOrDefault(h.coin,Collections.emptyMap()).get(close);
                if(price!=null && !uncertain.contains(h.coin))snapshot.put(h.coin,price);
            }
            List<Portfolio.Holding> certain=new ArrayList<>();
            for(Portfolio.Holding h:holdings)if(!uncertain.contains(h.coin))certain.add(h);
            Point point=value(close*1000,certain,snapshot,coin,false);
            if(uncertain.isEmpty())out.add(point);
            else {
                Set<String> unavailable=new java.util.TreeSet<>(point.unavailable);
                unavailable.addAll(uncertain);
                out.add(new Point(point.at,null,Double.NaN,point.quantity,point.average,point.price,
                        point.knownValue!=null&&certain.stream().anyMatch(h->h.quantity>0&&snapshot.containsKey(h.coin))
                                ? point.knownValue:null,new ArrayList<>(unavailable)));
            }
        }
        return Collections.unmodifiableList(out);
    }

    private static Point value(long at,List<Portfolio.Holding> holdings,Map<String,Double> prices,
                               String coin,boolean forceGap) {
        PortfolioAnalytics.Snapshot value=PortfolioAnalytics.calculate(holdings,prices,Collections.emptyMap());
        Portfolio.Holding single=coin==null||holdings.isEmpty()?null:holdings.get(0);
        List<String> unavailable=new ArrayList<>();
        double known=0;
        boolean priced=false;
        for(PortfolioAnalytics.Row row:value.rows) {
            if(row.value==null)unavailable.add(row.coin);
            else if(row.holding.quantity>0){known+=row.value;priced=true;}
        }
        Collections.sort(unavailable);
        Double full=forceGap?null:value.totalValue;
        return new Point(at,full,value.invested,
                single==null||!single.balanceValid?null:single.quantity,
                single==null||single.purchasedQuantity<=0?null:single.tradeAverage,
                coin==null?null:prices.get(coin),
                full!=null?full:!forceGap&&priced&&Double.isFinite(known)?known:null,unavailable);
    }

    /** Only recorded observations, in their original timestamps. Empty clock hours are gaps. */
    static Frame observed(List<BalanceHistory.Record> recent,List<BalanceHistory.Record> daily,long now) {
        long hour=3_600_000L, from=now-DAY;
        Map<Long,BalanceHistory.Record> byHour=new java.util.TreeMap<>();
        for(List<BalanceHistory.Record> records:java.util.Arrays.asList(daily,recent))
            for(BalanceHistory.Record r:records)if(r.at>=from&&r.at<=now)
                byHour.merge(r.at/hour,r,(first,last)->last.at>=first.at?last:first);
        List<Point> points=new ArrayList<>();
        for(long slot=from/hour;slot<=now/hour;slot++) {
            BalanceHistory.Record r=byHour.get(slot);
            points.add(r==null?new Point(Math.max(from,slot*hour),null,Double.NaN,null,null,null)
                    :new Point(r.at,r.totalValue,r.invested,null,null,null));
        }
        return new Frame(points,from,now);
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
            if(begin.knownValue==null) {
                output.add(begin);
                do {i++;} while(i<points.size()&&points.get(i).knownValue==null);
                continue;
            }
            int end=i,minimum=i,maximum=i;
            while(end+1<points.size() && end-i+1<step && begin.joins(points.get(end+1))) {
                double value=points.get(++end).knownValue;
                if(value<points.get(minimum).knownValue)minimum=end;
                if(value>points.get(maximum).knownValue)maximum=end;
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
