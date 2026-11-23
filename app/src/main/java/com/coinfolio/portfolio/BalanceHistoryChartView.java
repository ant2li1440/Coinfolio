package com.coinfolio.portfolio;

import android.content.Context;
import java.util.List;
import java.util.ArrayList;

public final class BalanceHistoryChartView extends PortfolioTimelineView {
    public BalanceHistoryChartView(Context context, List<BalanceHistory.Bucket> buckets) {
        this(context, buckets, BalanceHistory.PERIOD_DAY);
    }

    public BalanceHistoryChartView(Context context, List<BalanceHistory.Bucket> buckets, String period) {
        this(context, buckets, period, "Портфель");
    }

    public BalanceHistoryChartView(Context context, List<BalanceHistory.Bucket> buckets, String period, String valueLabel) {
        super(context, points(buckets), period, valueLabel, false);
    }

    private static List<Point> points(List<BalanceHistory.Bucket> buckets) {
        if(buckets==null) throw new IllegalArgumentException("История для диаграммы не указана.");
        List<Point> points=new ArrayList<>(buckets.size());
        for(BalanceHistory.Bucket bucket:buckets)
            points.add(new Point(bucket.start,bucket.at,bucket.totalValue,bucket.invested));
        return points;
    }
}
