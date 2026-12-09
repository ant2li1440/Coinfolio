package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.graphics.Rect;
import android.view.View;
import android.widget.LinearLayout;

import com.coinfolio.portfolio.domain.PerformanceSeries;

import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.function.BooleanSupplier;

/**
 * One frame of the value history on screen: the touched point's date, figure and facts above the
 * chart, the chart itself and its explanation. Remembers the chosen date of each chart and which
 * chart was shown last, so the motion moves only a chart that is new or comes back. Loading and
 * calculating the history stay with the activity.
 */
final class ChartPanel {
    /** What the panel needs from the activity that shows it. */
    interface Host {
        boolean amountsHidden();
        /** Tickers of [ids], comma-separated. */
        String symbols(List<String> ids);
        String symbol(String coin);
        void render();
        void show(Dialog dialog);
    }

    static final String PRIVATE_VALUE = "••••";

    private final Activity activity;
    private final ViewKit kit;
    private final AuroraMotion motion;
    private final Host host;
    /** The date chosen on each chart, by chart key; 0 or absent is the latest point. */
    private final Map<String, Long> dates = new HashMap<>();
    /** The chart shown last (its key and type), on this screen or an earlier one. */
    private String displayedSignature;
    /** Whether the screen being drawn shows a chart yet, and whether the screen drawn before it did. */
    private boolean shown, shownBefore;

    ChartPanel(Activity activity, ViewKit kit, AuroraMotion motion, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.motion = motion;
        this.host = host;
    }

    /** The screen is about to be redrawn: whether it showed a chart is now the screen before's. */
    void beforeRedraw() {
        shownBefore = shown;
        shown = false;
    }

    /** Another account: the chosen dates belong to the previous portfolio. */
    void clearDates() {
        dates.clear();
    }

    static String title(ChartType type) {
        switch (type) {
            case PROFIT: return "Прибыль";
            case RETURN: return "Доходность";
            case PRICE: return "Цена";
            default: return "Стоимость";
        }
    }

    static String explanation(ChartType type) {
        switch (type) {
            case PROFIT: return "Прибыль = стоимость − вложено. Докупки не дают скачков.";
            case RETURN: return "Прибыль в процентах от вложенных денег. Докупки не дают скачков.";
            case PRICE: return "Точки — ваши покупки. Цена выше линии безубыточности — позиция в плюсе.";
            default: return "Пунктир — вложенная сумма. Зелёная зона — прибыль, красная — убыток.";
        }
    }

    /** A moment in UTC with minutes: «Сейчас · …» and the history retry time. */
    static String historyTime(long at) {
        SimpleDateFormat format = I18n.getEnglish() ? new SimpleDateFormat("d MMM yyyy HH:mm 'UTC'", Locale.ENGLISH)
                : new SimpleDateFormat("dd.MM.yyyy HH:mm 'UTC'", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(at));
    }

    static String axisTime(long at, boolean hourly) {
        SimpleDateFormat format = I18n.getEnglish()
                ? new SimpleDateFormat(hourly ? "d MMM HH:mm" : "d MMM yyyy", Locale.ENGLISH)
                : new SimpleDateFormat(hourly ? "dd.MM HH:mm" : "dd.MM.yyyy", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(at));
    }

    /** The UTC day of [at] as local midnight, for the date picker's bounds. */
    static long localCalendarDate(long at) {
        return Instant.ofEpochMilli(at).atOffset(ZoneOffset.UTC).toLocalDate()
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private String money(Double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.money(value);
    }

    private String signedMoney(Double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedMoney(value);
    }

    private String signedPercent(Double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedPercent(value);
    }

    private String quantity(double n) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.quantity(n);
    }

    private String unitPrice(Double quote) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.unitPrice(quote);
    }

    /**
     * Draws [frame] as a [type] chart, with the readout above it and the explanation under it. [selectionKey]
     * names the chart (scope and period) for its chosen date.
     */
    void render(LinearLayout panel, PerformanceSeries.Frame frame, String coin, String selectionKey,
                ChartType type) {
        ChartReadout readout = new ChartReadout(activity, kit.muted, kit.ink);
        long selected = dates.getOrDefault(selectionKey, 0L);
        String symbol = coin == null ? "" : " " + host.symbol(coin);
        PerformanceChartView chart = new PerformanceChartView(activity, frame, type, kit.palette, selected,
                point -> {
            readout.setAt(point.at);
            String stamp = point.live ? "Сейчас · " + historyTime(point.at) : axisTime(point.at, frame.hourly);
            Double profit = point.profit();
            String value;
            int color;
            switch (type) {
                case PROFIT:
                    value = profit == null ? "Нет оценки" : signedMoney(profit);
                    color = profit == null ? kit.muted : profit < 0 ? kit.negative : kit.positive;
                    break;
                case RETURN:
                    value = point.roi() == null ? "Нет оценки" : signedPercent(point.roi());
                    color = point.roi() == null ? kit.muted : point.roi() < 0 ? kit.negative : kit.positive;
                    break;
                case PRICE:
                    value = point.price == null ? "Нет цены" : unitPrice(point.price);
                    color = kit.ink;
                    break;
                default:
                    value = point.value == null ? "Нет оценки" : money(point.value);
                    color = kit.ink;
            }
            readout.show(stamp, value, color, pointFacts(point, frame, coin, symbol));
        });
        // The chart has told the readout its first date: on the page from now on, the readout shows it from its
        // first frame, as tall as it stays (a page drawn again keeps its scroll before that frame).
        ReadoutCalendar calendar = frame.hourly ? null
                : new ReadoutCalendar(kit.iconLook("calendar"), "Выбрать дату", kit.motion(),
                        () -> pickDay(readout, frame, selectionKey));
        panel.addView(readout.view(calendar), new LinearLayout.LayoutParams(-1, -2));
        chart.setOnClickListener(view -> {
            if (readout.getAt() != null) dates.put(selectionKey, readout.getAt());
        });
        LinearLayout.LayoutParams chartParams = new LinearLayout.LayoutParams(-1, kit.dp(220));
        chartParams.topMargin = kit.dp(6);
        panel.addView(chart, chartParams);
        chart.onFingerDown(() -> motion.finishChart(chart.getState()));
        kit.addNote(panel, explanation(type), 11, kit.muted);
        String signature = selectionKey + "/" + type;
        boolean newContent = !signature.equals(displayedSignature);
        displayedSignature = signature;
        shown = true;
        // A new chart fades in and is drawn in; the same chart, back after a screen without it, only fades in;
        // the same chart drawn again stays as it is.
        BooleanSupplier seen = () -> chart.getGlobalVisibleRect(new Rect());
        if (newContent && motion.enabled()) {
            chart.getState().animateIn(350);
            motion.showChart(chart.getState(), seen);
        } else if (!shownBefore) motion.showChart(chart.getState(), seen);
    }

    /** The calendar: a day of [frame] around the one [readout] shows; the chart is drawn again at the picked day. */
    private void pickDay(ChartReadout readout, PerformanceSeries.Frame frame, String selectionKey) {
        Long shown = readout.getAt();
        if (shown == null) return;
        LocalDate date = Instant.ofEpochMilli(shown).atOffset(ZoneOffset.UTC).toLocalDate();
        DatePickerDialog picker = new DatePickerDialog(activity, (dp, y, m, d) -> {
            long at = (LocalDate.of(y, m + 1, d).toEpochDay() + 1) * 86_400_000L - 1;
            dates.put(selectionKey, at);
            host.render();
        }, date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth());
        picker.getDatePicker().setMinDate(localCalendarDate(frame.points.get(0).at));
        picker.getDatePicker().setMaxDate(localCalendarDate(frame.points.get(frame.points.size() - 1).at));
        host.show(picker);
    }

    private String pointFacts(PerformanceSeries.Point point, PerformanceSeries.Frame frame, String coin,
                              String symbol) {
        StringBuilder facts = new StringBuilder();
        facts.append("Стоимость ").append(point.value == null ? "—" : money(point.value))
                .append(" · Вложено ").append(point.valued() ? money(point.invested) : "—");
        facts.append("\nПрибыль ").append(signedMoney(point.profit())).append(" (").append(signedPercent(point.roi()))
                .append(")");
        Double twr = frame.twr(point);
        if (twr != null) facts.append(" · Доходность портфеля за период ").append(signedPercent(twr));
        if (coin != null) {
            facts.append("\nОстаток ").append(point.quantity == null ? "—" : quantity(point.quantity) + symbol)
                    .append(" · Цена ").append(unitPrice(point.price));
            facts.append("\nСредняя цена покупки ").append(unitPrice(point.average))
                    .append(" · Безубыточность ").append(unitPrice(point.breakEven()));
        }
        if (!point.estimated.isEmpty())
            facts.append("\nПо последней известной цене: ").append(shortSymbols(point.estimated));
        if (!point.excluded.isEmpty())
            facts.append("\nБез учёта (нет котировок): ").append(shortSymbols(point.excluded));
        return facts.toString();
    }

    /** At most five tickers, then "и ещё N". */
    private String shortSymbols(List<String> ids) {
        if (ids.size() <= 5) return host.symbols(ids);
        return host.symbols(ids.subList(0, 5)) + " и ещё " + (ids.size() - 5);
    }
}
