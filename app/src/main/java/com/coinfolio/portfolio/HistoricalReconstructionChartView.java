package com.coinfolio.portfolio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Reconstructed USD values; each series preserves its own unknown-value gaps.
 * The caller must omit this view entirely while financial privacy is enabled. */
public final class HistoricalReconstructionChartView extends View {
    private final List<HistoricalReconstruction.Bucket> buckets;
    private final String period;
    private final String valueLabel;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public HistoricalReconstructionChartView(Context context, List<HistoricalReconstruction.Bucket> buckets) {
        this(context, buckets, BalanceHistory.PERIOD_DAY);
    }

    public HistoricalReconstructionChartView(Context context, List<HistoricalReconstruction.Bucket> buckets, String period) {
        this(context, buckets, period, "Портфель");
    }

    public HistoricalReconstructionChartView(Context context, List<HistoricalReconstruction.Bucket> buckets, String period, String valueLabel) {
        super(context);
        BalanceHistory.validatePeriod(period);
        if (buckets == null) throw new IllegalArgumentException("История для диаграммы не указана.");
        if (valueLabel == null || valueLabel.trim().isEmpty() || valueLabel.length() > 80)
            throw new IllegalArgumentException("Не указано название стоимости для диаграммы.");
        this.buckets = Collections.unmodifiableList(new ArrayList<>(buckets));
        this.period = period;
        this.valueLabel = valueLabel.trim();
        long previous = Long.MIN_VALUE;
        for (HistoricalReconstruction.Bucket bucket : this.buckets) {
            if (bucket == null || bucket.start <= previous)
                throw new IllegalArgumentException("Нарушен порядок истории диаграммы.");
            previous = bucket.start;
        }
        setContentDescription(accessibleDescription());
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        setFocusable(true);
        setMinimumHeight((int) dp(240));
    }

    private float dp(float value) { return value * getResources().getDisplayMetrics().density; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        AuroraTheme.Palette palette = AuroraTheme.palette(getContext());
        float width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0) return;
        if (buckets.isEmpty()) {
            paint.setColor(palette.muted);paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);
            fittedText(canvas, "Нет завершённых дней", width / 2, height / 2 - dp(8), dp(13), Math.max(0, width - dp(20)));
            fittedText(canvas, "с покупками или операциями", width / 2, height / 2 + dp(12), dp(13), Math.max(0, width - dp(20)));
            return;
        }
        if (width < dp(100) || height < dp(100)) return;
        float legendHeight = drawLegend(canvas, width, palette);
        float left = Math.min(dp(62), width * .28f), right = width - dp(16);
        float top = legendHeight + dp(14), bottom = height - dp(32);
        if (right <= left || bottom <= top) return;
        double maximum = 0;
        for (HistoricalReconstruction.Bucket bucket : buckets) {
            if (known(bucket.totalValue)) maximum = Math.max(maximum, bucket.totalValue);
            if (known(bucket.invested)) maximum = Math.max(maximum, bucket.invested);
        }
        double scale = maximum > 0 ? maximum : 1;
        paint.setTextAlign(Paint.Align.RIGHT);
        for (int i = 0; i < 3; i++) {
            float y = top + (bottom - top) * i / 2;
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));paint.setColor(palette.chartGrid);
            canvas.drawLine(left, y, right, y, paint);
            double amount = maximum * ((2 - i) / 2.0);
            if (maximum == 0 && i != 2) continue;
            if (i == 1 && (amount == 0 || amount == maximum)) continue;
            paint.setStyle(Paint.Style.FILL);paint.setColor(palette.muted);
            fittedText(canvas, axisMoney(amount), left - dp(7), y + dp(3), dp(10), Math.max(0, left - dp(12)));
        }
        drawSeries(canvas, true, palette.chartLine, scale, left, top, right, bottom);
        drawSeries(canvas, false, palette.chartInvested, scale, left, top, right, bottom);
        drawDates(canvas, left, right, bottom + dp(21), palette.muted);
    }

    private float drawLegend(Canvas canvas, float width, AuroraTheme.Palette palette) {
        paint.setStyle(Paint.Style.FILL);paint.setTextSize(dp(11));paint.setTextAlign(Paint.Align.LEFT);
        float start = dp(16), y = dp(16), swatch = dp(18), gap = dp(6);
        float firstWidth = swatch + gap + paint.measureText(valueLabel), secondWidth = swatch + gap + paint.measureText("Инвестировано");
        drawLegendItem(canvas, valueLabel, palette.chartLine, start, y, width - start - dp(12), palette.muted);
        float secondX = start + firstWidth + dp(18);
        if (secondX + secondWidth > width - dp(12)) {secondX = start;y += dp(17);}
        drawLegendItem(canvas, "Инвестировано", palette.chartInvested, secondX, y, width - secondX - dp(12), palette.muted);
        return y + dp(3);
    }

    private void drawLegendItem(Canvas canvas, String title, int color, float x, float y, float maximumWidth, int mutedColor) {
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(3));paint.setColor(color);
        canvas.drawLine(x, y - dp(4), x + dp(18), y - dp(4), paint);
        paint.setStyle(Paint.Style.FILL);paint.setTextSize(dp(11));paint.setColor(mutedColor);
        fittedText(canvas, title, x + dp(24), y, dp(11), maximumWidth - dp(24));
    }

    private void drawSeries(Canvas canvas, boolean total, int color, double maximum,
                            float left, float top, float right, float bottom) {
        boolean connected = false;float previousX = 0, previousY = 0;
        for (int i = 0; i < buckets.size(); i++) {
            HistoricalReconstruction.Bucket bucket = buckets.get(i);
            Double amount = total ? bucket.totalValue : bucket.invested;
            // A missing market quote must not break a known invested series.
            // A missing invested value must not create a zero point either.
            if (!known(amount)) {connected = false;continue;}
            float x = buckets.size() == 1 ? (left + right) / 2 : left + (right - left) * i / (buckets.size() - 1);
            // Divide before multiplying: even a finite near-maximum double must
            // not overflow when converted to a bounded pixel coordinate.
            float y = bottom - (float) (amount / maximum) * (bottom - top);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.75f));paint.setColor(color);
            if (connected) canvas.drawLine(previousX, previousY, x, y, paint);
            else {
                HistoricalReconstruction.Bucket next = i + 1 < buckets.size() ? buckets.get(i + 1) : null;
                boolean continues = next != null && known(total ? next.totalValue : next.invested);
                // Only an isolated known value needs a marker. Per-point circles
                // and their halos obscure the line when daily history is dense.
                if (!continues) {
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(x, y, dp(1.75f), paint);
                }
            }
            previousX = x;previousY = y;connected = true;
        }
    }

    private void drawDates(Canvas canvas, float left, float right, float y, int mutedColor) {
        paint.setStyle(Paint.Style.FILL);paint.setTextSize(dp(10));paint.setColor(mutedColor);
        String first = dateLabel(buckets.get(0).start), last = dateLabel(buckets.get(buckets.size() - 1).start);
        if (buckets.size() == 1) {
            paint.setTextAlign(Paint.Align.CENTER);fittedText(canvas, first, (left + right) / 2, y, dp(10), right - left);return;
        }
        float firstWidth = paint.measureText(first), lastWidth = paint.measureText(last), available = right - left;
        if (firstWidth + lastWidth + dp(10) > available) {
            paint.setTextAlign(Paint.Align.RIGHT);fittedText(canvas, last, right, y, dp(10), available);return;
        }
        paint.setTextAlign(Paint.Align.LEFT);canvas.drawText(first, left, y, paint);
        paint.setTextAlign(Paint.Align.RIGHT);canvas.drawText(last, right, y, paint);
        if (buckets.size() > 2) {
            int index = buckets.size() / 2;
            String middle = dateLabel(buckets.get(index).start);
            float middleX = left + available * index / (buckets.size() - 1), halfWidth = paint.measureText(middle) / 2;
            if (middleX - halfWidth > left + firstWidth + dp(8) && middleX + halfWidth < right - lastWidth - dp(8)) {
                paint.setTextAlign(Paint.Align.CENTER);canvas.drawText(middle, middleX, y, paint);
            }
        }
    }

    private String dateLabel(long at) {
        String pattern = BalanceHistory.PERIOD_MONTH.equals(period) ? "MM.yyyy" : "dd.MM.yy";
        return DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(at));
    }

    private static String axisMoney(double value) {
        if (value == 0) return "$0";
        if (value >= 1e12 || value < .01) return String.format(Locale.US, "$%.1e", value);
        if (value >= 1e9) return String.format(Locale.US, "$%.1fB", value / 1e9);
        if (value >= 1e6) return String.format(Locale.US, "$%.1fM", value / 1e6);
        if (value >= 1e3) return String.format(Locale.US, "$%.1fK", value / 1e3);
        return String.format(Locale.US, "$%.0f", value);
    }

    private void fittedText(Canvas canvas, String text, float x, float y, float size, float maximumWidth) {
        if (maximumWidth <= 0) return;
        paint.setTextSize(size);float width = paint.measureText(text);
        if (width > maximumWidth && width > 0) paint.setTextSize(size * maximumWidth / width);
        canvas.drawText(text, x, y, paint);
    }

    private static boolean known(Double amount) {
        return amount != null && Double.isFinite(amount) && amount >= 0;
    }

    private String accessibleDescription() {
        if (buckets.isEmpty()) return "Реконструкция по покупкам пуста: нет завершённых дней с покупками или операциями.";
        String periodName = BalanceHistory.PERIOD_WEEK.equals(period) ? "неделям с понедельника" : BalanceHistory.PERIOD_MONTH.equals(period) ? "месяцам" : "дням";
        StringBuilder text = new StringBuilder("Реконструкция по покупкам, по ").append(periodName)
            .append(" UTC. Линия стоимости: ").append(valueLabel)
            .append(". Линия вложений: фактически инвестировано. Последний календарный день периода; неизвестная стоимость остаётся разрывом. Инвестировано показывается независимо от наличия рыночных цен. Это суммы, а не доходность с поправкой на пополнения.");
        NumberFormat money = NumberFormat.getCurrencyInstance(Locale.US);
        for (HistoricalReconstruction.Bucket bucket : buckets) {
            text.append(' ').append(bucket.date == null ? bucket.key : bucket.date).append(": ").append(valueLabel).append(' ')
                .append(known(bucket.totalValue) ? money.format(bucket.totalValue) : "нет полной оценки")
                .append(", инвестировано ").append(known(bucket.invested) ? money.format(bucket.invested) : "неизвестно").append('.');
        }
        return text.toString();
    }
}
