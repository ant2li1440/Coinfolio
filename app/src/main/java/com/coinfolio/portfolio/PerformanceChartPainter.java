package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Draws one chart of a {@link PerformanceSeries.Frame} in one of the styles of
 * {@link ChartType} on an Android canvas, and maps the chart's places to its dates.
 * The plot spans the dates the chart has a value for, so it fills its width whatever part of the period is known.
 * Lines break wherever a point has no valuation: a dashed bridge joins the two sides of such a gap, and no value
 * is made up for the dates inside it.
 */
final class PerformanceChartPainter {
    private interface Series { Double of(PerformanceSeries.Point p); }

    /** The least span of a chart's axis, as a share of the largest amount it shows (or of the money put in). */
    private static final double LEAST_SHARE = 0.02;
    /** The least span of the return chart's axis, in percentage points. */
    private static final double RETURN_LEAST_SPAN = 2;
    /** How far from its line a band of colour reaches, in dp. */
    private static final float BAND_DP = 56;
    /** A band's opacity [BAND_MIDWAY] of the way out, as a share of its opacity at the line: it thins out fast. */
    private static final float BAND_MIDWAY = 0.45f, BAND_MIDWAY_SHARE = 0.38f;

    private final Context context;
    private final PerformanceSeries.Frame frame;
    private final ChartType type;
    private final AuroraTheme.Palette palette;
    private final List<PerformanceSeries.Point> points;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Draws the bands: whole pixels, so the pieces of a band meet without a seam. */
    private final Paint wash = new Paint();
    private final Matrix along = new Matrix();
    private final DashPathEffect dash, dots;
    private final float density;
    private final DateTimeFormatter dateFormat;
    private float left, right, top, bottom;
    /** The dates the plot spans: from the first to the last one the chart has a value for. */
    private long from, to;
    private ChartScale scale;
    private double low, high, step;
    /** Units of the currency shown per USD (1 for return, in percent): the axis is marked at its round amounts. */
    private double perUsd = 1;

    PerformanceChartPainter(Context context, PerformanceSeries.Frame frame, ChartType type,
                            AuroraTheme.Palette palette) {
        this.context = context;
        this.frame = frame; this.type = type; this.palette = palette;
        this.points = frame.points;
        density = context.getResources().getDisplayMetrics().density;
        dash = new DashPathEffect(new float[]{5 * density, 4 * density}, 0);
        dots = new DashPathEffect(new float[]{1.5f * density, 4 * density}, 0);
        dateFormat = (frame.hourly ? DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
                : Texts.dates(context, R.string.date_chart_day)).withZone(ZoneOffset.UTC);
        label.setTextSize(10 * context.getResources().getDisplayMetrics().scaledDensity);
        label.setColor(palette.muted);
        computeRange();
        computeSpan();
    }

    // ------------------------------------------------------------------ data

    private Double value(PerformanceSeries.Point p) { return p.value; }
    private Double invested(PerformanceSeries.Point p) { return p.valued() ? p.invested : null; }
    private Double profit(PerformanceSeries.Point p) { return p.profit(); }
    private Double roi(PerformanceSeries.Point p) { return p.roi(); }
    private Double twr(PerformanceSeries.Point p) { return frame.twr(p); }
    private Double price(PerformanceSeries.Point p) { return p.price; }
    private Double breakEven(PerformanceSeries.Point p) { return p.breakEven(); }

    /** The latest point the chart has a value for (the last point when none has). */
    int lastIndex() {
        for (int i = points.size() - 1; i >= 0; i--) if (primary(points.get(i)) != null) return i;
        return points.size() - 1;
    }

    private Double primary(PerformanceSeries.Point p) {
        switch (type) {
            case PROFIT: return profit(p);
            case RETURN: return roi(p) != null ? roi(p) : twr(p);
            case PRICE: return price(p);
            default: return value(p);
        }
    }

    /**
     * The value axis (ChartScale): the values drawn with room to spare; a profit's chart through zero, a return's
     * never below -100% and a value's or price's never below 0; never spanning less than 2% of the largest amount
     * shown (of the money put in, for profit), or 2 percentage points for return.
     */
    private void computeRange() {
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY, putIn = 0;
        List<Series> series = new ArrayList<>();
        switch (type) {
            case VALUE: series.add(this::value); series.add(this::invested); break;
            case PROFIT: series.add(this::profit); break;
            case RETURN: series.add(this::roi); break;
            case PRICE: series.add(this::price); series.add(this::breakEven); break;
        }
        for (PerformanceSeries.Point p : points) {
            for (Series s : series) {
                Double v = s.of(p);
                if (v != null && Double.isFinite(v)) { min = Math.min(min, v); max = Math.max(max, v); }
            }
            Double in = invested(p);
            if (in != null && Double.isFinite(in)) putIn = Math.max(putIn, Math.abs(in));
        }
        if (type == ChartType.PRICE) for (PerformanceSeries.Trade t : frame.trades) {
            if (t.price > 0) { min = Math.min(min, t.price); max = Math.max(max, t.price); }
        }
        boolean aroundZero = type == ChartType.PROFIT || type == ChartType.RETURN;
        double largest = Double.isFinite(min) && Double.isFinite(max) ? Math.max(Math.abs(min), Math.abs(max)) : 0;
        double least = type == ChartType.RETURN ? RETURN_LEAST_SPAN
                : LEAST_SHARE * (type == ChartType.PROFIT && putIn > 0 ? putIn : largest);
        double floor = type == ChartType.RETURN ? -100 : aroundZero ? Double.NEGATIVE_INFINITY : 0;
        Double rate = type == ChartType.RETURN ? null : Formats.rate();
        perUsd = rate != null && rate > 0 ? rate : 1;
        scale = ChartScale.of(min * perUsd, max * perUsd, aroundZero, floor * perUsd, least * perUsd);
        low = scale.getLow() / perUsd;
        high = scale.getHigh() / perUsd;
        step = scale.getStep() / perUsd;
    }

    /** The plot spans the dates with a value; the whole period when there is none. */
    private void computeSpan() {
        from = frame.start;
        to = frame.end;
        Long first = null, last = null;
        for (PerformanceSeries.Point p : points) {
            if (primary(p) == null) continue;
            if (first == null) first = p.at;
            last = p.at;
        }
        if (first == null) return;
        from = Math.max(frame.start, first);
        to = Math.min(frame.end, Math.max(last, from));
    }

    static double niceStep(double range, int count) {
        double raw = range / count;
        if (!(raw > 0) || !Double.isFinite(raw)) return 1;
        double magnitude = Math.pow(10, Math.floor(Math.log10(raw)));
        double n = raw / magnitude;
        double nice = n <= 1 ? 1 : n <= 2 ? 2 : n <= 2.5 ? 2.5 : n <= 5 ? 5 : 10;
        return nice * magnitude;
    }

    // ------------------------------------------------------------------ geometry

    /** Places the plot inside a chart of [width] by [height] pixels. */
    void layout(int width, int height) {
        float widest = 0;
        for (double v : marks()) widest = Math.max(widest, label.measureText(axis(v)));
        left = Math.min(widest + 10 * density, width * .3f);
        right = width - 6 * density;
        top = 22 * density;
        bottom = height - label.getTextSize() - 10 * density;
    }

    private float x(long at) {
        long start = from, end = Math.max(to, start + 1);
        return left + (right - left) * (float) ((double) (at - start) / (end - start));
    }

    private float y(double v) { return bottom - (bottom - top) * (float) ((v - low) / (high - low)); }

    // ------------------------------------------------------------------ drawing

    /**
     * Draws the chart, [height] pixels tall, with the date at [selected] marked; while the chart
     * draws itself in, only the share [progress] of the plot from the left is drawn.
     */
    void draw(Canvas canvas, int height, int selected, float progress) {
        if (bottom <= top || right <= left) return;
        grid(canvas);
        canvas.save();
        if (progress < 1f) canvas.clipRect(0, 0, left + (right - left) * progress, height);
        switch (type) {
            case VALUE: drawValue(canvas); break;
            case PROFIT: drawProfit(canvas); break;
            case RETURN: drawReturn(canvas); break;
            case PRICE: drawPrice(canvas); break;
        }
        canvas.restore();
        if (progress >= 1f) crosshair(canvas, selected);
        dates(canvas, height);
    }

    private void grid(Canvas canvas) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density * .75f);
        paint.setPathEffect(null);
        for (double v : marks()) {
            float gy = y(v);
            boolean zero = Math.abs(v) < step / 1e6 && type != ChartType.VALUE && type != ChartType.PRICE;
            paint.setColor(zero ? palette.muted : palette.chartGrid);
            canvas.drawLine(left, gy, right, gy, paint);
            label.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(axis(v), left - 5 * density, gy + label.getTextSize() / 3, label);
        }
    }

    private void legend(Canvas canvas, String[] names, int[] colors, boolean[] dashed) {
        float lx = left;
        float ly = 12 * density;
        label.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < names.length; i++) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(colors[i]);
            paint.setStrokeWidth(2 * density);
            paint.setPathEffect(dashed[i] ? dash : null);
            canvas.drawLine(lx, ly - 3 * density, lx + 14 * density, ly - 3 * density, paint);
            paint.setPathEffect(null);
            lx += 18 * density;
            String name = names[i];
            canvas.drawText(name, lx, ly, label);
            lx += label.measureText(name) + 12 * density;
        }
    }

    private String text(int id) {
        return Texts.get(context, id);
    }

    private Path path(Series series, boolean steps) {
        Path path = new Path();
        boolean open = false;
        float lastY = 0;
        for (PerformanceSeries.Point p : points) {
            Double v = series.of(p);
            if (v == null || !Double.isFinite(v)) { open = false; continue; }
            float px = x(p.at), py = y(v);
            if (!open) { path.moveTo(px, py); open = true; }
            else if (steps) { path.lineTo(px, lastY); path.lineTo(px, py); }
            else path.lineTo(px, py);
            lastY = py;
        }
        return path;
    }

    /** The gaps of [series], each as a straight line from the last value before it to the first one after it. */
    private Path bridges(Series series) {
        Path path = new Path();
        boolean seen = false, gap = false;
        float lastX = 0, lastY = 0;
        for (PerformanceSeries.Point p : points) {
            Double v = series.of(p);
            if (v == null || !Double.isFinite(v)) { gap = seen; continue; }
            float px = x(p.at), py = y(v);
            if (gap) { path.moveTo(lastX, lastY); path.lineTo(px, py); }
            seen = true; gap = false; lastX = px; lastY = py;
        }
        return path;
    }

    /** The line of [series] in [color], [width] dp wide, with a faint dotted bridge over each of its gaps. */
    private void line(Canvas canvas, Series series, int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(alpha(color, 0x80));
        paint.setStrokeWidth(1.2f * density);
        paint.setPathEffect(dots);
        canvas.drawPath(bridges(series), paint);
        paint.setPathEffect(null);
        stroke(canvas, path(series, false), color, width, false);
    }

    private void stroke(Canvas canvas, Path path, int color, float width, boolean dashed) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(color);
        paint.setStrokeWidth(width * density);
        paint.setPathEffect(dashed ? dash : null);
        canvas.drawPath(path, paint);
        paint.setPathEffect(null);
    }

    private int alpha(int color, int alpha) { return (color & 0x00ffffff) | (alpha << 24); }

    private void drawValue(Canvas canvas) {
        Shader gain = glow(palette.positive, 0x4d, true), loss = glow(palette.negative, 0x4d, false);
        PerformanceSeries.Point previous = null;
        for (PerformanceSeries.Point p : points) {
            if (!p.valued()) { previous = null; continue; }
            if (previous != null) {
                boolean up = (previous.value + p.value) / 2 >= previous.invested;
                band(canvas, x(previous.at), y(previous.value), x(p.at), y(p.value), y(previous.invested), up,
                        up ? gain : loss);
            }
            previous = p;
        }
        stroke(canvas, path(this::invested, true), palette.muted, 1.4f, true);
        line(canvas, this::value, palette.chartLine, 1.6f);
        legend(canvas, new String[]{text(R.string.value), text(R.string.put_in)},
                new int[]{palette.accent, palette.muted}, new boolean[]{false, true});
    }

    // ------------------------------------------------------------------ bands of colour

    /**
     * [color] as a band has it: at [fill] opacity along the line and thinning out to nothing a band's width
     * [below] the line (above it otherwise). A deep fall or a large gain reads as a glow along the line and
     * not as a block of colour.
     */
    private Shader glow(int color, int fill, boolean below) {
        float reach = BAND_DP * density * (below ? 1 : -1);
        int[] colors = {alpha(color, fill), alpha(color, Math.round(fill * BAND_MIDWAY_SHARE)), alpha(color, 0)};
        return new LinearGradient(0, 0, 0, reach, colors, new float[]{0, BAND_MIDWAY, 1}, Shader.TileMode.CLAMP);
    }

    /**
     * The band [glow] along the line from (x0, y0) to (x1, y1), on its side [below] it or above, and no farther
     * than [level]: drawn sheared along the line, so the colour is as strong all along it.
     */
    private void band(Canvas canvas, float x0, float y0, float x1, float y1, float level, boolean below,
                      Shader glow) {
        int from = Math.round(x0), to = Math.round(x1);
        if (to <= from) return;
        float slope = (y1 - y0) / (x1 - x0), reach = BAND_DP * density;
        canvas.save();
        if (below) canvas.clipRect(from, top, to, level); else canvas.clipRect(from, level, to, bottom);
        along.setSkew(0, slope);
        along.postTranslate(0, y0 - slope * x0);
        canvas.concat(along);
        wash.setShader(glow);
        canvas.drawRect(from, below ? 0 : -reach, to, below ? reach : 0, wash);
        canvas.restore();
    }

    private void drawProfit(Canvas canvas) {
        aroundZero(canvas, this::profit, 0x66, 1.4f, text(R.string.profit_loss_dollars), palette.text);
    }

    /** Return on the money put in, as a percent area around zero (same look as the dollar profit). */
    private void drawReturn(Canvas canvas) {
        aroundZero(canvas, this::roi, 0x59, 1.6f, text(R.string.profit_percent_of_invested), palette.chartLine);
    }

    /**
     * [series] as a line with a band of colour on its side towards zero, green above zero and red below, at
     * [fill] opacity along the line, with a one-line legend [name] in [legendColor].
     */
    private void aroundZero(Canvas canvas, Series series, int fill, float width, String name, int legendColor) {
        Shader gain = glow(palette.positive, fill, true), loss = glow(palette.negative, fill, false);
        float zero = y(0);
        boolean open = false;
        float lastX = 0, lastY = 0;
        for (PerformanceSeries.Point p : points) {
            Double v = series.of(p);
            if (v == null || !Double.isFinite(v)) { open = false; continue; }
            float px = x(p.at), py = y(v);
            if (open) {
                // A line crossing zero has a band on either side of it, each on its own side of zero.
                if (lastY < zero || py < zero) band(canvas, lastX, lastY, px, py, zero, true, gain);
                if (lastY > zero || py > zero) band(canvas, lastX, lastY, px, py, zero, false, loss);
            }
            open = true; lastX = px; lastY = py;
        }
        line(canvas, series, palette.chartLine, width);
        legend(canvas, new String[]{name}, new int[]{legendColor}, new boolean[]{false});
    }

    private void drawPrice(Canvas canvas) {
        stroke(canvas, path(this::breakEven, true), palette.muted, 1.4f, true);
        line(canvas, this::price, palette.accent, 2f);
        paint.setStyle(Paint.Style.FILL);
        for (PerformanceSeries.Trade t : frame.trades) {
            if (!(t.price > 0) || t.at < frame.start - PerformanceSeries.DAY_MS) continue;
            float tx = x(Math.max(from, Math.min(to, t.at))), ty = y(t.price);
            paint.setColor(palette.card);
            canvas.drawCircle(tx, ty, 6 * density, paint);
            paint.setColor(palette.positive);
            canvas.drawCircle(tx, ty, 4 * density, paint);
        }
        // A coin without records has no break-even and no purchases: its legend is the price alone.
        if (frame.prices) {
            legend(canvas, new String[]{text(R.string.price)}, new int[]{palette.accent}, new boolean[]{false});
            return;
        }
        legend(canvas, new String[]{text(R.string.price), text(R.string.break_even), text(R.string.purchases)},
                new int[]{palette.accent, palette.muted, palette.positive}, new boolean[]{false, true, false});
    }

    private void crosshair(Canvas canvas, int selected) {
        if (selected < 0) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density);
        paint.setColor(palette.muted);
        paint.setPathEffect(null);
        if (selected >= points.size()) return;
        PerformanceSeries.Point p = points.get(selected);
        float px = x(p.at);
        canvas.drawLine(px, top, px, bottom, paint);
        Double v = primary(p);
        if (v != null) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(palette.card);
            canvas.drawCircle(px, y(v), 5 * density, paint);
            paint.setColor(type == ChartType.PROFIT ? (v >= 0 ? palette.positive : palette.negative) : palette.accent);
            canvas.drawCircle(px, y(v), 3.5f * density, paint);
        }
    }

    private void dates(Canvas canvas, int height) {
        float baseline = height - 3 * density;
        label.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(dateLabel(from), left, baseline, label);
        label.setTextAlign(Paint.Align.RIGHT);
        boolean now = frame.hourly && to == frame.end;
        canvas.drawText(now ? text(R.string.now_lower) : dateLabel(to), right, baseline, label);
        if (right - left > 220 * density) {
            label.setTextAlign(Paint.Align.CENTER);
            String middle = dateLabel(from + (to - from) / 2);
            canvas.drawText(middle, (left + right) / 2, baseline, label);
        }
    }

    private String dateLabel(long at) { return dateFormat.format(Instant.ofEpochMilli(at)); }

    private String axis(double v) {
        if (type == ChartType.RETURN) return String.format(Locale.US, "%+." + Formats.markDecimals(step) + "f%%", v);
        String text = Formats.compactMark(v, step);
        return type == ChartType.PROFIT && v > 0 ? "+" + text : text;
    }

    /** The values the axis is marked at, in USD (percent for return): round amounts of the currency shown. */
    private double[] marks() {
        double[] marks = scale.marks();
        for (int i = 0; i < marks.length; i++) marks[i] /= perUsd;
        return marks;
    }

    // ------------------------------------------------------------------ selection

    /**
     * How far along the plot [position] is, a distance in pixels from the chart's left edge: 0 at the first date
     * drawn (and left of it), 1 at the last (and right of it); the middle before the plot is placed.
     */
    float share(float position) {
        if (!(right > left)) return .5f;
        return Math.max(0f, Math.min(1f, (position - left) / (right - left)));
    }

    /** The date under [position], a distance in pixels from the chart's left edge. */
    int indexAt(float position) {
        double fraction = Math.max(0, Math.min(1, (position - left) / Math.max(1, right - left)));
        return frame.nearest(from + Math.round((to - from) * fraction));
    }
}
