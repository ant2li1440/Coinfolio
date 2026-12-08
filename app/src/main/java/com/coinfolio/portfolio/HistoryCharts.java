package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.LinearLayout;

import androidx.lifecycle.LifecycleOwner;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.ui.history.ChartTypeRows;
import com.coinfolio.portfolio.ui.history.HistoryControlRows;
import com.coinfolio.portfolio.ui.history.HistoryControls;
import com.coinfolio.portfolio.ui.kit.OptionRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import kotlinx.coroutines.Job;

/**
 * The value history under the portfolio and each coin: the chart rebuilt off the main thread
 * ([PerformanceSeries]) from the past prices [HistoryDownloads] fills, and the period and
 * chart-type switches. The activity says when the ledger changed ([invalidate]) and which page
 * is on screen.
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
    }

    static final String[] HISTORY_HORIZONS = {"1d", "7d", "1m", "1y", "all"};
    static final String[] HISTORY_LABELS = {"24ч", "7д", "1м", "1г", "Всё"};
    /** Chart styles the user can choose; the choice is remembered separately for portfolio and coins. */
    static final PerformanceChartView.Type[] PORTFOLIO_CHARTS = {PerformanceChartView.Type.VALUE,
            PerformanceChartView.Type.PROFIT};
    static final PerformanceChartView.Type[] COIN_CHARTS = {PerformanceChartView.Type.PRICE,
            PerformanceChartView.Type.VALUE, PerformanceChartView.Type.PROFIT};

    private static final class PreparedChart {
        final String key;
        final Map<String, PerformanceSeries.Frame> frames;

        PreparedChart(String key, Map<String, PerformanceSeries.Frame> frames) {
            this.key = key;
            this.frames = frames;
        }
    }

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;
    /** Chart calculations run one at a time; cancelling interrupts the thread. */
    private final SerialWork reconstructionWork;
    private final HistoryDownloads downloads;

    // The emulator tests read and set the fields below by name.
    private String historicalHorizon = PerformanceSeries.H_ALL;
    /** Profit chart in percent of the money put in instead of dollars. */
    private boolean profitPercent;
    /** Home shows a compact chart: periods and the line, no chart-type chips or detail text. */
    private boolean compactChart;
    private PerformanceChartView.Type portfolioChart = PerformanceChartView.Type.VALUE;
    private PerformanceChartView.Type coinChart = PerformanceChartView.Type.PRICE;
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

    /** The chart types and profit units chosen on this device. */
    void loadPreferences() {
        SharedPreferences prefs = host.preferences();
        profitPercent = prefs.getBoolean("profitPercent", false);
        portfolioChart = savedChart(prefs, "chartPortfolio", PORTFOLIO_CHARTS, PerformanceChartView.Type.VALUE);
        coinChart = savedChart(prefs, "chartCoin", COIN_CHARTS, PerformanceChartView.Type.PRICE);
    }

    private static PerformanceChartView.Type savedChart(SharedPreferences prefs, String key,
                                                        PerformanceChartView.Type[] allowed,
                                                        PerformanceChartView.Type fallback) {
        String saved = prefs.getString(key, fallback.name());
        for (PerformanceChartView.Type type : allowed) if (type.name().equals(saved)) return type;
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

    /** Past prices for the ledger's coins, once an hour and again when the network returns. */
    void requestAutomatic() {
        long now = chartClock.getAsLong();
        downloads.request(now, historicalRevision + "/" + now / 3_600_000L, "1d".equals(historicalHorizon));
    }

    private PreparedChart prepare(String scope, String coin) {
        long now = chartClock.getAsLong();
        String key = scope + "/" + historicalRevision + "/" + downloads.revision() + "/" + now / 3_600_000 + "/"
                + host.quoteTime();
        PreparedChart previous = readyCharts.get(scope);
        if (previous != null && previous.key.equals(key) || key.equals(pendingChart)) return previous;
        Background.cancel(chartCalculation);
        pendingChart = key;
        List<Portfolio.Purchase> buys = new ArrayList<>(host.purchases());
        List<Portfolio.BalanceOperation> operations = new ArrayList<>(host.operations());
        Map<String, Map<String, Double>> daily = downloads.daily();
        Map<String, Map<Long, Double>> hourly = downloads.hourly();
        Map<String, Double> live = new HashMap<>(host.quotes());
        long at = host.quoteTime();
        // Every change that makes this chart stale cancels the calculation: another ledger or account
        // (invalidate, resetAccount), another chart (here), a page without it (afterRender), the screen (destroy).
        // A cancelled calculation never answers, so its answer needs no checks.
        chartCalculation = reconstructionWork.submit(owner(), () -> {
            Map<String, PerformanceSeries.Frame> frames = new HashMap<>();
            try {
                PerformanceSeries series = PerformanceSeries.build(buys, operations, daily, hourly, live, at, now,
                        coin);
                for (String horizon : HISTORY_HORIZONS) frames.put(horizon, series.frame(horizon));
            } catch (RuntimeException invalid) {
                android.util.Log.w("AuroraHistory", "Could not prepare chart", invalid);
                frames.clear();
            }
            return frames;
        }, frames -> {
            pendingChart = null;
            readyCharts.put(scope, new PreparedChart(key, frames));
            if (scope.equals(scopeInView)) host.requestRender();
        });
        return previous;
    }

    /** The history panel: periods, chart types, the chart of [coin] (null for the portfolio) and its status. */
    void addChart(LinearLayout panel, String coin) {
        addControls(panel, coin);
        if (host.amountsHidden()) {
            kit.addNote(panel, "История скрыта", 13, kit.muted);
            return;
        }
        if (!host.ledgerReady()) {
            kit.addNote(panel, "Загружаем портфель…", 13, kit.muted);
            return;
        }
        String scope = coin == null ? "portfolio" : "asset/" + coin;
        scopeInView = scope;
        if (!host.purchases().isEmpty() || !host.operations().isEmpty()) requestAutomatic();
        PreparedChart ready = prepare(scope, coin);
        if (ready == null) {
            kit.addNote(panel, "Подготавливаем историю…", 12, kit.muted);
            return;
        }
        PerformanceSeries.Frame frame = ready.frames.get(historicalHorizon);
        if (frame == null) {
            kit.addNote(panel, "Не удалось рассчитать историю", 13, kit.negative);
            return;
        }
        PerformanceChartView.Type type = compactChart ? PerformanceChartView.Type.VALUE
                : coin == null ? portfolioChart : coinChart;
        if (type == PerformanceChartView.Type.PROFIT && profitPercent && !compactChart)
            type = PerformanceChartView.Type.RETURN;
        if (frame.firstValued() != null)
            host.chart().render(panel, frame, coin, scope + "/" + historicalHorizon, type, compactChart);
        if (!compactChart) downloads.showStatus(panel, frame, frame.hourly);
    }

    /** The periods and, unless the chart is compact, the chart types: one view (HistoryControls). */
    private void addControls(LinearLayout panel, String coin) {
        int selected = Math.max(0, Arrays.asList(HISTORY_HORIZONS).indexOf(historicalHorizon));
        OptionRow periods = new OptionRow(Arrays.asList(HISTORY_LABELS), selected, "Период: ");
        HistoryControlRows rows = new HistoryControlRows(periods, index -> {
            historicalHorizon = HISTORY_HORIZONS[index];
            host.render();
        }, compactChart ? null : chartTypes(coin));
        View controls = HistoryControls.view(activity, rows, kit.optionColors(), kit.motion());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = kit.dp(8);
        panel.addView(controls, lp);
    }

    /** The chart types of the portfolio's or a coin's chart, and the profit units while profit is shown. */
    private ChartTypeRows chartTypes(String coin) {
        PerformanceChartView.Type[] types = coin == null ? PORTFOLIO_CHARTS : COIN_CHARTS;
        PerformanceChartView.Type current = coin == null ? portfolioChart : coinChart;
        String[] labels = new String[types.length];
        int selected = 0;
        for (int i = 0; i < types.length; i++) {
            labels[i] = ChartPanel.title(types[i]);
            if (types[i] == current) selected = i;
        }
        OptionRow charts = new OptionRow(Arrays.asList(labels), selected, "График: ");
        OptionRow units = current != PerformanceChartView.Type.PROFIT ? null
                : new OptionRow(Arrays.asList("$", "%"), profitPercent ? 1 : 0, "Единицы прибыли: ");
        return new ChartTypeRows(charts, units, index -> {
            PerformanceChartView.Type type = types[index];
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
