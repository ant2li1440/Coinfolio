package com.coinfolio.portfolio;

import java.math.BigDecimal;
import java.util.*;

final class AnalyticsBreakdown {
    static final class Part {
        final String coin;
        final double value,share;
        Part(String coin,double value,double share){this.coin=coin;this.value=value;this.share=share;}
    }

    static List<Part> parts(PortfolioAnalytics.Snapshot snapshot, boolean invested) {
        List<PortfolioAnalytics.Row> rows=new ArrayList<>(snapshot.rows);
        rows.sort(Comparator.comparing((PortfolioAnalytics.Row r)->invested?r.invested:r.value,
                Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(r->r.coin));
        List<Part> result=new ArrayList<>();
        BigDecimal remainder=BigDecimal.ZERO;
        double otherShare=0;
        for(PortfolioAnalytics.Row row:rows) {
            Double amount=invested?row.invested:row.value, share=invested?row.investedSharePercent:row.sharePercent;
            if(amount==null||share==null||amount<=0)continue;
            if(result.size()<5)result.add(new Part(row.coin,amount,share));
            else {remainder=remainder.add(BigDecimal.valueOf(amount));otherShare+=share;}
        }
        if(remainder.signum()>0)result.add(new Part(null,remainder.doubleValue(),otherShare));
        return result;
    }

    static List<PortfolioAnalytics.Row> order(PortfolioAnalytics.Snapshot snapshot,int sort) {
        List<PortfolioAnalytics.Row> rows=new ArrayList<>(snapshot.rows);
        rows.sort(Comparator.comparing((PortfolioAnalytics.Row r)->sort==3?r.profitPercent:
                sort==2?r.profit:sort==1?r.sharePercent:r.value,
                Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(r->r.coin));
        return rows;
    }

    static double scale(List<PortfolioAnalytics.Row> rows) {
        double max=0;
        for(PortfolioAnalytics.Row row:rows){
            if(row.invested!=null)max=Math.max(max,row.invested);
            if(row.value!=null)max=Math.max(max,row.value);
        }
        return max;
    }
}
