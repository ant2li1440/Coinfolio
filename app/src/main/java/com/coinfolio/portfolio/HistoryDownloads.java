package com.coinfolio.portfolio;

import android.app.Activity;
import android.net.ConnectivityManager;
import android.os.SystemClock;
import android.widget.LinearLayout;

import androidx.lifecycle.LifecycleOwner;

import com.coinfolio.portfolio.data.AutomaticHistory;
import com.coinfolio.portfolio.data.HistoricalPriceClient;
import com.coinfolio.portfolio.data.HistoryQuoteStore;
import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.PageAction;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Past prices for the value charts: downloads what the device cache ([HistoryQuoteStore]) lacks,
 * publishes the daily and hourly books to the charts as they fill, and draws the status line
 * under a chart. One download at a time; it stops with the chart or after a time limit.
 */
final class HistoryDownloads {
    private final Activity activity;
    private final ViewKit kit;
    private final HistoryCharts.Host host;
    /** A chart is on screen, so new prices are worth a redraw. */
    private final BooleanSupplier inView;
    private final LongSupplier clock;
    private final MainTimers timers;
    // Backfills may wait on provider rate limits; never occupy current-price/export workers.
    /** History downloads run one at a time; cancelling interrupts the thread. */
    private final SerialWork historicalWork = SerialWork.io();

    private static final class QuoteBook {
        Map<String, Map<String, Double>> days;
        Map<String, Map<Long, Double>> hours;

        QuoteBook(Map<String, Map<String, Double>> days, Map<String, Map<Long, Double>> hours) {
            this.days = days;
            this.hours = hours;
        }
    }

    // The emulator tests read and set some of the fields below by name.
    private HistoricalPriceClient.Cancellation historyDownload;
    private String downloadedHistoryKey, runningHistoryKey;
    private long pricesRevision, historyRetryAt;
    private AutomaticHistory.Status historyStatus = AutomaticHistory.Status.DONE;
    private int historyPages;
    private HistoryStatus historyProgressLabel;
    private boolean historyOffline;
    private Map<String, Map<String, Double>> dailyHistory = Collections.emptyMap();
    private Map<String, Map<Long, Double>> hourlyHistory = Collections.emptyMap();
    private AutomaticHistory.Gateway historyGatewayOverride;

    HistoryDownloads(Activity activity, ViewKit kit, HistoryCharts.Host host, BooleanSupplier inView,
                     LongSupplier clock) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
        this.inView = inView;
        this.clock = clock;
        this.timers = new MainTimers(owner());
    }

    private LifecycleOwner owner() {
        return (LifecycleOwner) activity;
    }

    Map<String, Map<String, Double>> daily() {
        return dailyHistory;
    }

    Map<String, Map<Long, Double>> hourly() {
        return hourlyHistory;
    }

    /** Grows each time new past prices reach the charts. */
    long revision() {
        return pricesRevision;
    }

    /** A new screen is being drawn: the progress line of the previous one is gone. */
    void forgetProgressLabel() {
        historyProgressLabel = null;
    }

    /** Another account or portfolio: nothing downloaded for the previous one is shown. */
    void reset() {
        dailyHistory = Collections.emptyMap();
        hourlyHistory = Collections.emptyMap();
        downloadedHistoryKey = null;
        historyStatus = AutomaticHistory.Status.DONE;
        historyOffline = false;
        historyRetryAt = 0;
    }

    /** «Обновить цены и историю»: false while the API limit is still in force. */
    boolean retry() {
        if (historyStatus == AutomaticHistory.Status.LIMIT && clock.getAsLong() < historyRetryAt) return false;
        downloadedHistoryKey = null;
        return true;
    }

    void destroy() {
        cancel();
        timers.close();
    }

    void cancel() {
        HistoricalPriceClient.Cancellation token = historyDownload;
        historyDownload = null;
        runningHistoryKey = null;
        if (token != null) CompletableFuture.runAsync(token::cancel);
    }

    private boolean connected() {
        ConnectivityManager manager = activity.getSystemService(ConnectivityManager.class);
        return manager != null && manager.getActiveNetwork() != null;
    }

    /**
     * Downloads the missing past prices for the ledger's coins, at [now], once per [key] (the
     * ledger revision and the hour) and again when the network returns. [hourlyFirst]: the
     * 24-hour chart is open, so its hours come before the days.
     */
    void request(long now, String key, boolean hourlyFirst) {
        LocalBackups backups = host.backups();
        if (!host.foreground() || backups == null && historyGatewayOverride == null) return;
        boolean online = historyGatewayOverride != null || connected();
        if (historyDownload != null || key.equals(downloadedHistoryKey) && historyOffline == !online) return;
        HistoricalPriceClient.Cancellation token = new HistoricalPriceClient.Cancellation();
        historyDownload = token;
        runningHistoryKey = key;
        BooleanSupplier session = host.session();
        String account = backups != null ? backups.account : new LocalBackups(activity, host.uid()).account;
        List<Portfolio.Purchase> buys = new ArrayList<>(host.purchases());
        List<Portfolio.BalanceOperation> operations = new ArrayList<>(host.operations());
        historyOffline = !online;
        historyPages = 0;
        QuoteBook published = new QuoteBook(dailyHistory, hourlyHistory);
        AutomaticHistory.Gateway gateway = historyGatewayOverride == null ? AutomaticHistory.providers(token)
                : historyGatewayOverride;
        timers.later(AutomaticHistory.MAX_SESSION_MILLIS + 22_000, () -> {
            if (!session.getAsBoolean() || historyDownload != token) return;
            cancel();
            downloadedHistoryKey = key;
            historyStatus = AutomaticHistory.Status.CONTINUE;
            historyRetryAt = 0;
            if (inView.getAsBoolean()) host.requestRender();
        });
        historicalWork.submit(owner(), () -> {
            AutomaticHistory.Outcome outcome = new AutomaticHistory.Outcome();
            try (HistoryQuoteStore store = new HistoryQuoteStore(activity.getApplicationContext(), account)) {
                token.check();
                store.importPrevious(activity.getApplicationContext());
                Map<String, Long> starts = AutomaticHistory.starts(buys, operations);
                AutomaticHistory loader = new AutomaticHistory(store, gateway);
                publish(loader, starts, now, session, token, published);
                if (online) {
                    long[] nextPublish = {SystemClock.elapsedRealtime() + 900};
                    int[] pages = {0};
                    outcome = loader.refresh(starts, now, hourlyFirst, () -> {
                        pages[0]++;
                        long tick = SystemClock.elapsedRealtime();
                        if (tick < nextPublish[0]) return;
                        nextPublish[0] = tick + 5000;
                        int loaded = pages[0];
                        Background.post(owner(), () -> {
                            if (token != historyDownload || !session.getAsBoolean()) return;
                            historyPages = loaded;
                            if (historyProgressLabel != null) historyProgressLabel.showProgress(progress());
                        });
                        publish(loader, starts, now, session, token, published);
                    }, token);
                    publish(loader, starts, now, session, token, published);
                }
            } catch (IOException | RuntimeException failure) {
                outcome.status = AutomaticHistory.Status.RETRY;
            }
            return outcome;
        }, completed -> {
            if (!session.getAsBoolean() || token != historyDownload || token.isCancelled()) return;
            historyDownload = null;
            runningHistoryKey = null;
            downloadedHistoryKey = key;
            historyStatus = completed.status;
            historyRetryAt = completed.retryAt;
            if (inView.getAsBoolean()) host.requestRender();
        });
    }

    private String progress() {
        return historyPages == 0 ? "Проверяем кэш и котировки…"
                : "Загружаем историю · проверено пакетов: " + historyPages;
    }

    private void publish(AutomaticHistory loader, Map<String, Long> starts, long now, BooleanSupplier session,
                         HistoricalPriceClient.Cancellation token, QuoteBook published) {
        Map<String, Map<String, Double>> daily = loader.daily(starts, now);
        Map<String, Map<Long, Double>> hourly = loader.hourly(starts, now);
        if (daily.equals(published.days) && hourly.equals(published.hours)) return;
        published.days = daily;
        published.hours = hourly;
        Background.post(owner(), () -> {
            if (!session.getAsBoolean() || token != historyDownload || token.isCancelled()) return;
            dailyHistory = daily;
            hourlyHistory = hourly;
            pricesRevision++;
            if (inView.getAsBoolean()) host.requestRender();
        });
    }

    /** Under the chart: gaps in the quotes, the sources and how the download is going, as one view (HistoryStatus). */
    void showStatus(LinearLayout panel, PerformanceSeries.Frame frame, boolean hourly) {
        HistoryStatus lines = new HistoryStatus(activity, kit.motion());
        // Filled before it is placed: it shows what it holds when it is first drawn.
        fill(lines, frame, hourly);
        panel.addView(lines, new LinearLayout.LayoutParams(-1, -2));
    }

    private void fill(HistoryStatus lines, PerformanceSeries.Frame frame, boolean hourly) {
        int muted = kit.tone(kit.muted);
        PerformanceSeries.Point first = frame.firstValued();
        if (first == null) lines.note(hourly ? "За 24 часа пока нет котировок. Дневная история — в 7д."
                : "За выбранный период пока нет котировок", 12, muted);
        Set<String> estimated = new TreeSet<>(), excluded = new TreeSet<>();
        int estimatedPoints = 0, excludedPoints = 0;
        for (PerformanceSeries.Point p : frame.points) {
            if (!p.estimated.isEmpty()) {
                estimatedPoints++;
                estimated.addAll(p.estimated);
            }
            if (!p.excluded.isEmpty()) {
                excludedPoints++;
                excluded.addAll(p.excluded);
            }
        }
        if (excludedPoints > 0) lines.note(I18n.t("Нет котировок для "
                + host.symbols(new ArrayList<>(excluded)) + " в " + excludedPoints
                + " " + (hourly ? "ч." : "дн.") + " — эти дни посчитаны без них (и стоимость, и вложения).",
                "No quotes for " + host.symbols(new ArrayList<>(excluded)) + " in " + excludedPoints + " "
                        + (hourly ? "h" : "d") + " — those days are counted without them (both value and invested)."),
                12, muted);
        else if (estimatedPoints > 0) lines.note(
                "Пропуски котировок до 7 дней заполнены последней известной ценой ("
                + host.symbols(new ArrayList<>(estimated)) + ").", 11, muted);
        if (!hourly && first != null) lines.note("Источники: Binance, Coinbase, CoinGecko · дни по UTC", 11, muted);
        if (historyDownload != null && !historyOffline) {
            historyProgressLabel = lines;
            lines.progress(progress(), 11, muted);
            return;
        }
        String status;
        if (historyOffline) status = "Без сети · сохранённая история";
        else switch (historyStatus) {
            case LIMIT: status = "Лимит API. Следующая попытка после " + ChartPanel.historyTime(historyRetryAt); break;
            case RETRY: status = "Источник временно недоступен. Загруженные даты сохранены."; break;
            case CONTINUE: status = "Часть диапазонов ещё не проверена. Загруженные даты сохранены."; break;
            default:
                lines.note(excludedPoints > 0 ? "Доступные котировки загружены" : "История загружена", 11, muted);
                return;
        }
        lines.note(status, 11, muted);
        lines.button(new PageAction(new ButtonLabel("Повторить загрузку", null), kit.pageButtonLook(0), true, () -> {
            if (historyStatus == AutomaticHistory.Status.LIMIT && System.currentTimeMillis() < historyRetryAt) {
                host.toast("Следующая попытка после " + ChartPanel.historyTime(historyRetryAt));
                return;
            }
            downloadedHistoryKey = null;
            host.render();
        }));
    }
}
