package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.domain.Portfolio;

import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.TextStyle;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * One frame of the value history on screen: the touched point's date, figure and facts above the
 * chart, the chart itself and its explanation. Remembers the chosen date of each chart and hands
 * the previous chart to the motion so a new period morphs from the old one. Loading and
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
    private String displayedSignature;
    private PerformanceChartView displayed;
    private String displayedKey;
    private PerformanceChartView outgoing;
    private String outgoingKey;

    ChartPanel(Activity activity, ViewKit kit, AuroraMotion motion, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.motion = motion;
        this.host = host;
    }

    /** The screen is about to be redrawn: the chart on it becomes the one a new chart morphs from. */
    void beforeRedraw() {
        outgoing = displayed;
        outgoingKey = displayedKey;
        displayed = null;
        displayedKey = null;
    }

    /** A different page or account: nothing to morph from. */
    void forgetOutgoing() {
        outgoing = null;
        outgoingKey = null;
    }

    /** Another account: the chosen dates belong to the previous portfolio. */
    void clearDates() {
        dates.clear();
    }

    static String title(PerformanceChartView.Type type) {
        switch (type) {
            case PROFIT: return "Прибыль";
            case RETURN: return "Доходность";
            case BARS: return "Периоды";
            case PRICE: return "Цена";
            default: return "Стоимость";
        }
    }

    static String explanation(PerformanceChartView.Type type) {
        switch (type) {
            case PROFIT: return "Прибыль = стоимость − вложено. Докупки не дают скачков.";
            case RETURN: return "Прибыль в процентах от вложенных денег. Докупки не дают скачков.";
            case BARS: return "Сколько портфель заработал или потерял в каждом периоде.";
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
     * Draws [frame] as a [type] chart. [selectionKey] names the chart (scope and period) for its
     * chosen date; [compact] leaves out the headings and the explanation.
     */
    void render(LinearLayout panel, PerformanceSeries.Frame frame, String coin, String selectionKey,
                PerformanceChartView.Type type, boolean compact) {
        LinearLayout headings = kit.horizontal();
        TextView stamp = kit.text("", 12, kit.muted, true);
        stamp.setGravity(Gravity.CENTER_VERTICAL);
        headings.addView(stamp, new LinearLayout.LayoutParams(0, kit.dp(48), 1));
        View dayPicker = kit.icon("calendar", "Выбрать дату", () -> pickDay(stamp, frame, selectionKey));
        headings.addView(dayPicker, new LinearLayout.LayoutParams(kit.dp(48), kit.dp(48)));
        dayPicker.setVisibility(frame.hourly || type == PerformanceChartView.Type.BARS ? View.GONE : View.VISIBLE);
        TextView value = kit.text("", 20, kit.ink, true), detail = kit.text("", 12, kit.muted, false);
        detail.setLineSpacing(0, 1.15f);
        if (!compact) {
            panel.addView(headings);
            panel.addView(value);
            panel.addView(detail);
        }
        long selected = dates.getOrDefault(selectionKey, 0L);
        String symbol = coin == null ? "" : " " + host.symbol(coin);
        PerformanceChartView chart = new PerformanceChartView(activity, frame, type, kit.palette, selected,
                (point, bar) -> {
            if (point != null) stamp.setTag(point.at);
            if (bar != null) {
                stamp.setText(barTitle(bar));
                value.setText(signedMoney(bar.profit));
                value.setTextColor(bar.profit < 0 ? kit.negative : kit.positive);
                detail.setText(point == null ? "" : "На конец периода: " + pointFacts(point, frame, coin, symbol));
                return;
            }
            if (point == null) return;
            stamp.setText(point.live ? "Сейчас · " + historyTime(point.at) : axisTime(point.at, frame.hourly));
            Double profit = point.profit();
            switch (type) {
                case PROFIT:
                    value.setText(profit == null ? "Нет оценки" : signedMoney(profit));
                    value.setTextColor(profit == null ? kit.muted : profit < 0 ? kit.negative : kit.positive);
                    break;
                case RETURN:
                    value.setText(point.roi() == null ? "Нет оценки" : signedPercent(point.roi()));
                    value.setTextColor(point.roi() == null ? kit.muted : point.roi() < 0 ? kit.negative : kit.positive);
                    break;
                case PRICE:
                    value.setText(point.price == null ? "Нет цены" : unitPrice(point.price));
                    value.setTextColor(kit.ink);
                    break;
                default:
                    value.setText(point.value == null ? "Нет оценки" : money(point.value));
                    value.setTextColor(kit.ink);
            }
            detail.setText(pointFacts(point, frame, coin, symbol));
        });
        chart.setOnClickListener(view -> {
            if (stamp.getTag() != null) dates.put(selectionKey, (long) stamp.getTag());
        });
        LinearLayout.LayoutParams chartParams = new LinearLayout.LayoutParams(-1, kit.dp(220));
        chartParams.topMargin = kit.dp(6);
        panel.addView(chart, chartParams);
        chart.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) motion.finishChart(chart);
            return false;
        });
        if (!compact) kit.addText(panel, explanation(type), 11, kit.muted, false);
        String signature = selectionKey + "/" + type;
        boolean newContent = !signature.equals(displayedSignature);
        displayedSignature = signature;
        displayed = chart;
        displayedKey = selectionKey;
        String scope = selectionKey.substring(0, selectionKey.lastIndexOf('/'));
        if (newContent && motion.enabled()) {
            chart.animateIn(350);
            motion.showChart(panel, chart, null);
        } else if (outgoing == null) motion.showChart(panel, chart, null);
        else if (!selectionKey.equals(outgoingKey)) {
            boolean sameChart = outgoingKey.startsWith(scope + "/") && outgoingKey.lastIndexOf('/') == scope.length();
            motion.showChart(panel, chart, sameChart ? outgoing : null);
        }
    }

    /** The calendar: a day of [frame] around the one shown in [stamp]; the chart is drawn again at the picked day. */
    private void pickDay(TextView stamp, PerformanceSeries.Frame frame, String selectionKey) {
        if (stamp.getTag() == null) return;
        LocalDate date = Instant.ofEpochMilli((long) stamp.getTag()).atOffset(ZoneOffset.UTC).toLocalDate();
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

    static String barTitle(PerformanceSeries.Bar bar) {
        LocalDate d = bar.start;
        switch (bar.unit) {
            case "day": return "Прибыль за " + Portfolio.displayDate(d.toString());
            case "week": return "Прибыль за неделю с " + Portfolio.displayDate(d.toString());
            case "quarter":
                return I18n.t("Прибыль за " + ((d.getMonthValue() - 1) / 3 + 1) + " кв. " + d.getYear(),
                        "Profit for Q" + ((d.getMonthValue() - 1) / 3 + 1) + " " + d.getYear());
            default:
                return "Прибыль за " + d.getMonth().getDisplayName(TextStyle.FULL_STANDALONE, new Locale("ru")) + " "
                        + d.getYear();
        }
    }
}
