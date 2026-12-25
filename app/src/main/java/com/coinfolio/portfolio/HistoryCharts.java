package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.SharedPreferences;

import androidx.lifecycle.LifecycleOwner;

import com.coinfolio.portfolio.domain.Benchmark;
import com.coinfolio.portfolio.domain.Benchmarks;
import com.coinfolio.portfolio.domain.DisplayLedger;
import com.coinfolio.portfolio.domain.DisplaySeries;
import com.coinfolio.portfolio.domain.MonthProfit;
import com.coinfolio.portfolio.domain.MonthlyProfit;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.ui.history.ChartTypeRows;
import com.coinfolio.portfolio.ui.history.HistoryControlRows;
import com.coinfolio.portfolio.ui.kit.OptionRow;
import com.coinfolio.portfolio.ui.kit.PinchZoom;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import kotlinx.coroutines.Job;

/**
 * The value history under the portfolio and each coin: the chart rebuilt off the main thread
 * ([PerformanceSeries]) from the past prices [HistoryDownloads] fills, counted in the display
 * currency at the rate of each day ([DisplaySeries]), and the period and chart-type switches.
 * The activity says when the ledger changed ([invalidate]) and which page is on screen.
 */
final class HistoryCharts {
    /** What the charts need from the activity. */
    interface Host {
        boolean foreground();
        boolean amountsHidden();
        boolean ledgerReady();
        /** True while the account that started a download or calculation is still the signed-in one. */
        BooleanSupplier session();
        /** The account's local backups; null without an account. */
        LocalBackups backups();
        String uid();
        List<Portfolio.Purchase> purchases();
        List<Portfolio.BalanceOperation> operations();
        Map<String, Double> quotes();
        /** When [quotes] were fetched; 0 before any. */
        long quoteTime();
        String symbols(List<String> ids);
        ChartPanel chart();
        SharedPreferences preferences();
        void render();
        /** A redraw that merges with others arriving in the same moment. */
        void requestRender();
        void toast(String message);
        /** The display currency, for the chart counted at the rate of each day; dollars when not given. */
        default DisplayLedger.Display display() {
            return new DisplayLedger.Display("USD", 1.0, LocalDate.now(), day -> null);
        }
        /** Changes each time other rates of past days of the display currency come. */
        default int dayRatesRevision() {
            return 0;
        }
        /**
         * What the exchanges counted in the open portfolio priced one [coin] at when they were last read; null, as
         * by default, when none holds it with a price.
         */
        default Held held(String coin) {
            return null;
        }
    }

    /** A price in USD an exchange gave [at] a moment: what a coin without records is worth now. */
    static final class Held {
        final double price;
        final long at;

        Held(double price, long at) {
            this.price = price;
            this.at = at;
        }
    }

    static final String[] HISTORY_HORIZONS = {"1d", "7d", "1m", "3m", "1y", "3y", "all"};
    private static final int[] HISTORY_LABELS = {R.string.period_24h, R.string.period_7d, R.string.period_1m,
        R.string.period_3m, R.string.period_1y, R.string.period_3y, R.string.period_all};
    /** Chart styles the user can choose; the choice is remembered separately for portfolio and coins. */
    static final ChartType[] PORTFOLIO_CHARTS = {ChartType.VALUE,
            ChartType.PROFIT};
    static final ChartType[] COIN_CHARTS = {ChartType.PRICE,
            ChartType.VALUE, ChartType.PROFIT};

    /** The key a chart stretched to none of the periods is named by, where a period's chart has the period's. */
    private static final String STRETCHED = "zoom";

    private static final class PreparedChart {
        final String key;
        final Map<String, PerformanceSeries.Frame> frames;
        /** The history the frames are cut from, for the days between the periods; null when it failed. */
        final PerformanceSeries series;
        /** How many days each period counted in days is, the shortest first: what ChartZoom stretches between. */
        final Map<String, Integer> spans = new LinkedHashMap<>();
        /** The portfolio's chart alone: what the coins it is compared with would have come to (Benchmarks). */
        final List<Benchmark> benchmarks;
        /** The portfolio's chart alone: what each month of its whole history added to the result (MonthlyProfit). */
        final List<MonthProfit> months;

        PreparedChart(String key, Calculated chart) {
            this.key = key;
            this.frames = chart.frames;
            this.series = chart.series;
            this.benchmarks = chart.benchmarks;
            this.months = chart.months;
            if (series == null) return;
            for (String horizon : HISTORY_HORIZONS) {
                PerformanceSeries.Frame frame = frames.get(horizon);
                if (PerformanceSeries.H_ALL.equals(horizon)) spans.put(horizon, series.span());
                else if (frame != null && !frame.hourly) spans.put(horizon, frame.days());
            }
        }
    }

    /**
     * What the calculation of a chart answers: the history and its frame of each period, and for the portfolio what
     * the coins it is compared with would have come to.
     */
    private static final class Calculated {
        final Map<String, PerformanceSeries.Frame> frames = new HashMap<>();
        PerformanceSeries series;
        List<Benchmark> benchmarks = Collections.emptyList();
        List<MonthProfit> months = Collections.emptyList();
    }

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;
    /** Chart calculations run one at a time; cancelling interrupts the thread. */
    private final SerialWork reconstructionWork;
    private final HistoryDownloads downloads;

    // The emulator tests read and set the fields below by name.
    private String historicalHorizon = PerformanceSeries.H_ALL;
    /** The days shown, while two fingers have stretched the chart to none of the periods; else 0. */
    private int historicalWindow;
    /** How many days before today those days end, where the fingers have left the past on the chart; else 0. */
    private int historicalBack;
    private final ChartZoom zoom = new ChartZoom();
    /** Two fingers over the chart on screen (PinchZoom): they stretch it, and lift. */
    private final PinchZoom.Stretch stretch = new PinchZoom.Stretch() {
        @Override public boolean stretch(float apart, float from, float at) {
            return zoom(apart, from, at);
        }

        @Override public void rest() {
            zoom.rest();
        }
    };
    /** The panel with the chart on screen and the coin it is of (null: the portfolio's); null without a chart. */
    private HistoryPanel panelInView;
    private String coinInView;
    /** The coin without records whose chart is on the screen drawn last; null without such a chart. */
    private String watchInView;
    /** Profit chart in percent of the money put in instead of dollars. */
    private boolean profitPercent;
    private ChartType portfolioChart = ChartType.VALUE;
    private ChartType coinChart = ChartType.PRICE;
    private long historicalRevision;
    private String scopeInView;
    private Job chartCalculation;
    private String pendingChart;
    private LongSupplier chartClock = System::currentTimeMillis;
    private final Map<String, PreparedChart> readyCharts = new LinkedHashMap<String, PreparedChart>(6, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, PreparedChart> eldest) {
            return size() > 5;
        }
    };

    HistoryCharts(Activity activity, ViewKit kit, Host host) {
        this(activity, kit, host, SerialWork.cpu());
    }

    /** Tests hand in [reconstructionWork] on a dispatcher they hold, so the calculation answers when they say. */
    HistoryCharts(Activity activity, ViewKit kit, Host host, SerialWork reconstructionWork) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
        this.reconstructionWork = reconstructionWork;
        downloads = new HistoryDownloads(activity, kit, host, () -> scopeInView != null, () -> chartClock.getAsLong());
    }

    /** The past-price downloads; the emulator tests reach their fields through it. */
    HistoryDownloads downloads() {
        return downloads;
    }

    private LifecycleOwner owner() {
        return (LifecycleOwner) activity;
    }

    String horizon() {
        return historicalHorizon;
    }

    void setHorizon(String horizon) {
        if (PerformanceSeries.supported(horizon)) historicalHorizon = horizon;
    }

    /** The days shown while the chart is stretched to none of the periods; 0 while a period is shown. */
    int window() {
        return historicalWindow;
    }

    void setWindow(int days) {
        historicalWindow = Math.max(0, days);
    }

    /** How many days before today the days of a stretched chart end; 0 when they end today. */
    int back() {
        return historicalBack;
    }

    void setBack(int days) {
        historicalBack = Math.max(0, days);
    }

    /** The 24 hours are shown: the chart of each hour's prices. */
    private boolean hourly() {
        return historicalWindow == 0 && PerformanceSeries.H_DAY.equals(historicalHorizon);
    }

    /** What names the chart shown, after its scope: its period, or that it is stretched to none. */
    private String period() {
        return historicalWindow > 0 ? STRETCHED : historicalHorizon;
    }

    /** The chart types and profit units chosen on this device. */
    void loadPreferences() {
        SharedPreferences prefs = host.preferences();
        profitPercent = prefs.getBoolean("profitPercent", false);
        portfolioChart = savedChart(prefs, "chartPortfolio", PORTFOLIO_CHARTS, ChartType.VALUE);
        coinChart = savedChart(prefs, "chartCoin", COIN_CHARTS, ChartType.PRICE);
    }

    private static ChartType savedChart(SharedPreferences prefs, String key,
                                                        ChartType[] allowed,
                                                        ChartType fallback) {
        String saved = prefs.getString(key, fallback.name());
        for (ChartType type : allowed) if (type.name().equals(saved)) return type;
        return fallback;
    }

    /** The clock the charts use; the emulator tests fix it. */
    long now() {
        return chartClock.getAsLong();
    }

    /** A chart is on the screen drawn last. */
    boolean inView() {
        return scopeInView != null;
    }

    /** A new screen is being drawn: no chart is on it yet. */
    void beforeRender() {
        scopeInView = null;
        panelInView = null;
        watchInView = null;
        downloads.forgetProgressLabel();
    }

    /** After drawing: a screen without a chart stops the download and the calculation. */
    void afterRender() {
        if (scopeInView == null) {
            cancelDownload();
            Background.cancel(chartCalculation);
            pendingChart = null;
        }
    }

    /** The coin's price at [at] from the downloaded history; null when unknown. */
    Double priceAt(String coin, long at) {
        return PerformanceSeries.priceAt(downloads.daily(), downloads.hourly(), coin, at);
    }

    /** The prepared all-time portfolio frame; null until it is calculated. */
    PerformanceSeries.Frame portfolioAllTime() {
        PreparedChart chart = readyCharts.get("portfolio");
        return chart == null ? null : chart.frames.get(PerformanceSeries.H_ALL);
    }

    /**
     * What the portfolio's money would have come to in Bitcoin alone and in Ethereum alone (Benchmarks), counted
     * with the portfolio's chart; none until it is calculated, and a coin without prices for the days is left out.
     */
    List<Benchmark> benchmarks() {
        PreparedChart chart = readyCharts.get("portfolio");
        return chart == null ? Collections.emptyList() : chart.benchmarks;
    }

    /**
     * What each calendar month added to the portfolio's result (MonthlyProfit), counted with the portfolio's chart
     * and summing to its last point's result; none until it is calculated.
     */
    List<MonthProfit> months() {
        PreparedChart chart = readyCharts.get("portfolio");
        return chart == null ? Collections.emptyList() : chart.months;
    }

    /** Another account or portfolio: nothing downloaded for the previous one is shown. */
    void resetAccount() {
        cancelDownload();
        invalidate();
        downloads.reset();
        host.chart().clearDates();
    }

    /** «Обновить цены и историю»: downloads again unless the API limit is still in force. */
    void retry() {
        if (downloads.retry()) {
            requestAutomatic();
            host.render();
        }
    }

    /** The activity is going away. */
    void destroy() {
        downloads.destroy();
        Background.cancel(chartCalculation);
    }

    /** The ledger changed: charts are calculated anew and the download restarts. */
    void invalidate() {
        historicalRevision++;
        Background.cancel(chartCalculation);
        pendingChart = null;
        readyCharts.clear();
        cancelDownload();
    }

    void cancelDownload() {
        downloads.cancel();
    }

    /**
     * Past prices for the ledger's coins, and for the coin without records whose chart is on screen ([watchInView]),
     * once an hour and again when the network returns.
     */
    void requestAutomatic() {
        long now = chartClock.getAsLong();
        String key = historicalRevision + "/" + now / 3_600_000L + (watchInView == null ? "" : "/" + watchInView);
        downloads.request(now, key, hourly(), watchInView);
    }

    /**
     * [coin] is watched, not recorded: the portfolio has no purchase and no operation of it (an exchange holds it
     * alone), so its history is its prices (WatchSeries) and its chart the price's.
     */
    private boolean watched(String coin) {
        if (coin == null) return false;
        for (Portfolio.Purchase p : host.purchases()) if (coin.equals(p.coin)) return false;
        for (Portfolio.BalanceOperation o : host.operations()) if (coin.equals(o.coin)) return false;
        return true;
    }

    /**
     * What the records' money would have come to in the coins the portfolio is compared with (Benchmarks.of, whose
     * inputs these are); none when it cannot be counted, which leaves the chart as it is.
     */
    private static List<Benchmark> compared(List<Portfolio.Purchase> buys, List<Portfolio.BalanceOperation> operations,
            Map<String, Map<String, Double>> daily, Map<String, Map<Long, Double>> hourly, Map<String, Double> live,
            long quoteTime, long now, DisplayLedger.Display display) {
        try {
            return Benchmarks.of(buys, operations, daily, hourly, live, quoteTime, now, display);
        } catch (RuntimeException invalid) {
            android.util.Log.w("AuroraHistory", "Could not compare the portfolio", invalid);
            return Collections.emptyList();
        }
    }

    private PreparedChart prepare(String scope, String coin) {
        long now = chartClock.getAsLong();
        DisplayLedger.Display display = host.display();
        boolean watch = watched(coin);
        // A coin without records that the portfolio has no quote of is worth now what its exchanges say.
        Held held = watch && host.quotes().get(coin) == null ? host.held(coin) : null;
        String key = scope + "/" + historicalRevision + "/" + downloads.revision() + "/" + now / 3_600_000 + "/"
                + host.quoteTime() + "/" + display.code + "/" + display.now + "/" + host.dayRatesRevision()
                + (held == null ? "" : "/" + held.price + "@" + held.at);
        PreparedChart previous = readyCharts.get(scope);
        if (previous != null && previous.key.equals(key) || key.equals(pendingChart)) return previous;
        Background.cancel(chartCalculation);
        pendingChart = key;
        List<Portfolio.Purchase> buys = new ArrayList<>(host.purchases());
        List<Portfolio.BalanceOperation> operations = new ArrayList<>(host.operations());
        Map<String, Map<String, Double>> daily = downloads.daily();
        Map<String, Map<Long, Double>> hourly = downloads.hourly();
        Map<String, Double> live = new HashMap<>(host.quotes());
        if (held != null) live.put(coin, held.price);
        long at = held == null ? host.quoteTime() : held.at;
        // Every change that makes this chart stale cancels the calculation: another ledger or account
        // (invalidate, resetAccount), another chart or display currency or rates (here), a page without it
        // (afterRender), the screen (destroy).
        // A cancelled calculation never answers, so its answer needs no checks.
        chartCalculation = reconstructionWork.submit(owner(), () -> {
            Calculated chart = new Calculated();
            try {
                PerformanceSeries series = watch
                        ? DisplaySeries.watch(daily, hourly, live, at, now, coin, display)
                        : DisplaySeries.build(buys, operations, daily, hourly, live, at, now, coin, display);
                for (String horizon : HISTORY_HORIZONS) chart.frames.put(horizon, series.frame(horizon));
                chart.series = series;
                if (coin == null) {
                    chart.benchmarks = compared(buys, operations, daily, hourly, live, at, now, display);
                    chart.months = MonthlyProfit.of(chart.frames.get(PerformanceSeries.H_ALL));
                }
            } catch (RuntimeException invalid) {
                android.util.Log.w("AuroraHistory", "Could not prepare chart", invalid);
                chart.frames.clear();
            }
            return chart;
        }, chart -> {
            pendingChart = null;
            readyCharts.put(scope, new PreparedChart(key, chart));
            if (scope.equals(scopeInView)) host.requestRender();
        });
        return previous;
    }

    /**
     * The history panel (HistoryPanel), filled for a page to place it as a part: under the page's [title] (null
     * for none) the periods and chart types, the chart of [coin] (null for the portfolio) and its status, or a note in
     * place of the chart; at its end the page's own lines [after] the chart's. Filled before it is placed: it shows
     * what it holds when it is first drawn.
     */
    HistoryPanel panel(String coin, String title, List<HistoryStatus> after) {
        HistoryPanel panel = new HistoryPanel(controls(coin), kit.optionColors(), kit.motion());
        if (title != null) panel.title(title, kit.tone(kit.ink));
        fill(panel, coin);
        panel.getAfter().addAll(after);
        return panel;
    }

    /** The history panel without a title, in a card (HistoryPage): as [panel] fills it, drawn on ViewKit's card. */
    HistoryPanel card(String coin, List<HistoryStatus> after) {
        HistoryPanel panel = panel(coin, null, after);
        panel.card(kit.cardSurface());
        return panel;
    }

    private void fill(HistoryPanel panel, String coin) {
        int muted = kit.tone(kit.muted);
        if (host.amountsHidden()) {
            panel.note(Texts.get(activity, R.string.history_hidden), 13, muted);
            return;
        }
        if (!host.ledgerReady()) {
            panel.note(Texts.get(activity, R.string.loading_portfolio), 13, muted);
            return;
        }
        String scope = coin == null ? "portfolio" : "asset/" + coin;
        scopeInView = scope;
        watchInView = watched(coin) ? coin : null;
        if (!host.purchases().isEmpty() || !host.operations().isEmpty() || watchInView != null) requestAutomatic();
        PreparedChart ready = prepare(scope, coin);
        if (ready == null) {
            panel.note(Texts.get(activity, R.string.preparing_history), 12, muted);
            return;
        }
        PerformanceSeries.Frame frame = frame(ready);
        if (frame == null) {
            panel.note(Texts.get(activity, R.string.history_failed), 13, kit.tone(kit.negative));
            return;
        }
        panelInView = panel;
        coinInView = coin;
        panel.chart(block(frame, coin, false), downloads.status(frame, frame.hourly));
    }

    /** The frame shown of [ready]: the period's, or the days the chart is stretched to. */
    private PerformanceSeries.Frame frame(PreparedChart ready) {
        if (historicalWindow > 0 && ready.series != null) {
            return ready.series.frame(historicalWindow, historicalBack);
        }
        return ready.frames.get(historicalHorizon);
    }

    /**
     * The chart of [frame] for the panel in view, of [coin] or the portfolio; null when the frame has no value to
     * show. [stretched]: it takes the place of the chart on screen as two fingers stretch it.
     */
    private ChartBlock block(PerformanceSeries.Frame frame, String coin, boolean stretched) {
        if (frame.firstShown() == null) return null;
        ChartType type = coin == null ? portfolioChart : frame.prices ? ChartType.PRICE : coinChart;
        if (type == ChartType.PROFIT && profitPercent) type = ChartType.RETURN;
        return host.chart().render(frame, coin, scopeInView + "/" + period(), type, stretch, stretched);
    }

    /**
     * Two fingers over the chart on screen are [apart] times farther apart than a moment ago (below 1: closer),
     * and their middle has gone [from] this far along it to [at] this far (0 at its first day, 1 at its last): it
     * shows fewer days (more) around the day under the fingers, from the whole history down to 7 days and, past the
     * last 7, the 24 hours, and slides with the fingers, as ChartZoom counts it. The chart is drawn again in its
     * place, with the periods over it and the lines under it, the page around it as it is; between the days and the
     * 24 hours the page is drawn again, as a chosen period draws it. True when a period offered was reached or
     * passed.
     */
    boolean zoom(float apart, float from, float at) {
        PreparedChart ready = scopeInView == null ? null : readyCharts.get(scopeInView);
        if (ready == null || ready.series == null) return false;
        ChartZoom.Over over = new ChartZoom.Over(historicalHorizon, historicalWindow, historicalBack);
        ChartZoom.Shown to = zoom.pinch(apart, from, at, over, ready.spans);
        if (to == null) return false;
        boolean hours = hourly();
        String before = period();
        if (to.getPeriod() != null) historicalHorizon = to.getPeriod();
        historicalWindow = to.getDays();
        historicalBack = to.getBack();
        PerformanceSeries.Frame frame = frame(ready);
        if (hours != hourly() || panelInView == null || frame == null) {
            host.render();
            return to.getTick();
        }
        // The date chosen stays the one chosen while the chart stretches under it.
        if (!before.equals(period())) {
            host.chart().carry(scopeInView + "/" + before, scopeInView + "/" + period());
        }
        panelInView.setControls(controls(coinInView));
        panelInView.chart(block(frame, coinInView, true), downloads.status(frame, frame.hourly));
        return to.getTick();
    }

    /**
     * The periods and the chart types at the head of the panel; no period is the chosen one of a stretched chart. A
     * coin without records has the one chart, of its price, so no types to choose from.
     */
    private HistoryControlRows controls(String coin) {
        List<String> horizons = Arrays.asList(HISTORY_HORIZONS);
        int selected = Math.max(0, horizons.indexOf(historicalHorizon));
        // A stretched chart is none of the periods, unless its days are all that this history has.
        if (historicalWindow > 0) selected = whole(coin) ? horizons.indexOf(PerformanceSeries.H_ALL) : -1;
        List<String> labels = new ArrayList<>();
        for (int label : HISTORY_LABELS) labels.add(Texts.get(activity, label));
        OptionRow periods = new OptionRow(labels, selected, Texts.get(activity, R.string.period_said));
        return new HistoryControlRows(periods, index -> {
            historicalHorizon = HISTORY_HORIZONS[index];
            historicalWindow = 0;
            historicalBack = 0;
            host.render();
        }, watched(coin) ? null : chartTypes(coin));
    }

    /**
     * The days the chart is stretched to are all the history of [coin] (null: the portfolio's) has, or more: a
     * chart stretched over a longer history, then shown for a shorter one.
     */
    private boolean whole(String coin) {
        PreparedChart ready = readyCharts.get(coin == null ? "portfolio" : "asset/" + coin);
        return ready != null && ready.series != null && historicalWindow >= ready.series.span();
    }

    /** The chart types of the portfolio's or a coin's chart, and the profit units while profit is shown. */
    private ChartTypeRows chartTypes(String coin) {
        ChartType[] types = coin == null ? PORTFOLIO_CHARTS : COIN_CHARTS;
        ChartType current = coin == null ? portfolioChart : coinChart;
        String[] labels = new String[types.length];
        int selected = 0;
        for (int i = 0; i < types.length; i++) {
            labels[i] = ChartPanel.title(activity, types[i]);
            if (types[i] == current) selected = i;
        }
        OptionRow charts = new OptionRow(Arrays.asList(labels), selected, Texts.get(activity, R.string.chart_said));
        OptionRow units = current != ChartType.PROFIT ? null : new OptionRow(Arrays.asList(Formats.sign(), "%"),
                profitPercent ? 1 : 0, Texts.get(activity, R.string.profit_units_said));
        return new ChartTypeRows(charts, units, index -> {
            ChartType type = types[index];
            if (coin == null) {
                portfolioChart = type;
                host.preferences().edit().putString("chartPortfolio", type.name()).apply();
            } else {
                coinChart = type;
                host.preferences().edit().putString("chartCoin", type.name()).apply();
            }
            host.render();
        }, index -> {
            profitPercent = index == 1;
            host.preferences().edit().putBoolean("profitPercent", profitPercent).apply();
            host.render();
        });
    }
}
