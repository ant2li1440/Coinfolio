package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.SharedPreferences;

import androidx.lifecycle.LifecycleOwner;

import com.coinfolio.portfolio.domain.DisplayLedger;
import com.coinfolio.portfolio.domain.DisplaySeries;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.ui.history.ChartTypeRows;
import com.coinfolio.portfolio.ui.history.HistoryControlRows;
import com.coinfolio.portfolio.ui.kit.OptionRow;

import java.time.LocalDate;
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
    }

    static final String[] HISTORY_HORIZONS = {"1d", "7d", "1m", "3m", "1y", "3y", "all"};
    private static final int[] HISTORY_LABELS = {R.string.period_24h, R.string.period_7d, R.string.period_1m,
        R.string.period_3m, R.string.period_1y, R.string.period_3y, R.string.period_all};
    /** Chart styles the user can choose; the choice is remembered separately for portfolio and coins. */
    static final ChartType[] PORTFOLIO_CHARTS = {ChartType.VALUE,
            ChartType.PROFIT};
    static final ChartType[] COIN_CHARTS = {ChartType.PRICE,
            ChartType.VALUE, ChartType.PROFIT};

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
        DisplayLedger.Display display = host.display();
        String key = scope + "/" + historicalRevision + "/" + downloads.revision() + "/" + now / 3_600_000 + "/"
                + host.quoteTime() + "/" + display.code + "/" + display.now + "/" + host.dayRatesRevision();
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
        // (invalidate, resetAccount), another chart or display currency or rates (here), a page without it
        // (afterRender), the screen (destroy).
        // A cancelled calculation never answers, so its answer needs no checks.
        chartCalculation = reconstructionWork.submit(owner(), () -> {
            Map<String, PerformanceSeries.Frame> frames = new HashMap<>();
            try {
                PerformanceSeries series = DisplaySeries.build(buys, operations, daily, hourly, live, at, now,
                        coin, display);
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
        if (!host.purchases().isEmpty() || !host.operations().isEmpty()) requestAutomatic();
        PreparedChart ready = prepare(scope, coin);
        if (ready == null) {
            panel.note(Texts.get(activity, R.string.preparing_history), 12, muted);
            return;
        }
        PerformanceSeries.Frame frame = ready.frames.get(historicalHorizon);
        if (frame == null) {
            panel.note(Texts.get(activity, R.string.history_failed), 13, kit.tone(kit.negative));
            return;
        }
        ChartType type = coin == null ? portfolioChart : coinChart;
        if (type == ChartType.PROFIT && profitPercent) type = ChartType.RETURN;
        ChartBlock block = frame.firstValued() == null ? null
                : host.chart().render(frame, coin, scope + "/" + historicalHorizon, type, this::step);
        panel.chart(block, downloads.status(frame, frame.hourly));
    }

    /**
     * The period [steps] shorter (negative) or longer than the one shown, as far as the periods go, and the page drawn
     * again with it, as a chosen period draws it. False when the period stays: the shortest or the longest is shown.
     */
    boolean step(int steps) {
        int last = HISTORY_HORIZONS.length - 1;
        int now = Arrays.asList(HISTORY_HORIZONS).indexOf(historicalHorizon);
        int next = Math.max(0, Math.min(last, (now < 0 ? last : now) + steps));
        if (next == now) return false;
        historicalHorizon = HISTORY_HORIZONS[next];
        host.render();
        return true;
    }

    /** The periods and the chart types at the head of the panel. */
    private HistoryControlRows controls(String coin) {
        int selected = Math.max(0, Arrays.asList(HISTORY_HORIZONS).indexOf(historicalHorizon));
        List<String> labels = new ArrayList<>();
        for (int label : HISTORY_LABELS) labels.add(Texts.get(activity, label));
        OptionRow periods = new OptionRow(labels, selected, Texts.get(activity, R.string.period_said));
        return new HistoryControlRows(periods, index -> {
            historicalHorizon = HISTORY_HORIZONS[index];
            host.render();
        }, chartTypes(coin));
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
