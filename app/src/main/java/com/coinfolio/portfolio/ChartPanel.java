package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.Context;

import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.ui.kit.PinchZoom;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
        /** Whether percents are hidden with the amounts, or left (AmountPrivacy.percentsHidden). */
        default boolean percentsHidden() {
            return amountsHidden();
        }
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

    static String title(Context context, ChartType type) {
        switch (type) {
            case PROFIT: return Texts.get(context, R.string.profit);
            case RETURN: return Texts.get(context, R.string.return_figure);
            case PRICE: return Texts.get(context, R.string.price);
            default: return Texts.get(context, R.string.value);
        }
    }

    static String explanation(Context context, ChartType type) {
        switch (type) {
            case PROFIT: return Texts.get(context, R.string.profit_chart_about);
            case RETURN: return Texts.get(context, R.string.return_chart_about);
            case PRICE: return Texts.get(context, R.string.price_chart_about);
            default: return Texts.get(context, R.string.value_chart_about);
        }
    }

    private String text(int id) {
        return Texts.get(activity, id);
    }

    /** A moment in UTC with minutes: «Сейчас · …» and the history retry time. */
    static String historyTime(Context context, long at) {
        return Texts.date(context, R.string.date_utc_time, at, ZoneOffset.UTC);
    }

    /** The day (or, on an hourly chart, the hour) in UTC that a point of the chart stands for. */
    static String axisTime(Context context, long at, boolean hourly) {
        return Texts.date(context, hourly ? R.string.date_day_time : R.string.date_day, at, ZoneOffset.UTC);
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
        return host.percentsHidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedPercent(value);
    }

    private String quantity(double n) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.quantity(n);
    }

    private String unitPrice(Double quote) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.unitPrice(quote);
    }

    /** [frame] as a [type] chart (as the other render), which two fingers do not stretch. */
    ChartBlock render(PerformanceSeries.Frame frame, String coin, String selectionKey, ChartType type) {
        return render(frame, coin, selectionKey, type, null, false);
    }

    /** The date chosen on the chart named [from] is the one chosen on the chart named [to]: its latest, if none. */
    void carry(String from, String to) {
        Long chosen = dates.get(from);
        if (chosen == null) dates.remove(to);
        else dates.put(to, chosen);
    }

    /**
     * [frame] as a [type] chart, with the readout above it and the explanation under it (ChartBlock), for the history
     * panel to draw. [selectionKey] names the chart (scope and period) for its chosen date. Two fingers spread or
     * pinched over it [stretch] it. [stretched]: it is the chart on screen, stretched by them, so it takes the
     * other's place as it is, with no motion.
     */
    ChartBlock render(PerformanceSeries.Frame frame, String coin, String selectionKey, ChartType type,
                      PinchZoom.Stretch stretch, boolean stretched) {
        ChartReadout readout = new ChartReadout(kit.muted, kit.ink);
        long selected = dates.getOrDefault(selectionKey, 0L);
        String symbol = coin == null ? "" : " " + host.symbol(coin);
        ChartState chart = new ChartState(activity, frame, type, kit.palette, selected, point -> {
            readout.setAt(point.at);
            String stamp = point.live ? Texts.get(activity, R.string.now_at, historyTime(activity, point.at))
                    : axisTime(activity, point.at, frame.hourly);
            Double profit = point.profit();
            String value;
            int color;
            switch (type) {
                case PROFIT:
                    value = profit == null ? text(R.string.no_valuation) : signedMoney(profit);
                    color = profit == null ? kit.muted : profit < 0 ? kit.negative : kit.positive;
                    break;
                case RETURN:
                    value = point.roi() == null ? text(R.string.no_valuation) : signedPercent(point.roi());
                    color = point.roi() == null ? kit.muted : point.roi() < 0 ? kit.negative : kit.positive;
                    break;
                case PRICE:
                    value = point.price == null ? text(R.string.no_price_yet) : unitPrice(point.price);
                    color = kit.ink;
                    break;
                default:
                    value = point.value == null ? text(R.string.no_valuation) : money(point.value);
                    color = kit.ink;
            }
            readout.show(stamp, value, color,
                    frame.prices ? priceFacts(point, frame) : pointFacts(point, frame, coin, symbol));
        });
        // The chart has told the readout its first date: on the page from now on, the readout shows it from its
        // first frame, as tall as it stays (a page drawn again keeps its scroll before that frame).
        ReadoutCalendar calendar = frame.hourly ? null
                : new ReadoutCalendar(kit.iconLook("calendar"), text(R.string.choose_date), kit.motion(),
                        () -> pickDay(readout, frame, selectionKey));
        String about = frame.prices ? text(R.string.prices_chart_about) : explanation(activity, type);
        ChartBlock block = new ChartBlock(chart, readout, calendar, about, kit.tone(kit.muted),
                () -> motion.finishChart(chart), () -> {
            if (readout.getAt() != null) dates.put(selectionKey, readout.getAt());
        }, stretch);
        String signature = selectionKey + "/" + type;
        boolean newContent = !signature.equals(displayedSignature);
        displayedSignature = signature;
        shown = true;
        // A new chart fades in and is drawn in; the same chart, back after a screen without it, only fades in;
        // the same chart drawn again, or stretched under the fingers, stays as it is.
        if (stretched) return block;
        if (newContent && motion.enabled()) {
            chart.animateIn(350);
            motion.showChart(chart, block::chartSeen);
        } else if (!shownBefore) motion.showChart(chart, block::chartSeen);
        return block;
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

    /**
     * The facts of a point of prices alone (a coin the portfolio has no records of): how the price has changed since
     * the first of [frame], and that it is a carried one; or that the point has no price. Nothing of a value, a
     * profit or a balance: there is none.
     */
    private String priceFacts(PerformanceSeries.Point point, PerformanceSeries.Frame frame) {
        Double change = frame.priceChange(point);
        if (change == null) return text(R.string.facts_no_price);
        String facts = Texts.get(activity, R.string.facts_price_change, signedPercent(change));
        return point.estimated.isEmpty() ? facts : facts + text(R.string.facts_price_carried);
    }

    private String pointFacts(PerformanceSeries.Point point, PerformanceSeries.Frame frame, String coin,
                              String symbol) {
        StringBuilder facts = new StringBuilder();
        facts.append(Texts.get(activity, R.string.facts_value_invested,
                point.value == null ? "—" : money(point.value), point.valued() ? money(point.invested) : "—"));
        facts.append(Texts.get(activity, R.string.facts_profit, signedMoney(point.profit()),
                signedPercent(point.roi())));
        Double twr = frame.twr(point);
        if (twr != null) facts.append(Texts.get(activity, R.string.facts_period_return, signedPercent(twr)));
        if (coin != null) {
            facts.append(Texts.get(activity, R.string.facts_balance_price,
                    point.quantity == null ? "—" : quantity(point.quantity) + symbol, unitPrice(point.price)));
            facts.append(Texts.get(activity, R.string.facts_average_break_even, unitPrice(point.average),
                    unitPrice(point.breakEven())));
        }
        if (!point.estimated.isEmpty())
            facts.append(Texts.get(activity, R.string.facts_estimated, shortSymbols(point.estimated)));
        if (!point.excluded.isEmpty())
            facts.append(Texts.get(activity, R.string.facts_excluded, shortSymbols(point.excluded)));
        return facts.toString();
    }

    /** At most five tickers, then "и ещё N". */
    private String shortSymbols(List<String> ids) {
        if (ids.size() <= 5) return host.symbols(ids);
        return Texts.get(activity, R.string.and_more, host.symbols(ids.subList(0, 5)), ids.size() - 5);
    }
}
