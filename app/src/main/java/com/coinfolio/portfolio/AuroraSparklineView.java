package com.coinfolio.portfolio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import java.util.List;

/** Compact decoration from actual daily-last UTC observations. Missing days break the line. */
public final class AuroraSparklineView extends View {
    private static final long DAY_MILLIS = 86_400_000L;
    private final List<BalanceHistory.Record> observations;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public AuroraSparklineView(Context context, List<BalanceHistory.Record> records, int color) {
        super(context);
        observations = BalanceHistory.normalize(records);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.7f));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        setFocusable(false);
    }

    private float dp(float value) { return value * getResources().getDisplayMetrics().density; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (observations.size() < 2 || getWidth() <= dp(4) || getHeight() <= dp(4)) return;
        long firstDay = day(observations.get(0));
        long lastDay = day(observations.get(observations.size() - 1));
        if (firstDay == lastDay) return;
        double minimum = Double.POSITIVE_INFINITY, maximum = Double.NEGATIVE_INFINITY;
        for (BalanceHistory.Record record : observations) {
            minimum = Math.min(minimum, record.totalValue);
            maximum = Math.max(maximum, record.totalValue);
        }
        float inset = dp(2), width = getWidth() - inset * 2, height = getHeight() - inset * 2;
        double range = maximum - minimum;
        path.reset();
        long previousDay = Long.MIN_VALUE;
        boolean hasSegment = false;
        for (BalanceHistory.Record record : observations) {
            long currentDay = day(record);
            float x = inset + (float) ((currentDay - firstDay) / (double) (lastDay - firstDay)) * width;
            float y = range == 0 ? getHeight() / 2f
                    : inset + (float) ((maximum - record.totalValue) / range) * height;
            if (previousDay != Long.MIN_VALUE && currentDay == previousDay + 1) {
                path.lineTo(x, y);
                hasSegment = true;
            } else path.moveTo(x, y);
            previousDay = currentDay;
        }
        if (hasSegment) canvas.drawPath(path, paint);
    }

    private static long day(BalanceHistory.Record record) { return Math.floorDiv(record.at, DAY_MILLIS); }
}
