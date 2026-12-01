package com.coinfolio.portfolio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One chart of a {@link PerformanceSeries.Frame}, drawn in one of several styles.
 * Lines break wherever a point has no valuation; nothing is interpolated.
 */
final class PerformanceChartView extends View {
    enum Type {
        /** Market value with the invested amount as a step line; the gap is profit or loss. */
        VALUE,
        /** Total profit in USD around zero. */
        PROFIT,
        /** Return on invested money and the time-weighted return of the period, in percent. */
        RETURN,
        /** Profit earned in each day, week or month of the period. */
        BARS,
        /** Coin price, the break-even price and purchase markers. */
        PRICE
    }

    interface Listener { void selected(PerformanceSeries.Point point, PerformanceSeries.Bar bar); }

    private interface Series { Double of(PerformanceSeries.Point p); }

    private final PerformanceSeries.Frame frame;
    private final Type type;
    private final AuroraTheme.Palette palette;
    private final Listener listener;
    private final List<PerformanceSeries.Point> points;
    private final List<PerformanceSeries.Bar> bars;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect dash;
    private final float density;
    private final DateTimeFormatter dateFormat;
    private float left, right, top, bottom;
    private double low, high, step;
    private int selected = -1;
    private boolean drawn, horizontal;
    /** Share of the plot already drawn; below 1 while the draw-in animation runs. */
    private float progress = 1f;
    private android.animation.ValueAnimator drawIn;
    private float downX, downY;

    PerformanceChartView(Context context, PerformanceSeries.Frame frame, Type type, AuroraTheme.Palette palette,
                         long selectedAt, Listener listener) {
        super(context);
        this.frame = frame; this.type = type; this.palette = palette; this.listener = listener;
        this.points = frame.points;
        this.bars = type == Type.BARS ? frame.bars() : new ArrayList<>();
        density = getResources().getDisplayMetrics().density;
        dash = new DashPathEffect(new float[]{5 * density, 4 * density}, 0);
        dateFormat = DateTimeFormatter.ofPattern(frame.hourly ? "HH:mm" : "dd.MM.yy", Locale.ROOT).withZone(ZoneOffset.UTC);
        label.setTextSize(10 * getResources().getDisplayMetrics().scaledDensity);
        label.setColor(palette.muted);
        computeRange();
        setFocusable(true);
        setClickable(true);
        setContentDescription(description());
        int initial;
        if (type == Type.BARS) initial = bars.size() - 1;
        else if (selectedAt != 0 && !points.isEmpty()) initial = frame.nearest(selectedAt);
        else initial = lastIndex();
        select(initial);
    }

    boolean hasDrawn() { return drawn; }

    /** Draws the series from left to right once, the first time this chart is shown. */
    void animateIn(long millis) {
        if (drawIn != null) drawIn.cancel();
        progress = 0f;
        drawIn = android.animation.ValueAnimator.ofFloat(0f, 1f);
        drawIn.setDuration(millis);
        drawIn.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        drawIn.addUpdateListener(a -> { progress = (float) a.getAnimatedValue(); invalidate(); });
        drawIn.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (drawIn != null) { drawIn.cancel(); drawIn = null; }
        progress = 1f;
        super.onDetachedFromWindow();
    }

    // ------------------------------------------------------------------ data

    private Double value(PerformanceSeries.Point p) { return p.value; }
    private Double invested(PerformanceSeries.Point p) { return p.valued() ? p.invested : null; }
    private Double profit(PerformanceSeries.Point p) { return p.profit(); }
    private Double roi(PerformanceSeries.Point p) { return p.roi(); }
    private Double twr(PerformanceSeries.Point p) { return frame.twr(p); }
    private Double price(PerformanceSeries.Point p) { return p.price; }
    private Double breakEven(PerformanceSeries.Point p) { return p.breakEven(); }

    private int lastIndex() {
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

    private void computeRange() {
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        List<Series> series = new ArrayList<>();
        switch (type) {
            case VALUE: series.add(this::value); series.add(this::invested); min = 0; break;
            case PROFIT: series.add(this::profit); min = 0; max = 0; break;
            case RETURN: series.add(this::roi); min = 0; max = 0; break;
            case PRICE: series.add(this::price); series.add(this::breakEven); break;
            case BARS: min = 0; max = 0; for (PerformanceSeries.Bar b : bars) { min = Math.min(min, b.profit); max = Math.max(max, b.profit); } break;
        }
        for (PerformanceSeries.Point p : points)
            for (Series s : series) {
                Double v = s.of(p);
                if (v != null && Double.isFinite(v)) { min = Math.min(min, v); max = Math.max(max, v); }
            }
        if (type == Type.PRICE) for (PerformanceSeries.Trade t : frame.trades) {
            if (t.price > 0) { min = Math.min(min, t.price); max = Math.max(max, t.price); }
        }
        if (!Double.isFinite(min) || !Double.isFinite(max)) { min = 0; max = 1; }
        if (max - min < 1e-12) {
            double pad = Math.max(Math.abs(max) * .1, type == Type.RETURN ? 1 : 1e-6);
            min = type == Type.VALUE ? 0 : min - pad;
            max = max + pad;
        }
        if (type == Type.PRICE) { double pad = (max - min) * .06; min = Math.max(0, min - pad); max += pad; }
        step = niceStep(max - min, 4);
        low = Math.floor(min / step) * step;
        high = Math.ceil(max / step) * step;
        if (high - low < step) high = low + step;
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

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        float widest = 0;
        for (double v = low; v <= high + step / 2; v += step) widest = Math.max(widest, label.measureText(axis(v)));
        left = Math.min(widest + 10 * density, width * .3f);
        right = width - 6 * density;
        top = 22 * density;
        bottom = height - label.getTextSize() - 10 * density;
    }

    private float x(long at) {
        long start = frame.start, end = Math.max(frame.end, start + 1);
        return left + (right - left) * (float) ((double) (at - start) / (end - start));
    }

    private float y(double v) { return bottom - (bottom - top) * (float) ((v - low) / (high - low)); }

    private float barX(int i) { return left + (right - left) * (i + .5f) / Math.max(1, bars.size()); }

    // ------------------------------------------------------------------ drawing

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        drawn = true;
        if (bottom <= top || right <= left) return;
        grid(canvas);
        canvas.save();
        if (progress < 1f) canvas.clipRect(0, 0, left + (right - left) * progress, getHeight());
        switch (type) {
            case VALUE: drawValue(canvas); break;
            case PROFIT: drawProfit(canvas); break;
            case RETURN: drawReturn(canvas); break;
            case BARS: drawBars(canvas); break;
            case PRICE: drawPrice(canvas); break;
        }
        canvas.restore();
        if (progress >= 1f) crosshair(canvas);
        dates(canvas);
    }

    private void grid(Canvas canvas) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density * .75f);
        paint.setPathEffect(null);
        for (double v = low; v <= high + step / 2; v += step) {
            float gy = y(v);
            boolean zero = Math.abs(v) < step / 1e6 && type != Type.VALUE && type != Type.PRICE;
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
            canvas.drawText(names[i], lx, ly, label);
            lx += label.measureText(names[i]) + 12 * density;
        }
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
        Path gain = new Path(), loss = new Path();
        PerformanceSeries.Point previous = null;
        for (PerformanceSeries.Point p : points) {
            if (!p.valued()) { previous = null; continue; }
            if (previous != null) {
                float x0 = x(previous.at), x1 = x(p.at);
                Path target = (previous.value + p.value) / 2 >= previous.invested ? gain : loss;
                target.moveTo(x0, y(previous.value));
                target.lineTo(x1, y(p.value));
                target.lineTo(x1, y(previous.invested));
                target.lineTo(x0, y(previous.invested));
                target.close();
            }
            previous = p;
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(alpha(palette.positive, 0x33)); canvas.drawPath(gain, paint);
        paint.setColor(alpha(palette.negative, 0x33)); canvas.drawPath(loss, paint);
        stroke(canvas, path(this::invested, true), palette.muted, 1.4f, true);
        stroke(canvas, path(this::value, false), palette.chartLine, 1.6f, false);
        legend(canvas, new String[]{"Стоимость", "Вложено"}, new int[]{palette.accent, palette.muted}, new boolean[]{false, true});
    }

    private void drawProfit(Canvas canvas) {
        Path area = new Path();
        float zero = y(0);
        boolean open = false;
        float lastX = 0;
        for (PerformanceSeries.Point p : points) {
            Double v = profit(p);
            if (v == null) {
                if (open) { area.lineTo(lastX, zero); area.close(); open = false; }
                continue;
            }
            float px = x(p.at);
            if (!open) { area.moveTo(px, zero); open = true; }
            area.lineTo(px, y(v));
            lastX = px;
        }
        if (open) { area.lineTo(lastX, zero); area.close(); }
        paint.setStyle(Paint.Style.FILL);
        canvas.save(); canvas.clipRect(left, top, right, zero);
        paint.setColor(alpha(palette.positive, 0x55)); canvas.drawPath(area, paint);
        canvas.restore();
        canvas.save(); canvas.clipRect(left, zero, right, bottom);
        paint.setColor(alpha(palette.negative, 0x55)); canvas.drawPath(area, paint);
        canvas.restore();
        stroke(canvas, path(this::profit, false), palette.chartLine, 1.4f, false);
        legend(canvas, new String[]{"Прибыль / убыток, $"}, new int[]{palette.text}, new boolean[]{false});
    }

    private void drawReturn(Canvas canvas) {
        // Return on the money put in, as a percent area around zero (same look as the dollar profit).
        Path area = new Path();
        float zero = y(0);
        boolean open = false;
        float lastX = 0;
        for (PerformanceSeries.Point p : points) {
            Double v = roi(p);
            if (v == null) { if (open) { area.lineTo(lastX, zero); area.close(); open = false; } continue; }
            float px = x(p.at);
            if (!open) { area.moveTo(px, zero); open = true; }
            area.lineTo(px, y(v));
            lastX = px;
        }
        if (open) { area.lineTo(lastX, zero); area.close(); }
        paint.setStyle(Paint.Style.FILL);
        canvas.save(); canvas.clipRect(left, top, right, zero);
        paint.setColor(alpha(palette.positive, 0x40)); canvas.drawPath(area, paint);
        canvas.restore();
        canvas.save(); canvas.clipRect(left, zero, right, bottom);
        paint.setColor(alpha(palette.negative, 0x40)); canvas.drawPath(area, paint);
        canvas.restore();
        stroke(canvas, path(this::roi, false), palette.chartLine, 1.6f, false);
        legend(canvas, new String[]{"Прибыль, % от вложенного"}, new int[]{palette.chartLine}, new boolean[]{false});
    }

    private void drawBars(Canvas canvas) {
        float zero = y(0);
        float width = Math.max(2 * density, (right - left) / Math.max(1, bars.size()) * .7f);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < bars.size(); i++) {
            PerformanceSeries.Bar b = bars.get(i);
            int color = b.profit >= 0 ? palette.positive : palette.negative;
            paint.setColor(i == selected ? color : alpha(color, 0xb0));
            float cx = barX(i), by = y(b.profit);
            float radius = Math.min(4 * density, width / 2);
            canvas.drawRoundRect(cx - width / 2, Math.min(by, zero), cx + width / 2, Math.max(by, zero) + .5f,
                    radius, radius, paint);
        }
        legend(canvas, new String[]{"Прибыль за " + unitName()}, new int[]{palette.positive}, new boolean[]{false});
    }

    private String unitName() {
        String unit = bars.isEmpty() ? "month" : bars.get(0).unit;
        switch (unit) {
            case "day": return "день";
            case "week": return "неделю";
            case "quarter": return "квартал";
            default: return "месяц";
        }
    }

    private void drawPrice(Canvas canvas) {
        stroke(canvas, path(this::breakEven, true), palette.muted, 1.4f, true);
        stroke(canvas, path(this::price, false), palette.accent, 2f, false);
        paint.setStyle(Paint.Style.FILL);
        for (PerformanceSeries.Trade t : frame.trades) {
            if (!(t.price > 0) || t.at < frame.start - PerformanceSeries.DAY_MS) continue;
            float tx = x(Math.max(frame.start, Math.min(frame.end, t.at))), ty = y(t.price);
            paint.setColor(palette.card);
            canvas.drawCircle(tx, ty, 6 * density, paint);
            paint.setColor(palette.positive);
            canvas.drawCircle(tx, ty, 4 * density, paint);
        }
        legend(canvas, new String[]{"Цена", "Безубыточность", "Покупки"},
                new int[]{palette.accent, palette.muted, palette.positive}, new boolean[]{false, true, false});
    }

    private void crosshair(Canvas canvas) {
        if (selected < 0) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density);
        paint.setColor(palette.muted);
        paint.setPathEffect(null);
        if (type == Type.BARS) return;
        if (selected >= points.size()) return;
        PerformanceSeries.Point p = points.get(selected);
        float px = x(p.at);
        canvas.drawLine(px, top, px, bottom, paint);
        Double v = primary(p);
        if (v != null) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(palette.card);
            canvas.drawCircle(px, y(v), 5 * density, paint);
            paint.setColor(type == Type.PROFIT ? (v >= 0 ? palette.positive : palette.negative) : palette.accent);
            canvas.drawCircle(px, y(v), 3.5f * density, paint);
        }
    }

    private void dates(Canvas canvas) {
        float baseline = getHeight() - 3 * density;
        label.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(dateLabel(frame.start), left, baseline, label);
        label.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(frame.hourly ? "сейчас" : dateLabel(frame.end), right, baseline, label);
        if (right - left > 220 * density) {
            label.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(dateLabel(frame.start + (frame.end - frame.start) / 2), (left + right) / 2, baseline, label);
        }
    }

    private String dateLabel(long at) { return dateFormat.format(Instant.ofEpochMilli(at)); }

    private String axis(double v) {
        if (type == Type.RETURN) return String.format(Locale.US, step < 1 ? "%+.1f%%" : "%+.0f%%", v);
        double a = Math.abs(v);
        String sign = v < 0 ? "-" : type == Type.PROFIT || type == Type.BARS ? (v > 0 ? "+" : "") : "";
        if (a == 0) return "$0";
        if (a >= 1e9) return sign + String.format(Locale.US, "$%.1fB", a / 1e9);
        if (a >= 1e6) return sign + String.format(Locale.US, "$%.1fM", a / 1e6);
        if (a >= 1e4) return sign + String.format(Locale.US, "$%.0fK", a / 1e3);
        if (a >= 1e3) return sign + String.format(Locale.US, "$%.1fK", a / 1e3);
        if (a >= 1 || step >= 1) return sign + String.format(Locale.US, "$%.0f", a);
        int decimals = (int) Math.min(8, Math.max(2, Math.ceil(-Math.log10(step)) + 1));
        return sign + String.format(Locale.US, "$%." + decimals + "f", a);
    }

    private String description() {
        String name;
        switch (type) {
            case PROFIT: name = "График прибыли и убытка в долларах"; break;
            case RETURN: name = "График доходности в процентах"; break;
            case BARS: name = "Прибыль по периодам"; break;
            case PRICE: name = "График цены монеты с ценой безубыточности и покупками"; break;
            default: name = "График стоимости и вложенной суммы"; break;
        }
        return name + ". Коснитесь графика или используйте стрелки, чтобы выбрать дату.";
    }

    // ------------------------------------------------------------------ selection

    private void select(int index) {
        int size = type == Type.BARS ? bars.size() : points.size();
        if (size == 0) return;
        selected = Math.max(0, Math.min(size - 1, index));
        if (type == Type.BARS) {
            PerformanceSeries.Bar bar = bars.get(selected);
            listener.selected(nearestPointAfter(bar), bar);
        } else {
            listener.selected(points.get(selected), null);
        }
        invalidate();
    }

    private PerformanceSeries.Point nearestPointAfter(PerformanceSeries.Bar bar) {
        PerformanceSeries.Point last = null;
        long next = selected + 1 < bars.size() ? bars.get(selected + 1).at : Long.MAX_VALUE;
        for (PerformanceSeries.Point p : points) if (p.valued() && p.at < next) last = p;
        return last;
    }

    PerformanceSeries.Point selectedPoint() {
        return type == Type.BARS || selected < 0 || selected >= points.size() ? null : points.get(selected);
    }

    private void scrub(float position) {
        if (type == Type.BARS) {
            select((int) ((position - left) / Math.max(1, right - left) * bars.size()));
            return;
        }
        double fraction = Math.max(0, Math.min(1, (position - left) / Math.max(1, right - left)));
        select(frame.nearest(frame.start + Math.round((frame.end - frame.start) * fraction)));
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX(); downY = event.getY(); horizontal = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!horizontal && Math.abs(event.getX() - downX) > 8 * density
                        && Math.abs(event.getX() - downX) > Math.abs(event.getY() - downY)) {
                    horizontal = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (horizontal) scrub(event.getX());
                return true;
            case MotionEvent.ACTION_UP:
                scrub(event.getX());
                performClick();
                return true;
            default:
                return true;
        }
    }

    @Override public boolean performClick() { super.performClick(); return true; }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            select(selected + (code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1));
            return true;
        }
        return super.onKeyDown(code, event);
    }
}
