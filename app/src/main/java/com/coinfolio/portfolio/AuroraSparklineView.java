package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;
import java.util.List;

/** Compact decoration from actual daily-last UTC observations. Missing days break the line. */
public final class AuroraSparklineView extends View {
    private static final long DAY_MILLIS = 86_400_000L;
    private final List<BalanceHistory.Record> observations;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path fill = new Path();
    private final boolean shaded;

    public AuroraSparklineView(Context context, List<BalanceHistory.Record> records, int color) {
        this(context, records, color, false);
    }

    public AuroraSparklineView(Context context, List<BalanceHistory.Record> records, int color,
                              boolean shaded) {
        super(context);
        observations = BalanceHistory.normalize(records);
        this.shaded = shaded;
        AuroraTheme.Palette theme=AuroraTheme.palette(context);
        double first=observations.isEmpty()?0:observations.get(0).totalValue;
        double last=observations.isEmpty()?0:observations.get(observations.size()-1).totalValue;
        paint.setColor(last>first?theme.positiveText:last<first?theme.negativeText:theme.muted);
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
        int color = paint.getColor();
        float lastX = inset;
        boolean fillRun = false;
        fill.reset();
        for (BalanceHistory.Record record : observations) {
            long currentDay = day(record);
            float x = inset + (float) ((currentDay - firstDay) / (double) (lastDay - firstDay)) * width;
            float y = range == 0 ? getHeight() / 2f
                    : inset + (float) ((maximum - record.totalValue) / range) * height;
            if (previousDay != Long.MIN_VALUE && currentDay == previousDay + 1) {
                path.lineTo(x, y);
                if (shaded) fill.lineTo(x, y);
                fillRun = true;
                hasSegment = true;
            } else {
                path.moveTo(x, y);
                if (shaded) {
                    if (fillRun) drawFill(canvas, lastX, inset + height, color);
                    fill.reset();
                    fill.moveTo(x, inset + height);
                    fill.lineTo(x, y);
                }
                fillRun = false;
            }
            previousDay = currentDay;
            lastX = x;
        }
        if (shaded && fillRun) drawFill(canvas, lastX, inset + height, color);
        if (hasSegment) canvas.drawPath(path, paint);
    }

    private void drawFill(Canvas canvas, float endX, float bottom, int color) {
        fill.lineTo(endX, bottom);
        fill.close();
        int rgb = color & 0x00ffffff;
        paint.setShader(new LinearGradient(0, 0, 0, bottom, 0x66000000 | rgb, rgb,
                Shader.TileMode.CLAMP));
        paint.setStyle(Paint.Style.FILL);
        canvas.drawPath(fill, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
    }

    private static long day(BalanceHistory.Record record) { return Math.floorDiv(record.at, DAY_MILLIS); }
}
