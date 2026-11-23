package com.coinfolio.portfolio;

import android.content.Context;
import java.util.List;
import java.util.ArrayList;

public final class HistoricalReconstructionChartView extends PortfolioTimelineView {
    public HistoricalReconstructionChartView(Context context, List<HistoricalReconstruction.Bucket> buckets) {
        this(context, buckets, BalanceHistory.PERIOD_DAY);
    }

    public HistoricalReconstructionChartView(Context context, List<HistoricalReconstruction.Bucket> buckets, String period) {
        this(context, buckets, period, "Портфель");
    }

    public HistoricalReconstructionChartView(Context context, List<HistoricalReconstruction.Bucket> buckets, String period, String valueLabel) {
        super(context, points(buckets), period, valueLabel, true);
    }

    private static List<Point> points(List<HistoricalReconstruction.Bucket> buckets) {
        if(buckets==null) throw new IllegalArgumentException("История для диаграммы не указана.");
        List<Point> points=new ArrayList<>(buckets.size());
        for(HistoricalReconstruction.Bucket bucket:buckets)
            points.add(new Point(bucket.start,bucket.at,bucket.totalValue,bucket.invested));
        return points;
    }
}
