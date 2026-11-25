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
import java.util.TreeMap;

final class HistorySeries {
    private static final long DAY = 86_400_000L;
    private static final long HOUR = 3_600_000L;

    enum Source { HISTORICAL_QUOTES, LIVE_QUOTE, OBSERVATION, LEGACY_OBSERVATION }

    static final class Point {
        final long at;
        final Double value, knownValue, quantity, average, price;
        final List<String> unavailable;
        final double invested;
        final Source source;
        final String composition;
        final boolean checkedOverlap, discrepancy;
        final int segment;

        Point(long at, Double value, double invested, Double quantity, Double average, Double price) {
            this(at, value, invested, quantity, average, price, value, Collections.emptyList());
        }

        Point(long at, Double value, double invested, Double quantity, Double average, Double price,
              Double knownValue, List<String> unavailable) {
            this(at,value,invested,quantity,average,price,knownValue,unavailable,null,Source.HISTORICAL_QUOTES,false,false,0);
        }

        Point(long at, Double value, double invested, Double quantity, Double average, Double price,
              Double knownValue, List<String> unavailable, String composition, Source source,
              boolean checkedOverlap, boolean discrepancy, int segment) {
            this.at = at;
            this.value = value;
            this.knownValue=knownValue;
            this.unavailable=unavailable;
            this.invested = invested;
            this.quantity = quantity;
            this.average = average;
            this.price = price;
            this.composition=composition;
            this.source=source;
            this.checkedOverlap=checkedOverlap;
            this.discrepancy=discrepancy;
            this.segment=segment;
        }

        boolean joins(Point next) {
            return segment==next.segment && hasComparableValue(next);
        }

        private boolean hasComparableValue(Point next) {
            return knownValue!=null && next.knownValue!=null
                    && (value==null)==(next.value==null) && unavailable.equals(next.unavailable);
        }

        Double profit() { return value == null || !Double.isFinite(invested) ? null : value - invested; }
        Double returnPercent() { return profit() == null || invested <= 0 ? null : 100 * ((value - invested) / invested); }

        Point inSegment(int number) {
            return new Point(at,value,invested,quantity,average,price,knownValue,unavailable,composition,
                    source,checkedOverlap,discrepancy,number);
        }
    }

    static final class Frame {
        final List<Point> points, drawing;
        final double minimum, maximum;
        final boolean falling, partial;
        final int known, complete, firstKnown, lastKnown, latestComplete, legacy, disagreements;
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
            int available = 0, full=0, earliest=-1, latest=-1, latestFull=-1, archived=0, mismatched=0;
            for (int i=0;i<points.size();i++) {
                Point p=points.get(i);
                if (p.knownValue == null) continue;
                if (p.value != null) {
                    if (first == null) first = p.value;
                    last = p.value;
                    full++;
                    latestFull=i;
                }
                if(p.source==Source.LEGACY_OBSERVATION)archived++;
                if(p.discrepancy)mismatched++;
                low = Math.min(low, p.knownValue);
                high = Math.max(high, p.knownValue);
                if(earliest<0)earliest=i;
                available++;latest=i;
            }
            known = available;
            lastKnown = latest;
            firstKnown = earliest;
            latestComplete=latestFull;
            legacy=archived;
            disagreements=mismatched;
            minimum = available == 0 ? 0 : low;
            maximum = available == 0 ? 1 : high;
            falling = first != null && last < first;
            complete=full;
            partial = full != points.size();
            drawing = sample(points);
        }

        int nearest(long at) {
            int low=0,high=points.size()-1;
            while(low<high){
                int middle=(low+high)>>>1;
                if(points.get(middle).at<at)low=middle+1;else high=middle;
            }
            return low>0 && at-points.get(low-1).at<points.get(low).at-at?low-1:low;
        }

        int onDay(long dayStart) {
            int index=nearest(dayStart+DAY-1);
            if(points.get(index).at>=dayStart+DAY && index>0)index--;
            return index;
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
        return build(purchases,operations,daily,hourly,live,quoteTime,now,coin,
                Collections.emptyList(),Collections.emptyList());
    }

    static HistorySeries build(List<Portfolio.Purchase> purchases,List<Portfolio.BalanceOperation> operations,
                               Map<String, Map<String, Double>> daily,Map<String, Map<Long, Double>> hourly,
                               Map<String, Double> live,long quoteTime,long now,String coin,
                               List<BalanceHistory.Record> savedDays,List<BalanceHistory.Record> recent) {
        LocalDate today = utcDay(now);
        HistoricalReconstruction.Result history = HistoricalReconstruction.reconstructCached(
                purchases,operations,daily,today.minusDays(1).toString(),coin);
        List<Point> days = new ArrayList<>();
        for (HistoricalReconstruction.Record r : history.records) {
            List<String> unavailable=new ArrayList<>(r.missingCoins);
            unavailable.addAll(r.invalidCoins);
            Collections.sort(unavailable);
            days.add(new Point(r.at,r.totalValue,r.invested,r.quantity,r.tradeAverage,r.marketPrice,
                    r.knownValue,unavailable,r.composition,Source.HISTORICAL_QUOTES,false,false,0));
        }

        List<Portfolio.Purchase> buys = new ArrayList<>();
        List<Portfolio.BalanceOperation> changes = new ArrayList<>();
        for (Portfolio.Purchase p : purchases) if (coin == null || coin.equals(p.coin)) buys.add(p);
        for (Portfolio.BalanceOperation o : operations) if (coin == null || coin.equals(o.coin)) changes.add(o);
        boolean started = !days.isEmpty() || buys.stream().anyMatch(p -> p.date.compareTo(today.toString()) <= 0)
                || coin != null && changes.stream().anyMatch(o -> o.date.compareTo(today.toString()) <= 0);
        List<Portfolio.Purchase> currentBuys = new ArrayList<>();
        List<Portfolio.BalanceOperation> currentChanges = new ArrayList<>();
        for (Portfolio.Purchase p : buys) if (p.date.compareTo(today.toString()) <= 0) currentBuys.add(p);
        for (Portfolio.BalanceOperation o : changes) if (o.date.compareTo(today.toString()) <= 0) currentChanges.add(o);
        // The final daily point is the current ledger valued now, with a recent market quote.
        // That quote never enters the historical daily or hourly reconstruction.
        boolean fresh = quoteTime > 0 && quoteTime <= now && utcDay(quoteTime).equals(today)
                && now-quoteTime <= 15*60_000L;
        if(started)days.add(value(now,Portfolio.holdings(currentBuys,currentChanges),
                fresh?live:Collections.emptyMap(),coin,!fresh,Source.LIVE_QUOTE));
        List<BalanceHistory.Record> snapshots=new ArrayList<>(savedDays);
        snapshots.addAll(recent);
        long close=now/HOUR*HOUR;
        boolean currentHour=snapshots.stream().anyMatch(r->r.at>close&&r.at<=now);
        Map<Long,Point> dayStates=new HashMap<>();
        for(Point point:days)dayStates.put(slot(point.at,DAY),point);
        return new HistorySeries(merge(days,snapshots,DAY,now,dayStates),
                merge(hours(buys,changes,hourly,now,coin,currentHour),snapshots,HOUR,now,dayStates),today,now);
    }

    Frame frame(String horizon) {
        if (HistoricalChartRange.HORIZON_DAY.equals(horizon)) return new Frame(hours,now-DAY,now);
        LocalDate start;
        switch (horizon) {
            case "7d": start = today.minusDays(6); break;
            case "1m": start = today.minusMonths(1).plusDays(1); break;
            case "3m": start = today.minusMonths(3).plusDays(1); break;
            case "all": start = days.isEmpty()?today:utcDay(days.get(0).at);break;
            default: start = today.minusYears(1).plusDays(1);
        }
        long from = start.toEpochDay()*DAY;
        if(days.isEmpty())return new Frame(days,from,now);
        List<Point> window=new ArrayList<>();
        int i=0;
        while(i<days.size()&&days.get(i).at<from)i++;
        for(long day=from;day<=now;day+=DAY){
            if(i<days.size()&&days.get(i).at<day+DAY)window.add(days.get(i++));
            else window.add(gap(Math.min(day+DAY-1,now)));
        }
        return new Frame(Collections.unmodifiableList(window),from,now);
    }

    private static List<Point> hours(List<Portfolio.Purchase> buys, List<Portfolio.BalanceOperation> changes,
                                     Map<String, Map<Long, Double>> prices,long now,String coin,boolean currentHour) {
        Map<String,Set<String>> eventDays = new HashMap<>();
        buys.forEach(p->eventDays.computeIfAbsent(p.date,key->new HashSet<>()).add(p.coin));
        changes.forEach(o->eventDays.computeIfAbsent(o.date,key->new HashSet<>()).add(o.coin));
        Map<String,List<Portfolio.Holding>> preceding = new HashMap<>();
        List<Point> out = new ArrayList<>();
        long last = now/1000/3600*3600;
        String first = buys.stream().map(p->p.date).min(String::compareTo).orElse(null);
        if (first == null && coin != null) first=changes.stream().map(o->o.date).min(String::compareTo).orElse(null);
        if (first == null) return out;
        for (long close = last-23*3600; close <= last+(currentHour?3600:0); close+=3600) {
            long at=Math.min(close*1000,now);
            String date = utcDay(at-1).toString();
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
            Point point=value(at,certain,snapshot,coin,close>last,Source.HISTORICAL_QUOTES);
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
                               String coin,boolean forceGap,Source source) {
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
                full!=null?full:!forceGap&&priced&&Double.isFinite(known)?known:null,unavailable,
                BalanceHistory.composition(holdings),source,false,false,0);
    }

    private static long slot(long at,long interval) {
        // A market hourly close belongs to the hour ending at that instant.
        return Math.floorDiv(interval==HOUR?at-1:at,interval);
    }

    private static Point gap(long at){return new Point(at,null,Double.NaN,null,null,null);}

    private static List<Point> merge(List<Point> estimates,List<BalanceHistory.Record> observations,
                                     long interval,long now,Map<Long,Point> dayStates) {
        Map<Long,Point> estimatesBySlot=new TreeMap<>();
        for(Point point:estimates)estimatesBySlot.put(slot(point.at,interval),point);
        Map<Long,TreeMap<Long,BalanceHistory.Record>> snapshots=new TreeMap<>();
        for(BalanceHistory.Record record:observations){
            if(record.at>now || interval==HOUR&&record.at<now-DAY)continue;
            snapshots.computeIfAbsent(slot(record.at,interval),key->new TreeMap<>())
                    .merge(record.at,record,(older,newer)->older.composition!=null&&newer.composition==null?older:newer);
        }
        Set<Long> slots=new java.util.TreeSet<>(estimatesBySlot.keySet());
        slots.addAll(snapshots.keySet());
        List<Point> points=new ArrayList<>();
        for(long bucket:slots){
            Point estimate=estimatesBySlot.get(bucket);
            TreeMap<Long,BalanceHistory.Record> records=snapshots.get(bucket);
            List<Point> verified=new ArrayList<>();
            Point legacy=null;
            if(records!=null)for(BalanceHistory.Record record:records.values()){
                if(estimate!=null&&Double.isFinite(estimate.invested)&&!sameCost(record.invested,estimate.invested))continue;
                if(record.composition!=null){
                    Point matching=matches(record,estimate)?estimate:null;
                    if(matching==null && interval==HOUR && (estimate==null||estimate.composition==null)){
                        // The ledger stores dates. A capture can confirm the opening or closing balance
                        // on a transaction day, but cannot validate an unknown intermediate balance.
                        long day=slot(record.at,DAY);
                        Point opening=dayStates.get(day-1),closing=dayStates.get(day);
                        if(matches(record,opening))matching=opening;
                        else if(matches(record,closing))matching=closing;
                    }
                    if(matching==null)continue;
                    boolean comparable=matching==estimate&&estimate.value!=null;
                    boolean disagreement=comparable&&!closeValue(record.totalValue,estimate.value);
                    Double observedPrice=matching.quantity!=null&&matching.quantity>0?record.totalValue/matching.quantity:null;
                    if(observedPrice!=null&&!Double.isFinite(observedPrice))observedPrice=null;
                    verified.add(new Point(record.at,record.totalValue,record.invested,matching.quantity,matching.average,
                            observedPrice,record.totalValue,Collections.emptyList(),record.composition,
                            Source.OBSERVATION,comparable&&!disagreement,disagreement,0));
                }else if(estimate==null||estimate.knownValue==null){
                    legacy=new Point(record.at,null,Double.NaN,null,null,null,record.totalValue,Collections.emptyList(),
                            null,Source.LEGACY_OBSERVATION,false,false,0);
                }
            }
            if(!verified.isEmpty()){
                if(interval==DAY)points.add(verified.get(verified.size()-1));else points.addAll(verified);
            }else if(legacy!=null)points.add(legacy);
            else if(estimate!=null)points.add(estimate);
        }
        // Segment before downsampling so long continuous runs still connect after selecting extrema.
        Point previous=null;
        int segment=0;
        for(int i=0;i<points.size();i++){
            Point point=points.get(i);
            if(previous!=null && !continuous(previous,point,interval))segment++;
            points.set(i,point.inSegment(segment));
            previous=point;
        }
        return Collections.unmodifiableList(points);
    }

    private static boolean matches(BalanceHistory.Record record,Point point){
        return point!=null&&record.composition.equals(point.composition)&&sameCost(record.invested,point.invested);
    }

    private static boolean sameCost(double recorded,double reconstructed){
        return Math.abs(recorded-reconstructed)<=Math.max(1e-8,8*Math.ulp(Math.max(recorded,reconstructed)));
    }

    private static boolean closeValue(double first,double second){
        // A five-percent disagreement blocks a cross-source segment. Neither price is adjusted.
        return Math.abs(first-second)<=Math.max(0.01,0.05*Math.max(first,second));
    }

    private static boolean continuous(Point left,Point right,long interval){
        if(!left.hasComparableValue(right)||left.source==Source.LEGACY_OBSERVATION||right.source==Source.LEGACY_OBSERVATION
                ||slot(right.at,interval)-slot(left.at,interval)>1||right.at-left.at>interval+interval/2)return false;
        if(left.source==right.source)return true;
        if(left.source!=Source.OBSERVATION&&right.source!=Source.OBSERVATION)return true;
        Point observed=left.source==Source.OBSERVATION?left:right;
        return observed.checkedOverlap&&java.util.Objects.equals(left.composition,right.composition);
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
