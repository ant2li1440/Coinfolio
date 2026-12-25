package com.coinfolio.portfolio;

import android.app.Activity;
import android.net.ConnectivityManager;
import android.os.SystemClock;

import androidx.lifecycle.LifecycleOwner;

import com.coinfolio.portfolio.data.AutomaticHistory;
import com.coinfolio.portfolio.data.HistoricalPriceClient;
import com.coinfolio.portfolio.data.HistoryQuoteStore;
import com.coinfolio.portfolio.domain.Benchmarks;
import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.PageAction;

import java.io.IOException;
import java.time.LocalDate;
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
 *
 * A download is a session of so many pages and so much time ([AutomaticHistory]); a long history of many coins
 * takes several. While a chart is on screen the sessions follow one another by themselves until nothing is left
 * to ask for, and a provider's limit is tried again once it has passed: nobody has to press «Повторить загрузку»
 * for the years before the last two to come.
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

    /** How far back the prices of a watched coin are asked for: the longest period offered that is counted in days. */
    static final int WATCH_YEARS = 3;
    /** How many sessions follow one another by themselves at most: far more than the longest history needs. */
    static final int MAX_FOLLOWING = 40;
    /** How long after a provider's limit has passed it is asked again. */
    private static final long LIMIT_SLACK_MILLIS = 1_000;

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
    /** The sessions that have followed one another by themselves for [followedKey], and the pages they checked. */
    private int followed, followedPages;
    private String followedKey;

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
        followed = 0;
        followedPages = 0;
        followedKey = null;
    }

    /** «Обновить цены и историю»: false while the API limit is still in force. */
    boolean retry() {
        if (historyStatus == AutomaticHistory.Status.LIMIT && clock.getAsLong() < historyRetryAt) return false;
        downloadedHistoryKey = null;
        followedKey = null;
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
        request(now, key, hourlyFirst, null);
    }

    /**
     * As [request], and for [watch] too: a coin the portfolio has no records of, whose price chart is on screen.
     * Its prices are asked for from [WATCH_YEARS] years back; null for none.
     */
    void request(long now, String key, boolean hourlyFirst, String watch) {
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
        // Sessions that follow one another count their pages together; another key starts the count anew.
        if (!key.equals(followedKey)) {
            followedKey = key;
            followed = 0;
            followedPages = 0;
        }
        int pagesBefore = followedPages;
        historyPages = pagesBefore;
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
                // Bitcoin and Ethereum, which «Аналитика» compares the portfolio with, from the first record on.
                Benchmarks.addTo(starts);
                if (watch != null) starts.putIfAbsent(watch, watchStart(now));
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
                            historyPages = pagesBefore + loaded;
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
            historyStatus = completed.status;
            historyRetryAt = completed.retryAt;
            followedPages = pagesBefore + completed.processed;
            // Pages were left for want of room in the session, and it kept some: the next drawing asks for the rest.
            boolean follows = follows(completed, followed);
            if (follows) followed++;
            downloadedHistoryKey = follows ? null : key;
            if (!follows && completed.status == AutomaticHistory.Status.LIMIT) retryAfterLimit(key, session);
            if (inView.getAsBoolean()) host.requestRender();
        });
    }

    /** The first second of the history asked for of a watched coin at [now]: midnight UTC, [WATCH_YEARS] back. */
    static long watchStart(long now) {
        LocalDate today = LocalDate.ofEpochDay(Math.floorDiv(now, PerformanceSeries.DAY_MS));
        return today.minusYears(WATCH_YEARS).toEpochDay() * (PerformanceSeries.DAY_MS / 1000);
    }

    /**
     * Another session follows [completed] by itself, the one after [followed] others: it stopped with pages still
     * to ask for, and it kept some, so the next one starts further on. A session that kept nothing (no network,
     * a provider down) is not followed: it would only ask for the same pages again.
     */
    static boolean follows(AutomaticHistory.Outcome completed, int followed) {
        return completed.hasDeferredRequests && completed.saved > 0 && followed < MAX_FOLLOWING;
    }

    /** A provider's limit ends at [historyRetryAt]: the download for [key] is asked for again then. */
    private void retryAfterLimit(String key, BooleanSupplier session) {
        long retryAt = historyRetryAt;
        long wait = Math.max(0, retryAt - clock.getAsLong()) + LIMIT_SLACK_MILLIS;
        timers.later(wait, () -> {
            boolean waiting = historyDownload == null && key.equals(downloadedHistoryKey)
                    && historyStatus == AutomaticHistory.Status.LIMIT && historyRetryAt == retryAt;
            if (!session.getAsBoolean() || !waiting) return;
            downloadedHistoryKey = null;
            if (inView.getAsBoolean()) host.requestRender();
        });
    }

    private String progress() {
        return historyPages == 0 ? text(R.string.history_checking_cache)
                : text(R.string.history_loading_batches, historyPages);
    }

    private String text(int id, Object... args) {
        return Texts.get(activity, id, args);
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

    /** The lines under the chart (HistoryStatus): gaps in the quotes, the sources and how the download is going. */
    HistoryStatus status(PerformanceSeries.Frame frame, boolean hourly) {
        HistoryStatus lines = new HistoryStatus(kit.motion());
        fill(lines, frame, hourly);
        return lines;
    }

    /**
     * The gaps of a chart of prices alone, which has a price to show ([priced]) or none: how many of its points have
     * no price ([missing]), or that some are carried ([carried]). A chart with no price at all has said so.
     */
    private void gaps(HistoryStatus lines, boolean priced, int missing, int carried, boolean hourly) {
        int muted = kit.tone(kit.muted);
        if (!priced) return;
        if (missing > 0) {
            lines.note(text(hourly ? R.string.prices_missing_hours : R.string.prices_missing_days, missing), 12, muted);
        } else if (carried > 0) lines.note(text(R.string.prices_gaps_filled), 11, muted);
    }

    private void fill(HistoryStatus lines, PerformanceSeries.Frame frame, boolean hourly) {
        int muted = kit.tone(kit.muted);
        PerformanceSeries.Point first = frame.firstShown();
        if (first == null) lines.note(text(hourly ? R.string.no_quotes_24h : R.string.no_quotes_period), 12, muted);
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
        if (frame.prices) gaps(lines, first != null, excludedPoints, estimatedPoints, hourly);
        else if (excludedPoints > 0) lines.note(text(hourly ? R.string.no_quotes_hours : R.string.no_quotes_days,
                host.symbols(new ArrayList<>(excluded)), excludedPoints), 12, muted);
        else if (estimatedPoints > 0) lines.note(
                text(R.string.quote_gaps_filled, host.symbols(new ArrayList<>(estimated))), 11, muted);
        if (!hourly && first != null) lines.note(text(R.string.history_sources), 11, muted);
        if (historyDownload != null && !historyOffline) {
            historyProgressLabel = lines;
            lines.progress(progress(), 11, muted);
            return;
        }
        String status;
        if (historyOffline) status = text(R.string.history_offline);
        else switch (historyStatus) {
            case LIMIT:
                status = text(R.string.api_limit_next_try, ChartPanel.historyTime(activity, historyRetryAt));
                break;
            case RETRY: status = text(R.string.source_unavailable_kept); break;
            case CONTINUE: status = text(R.string.ranges_unchecked_kept); break;
            default:
                lines.note(text(excludedPoints > 0 ? R.string.available_quotes_loaded : R.string.history_loaded),
                        11, muted);
                return;
        }
        lines.note(status, 11, muted);
        ButtonLabel retry = new ButtonLabel(text(R.string.retry_download), null);
        lines.button(new PageAction(retry, kit.pageButtonLook(0), true, () -> {
            if (historyStatus == AutomaticHistory.Status.LIMIT && System.currentTimeMillis() < historyRetryAt) {
                host.toast(text(R.string.next_try_after, ChartPanel.historyTime(activity, historyRetryAt)));
                return;
            }
            downloadedHistoryKey = null;
            followedKey = null;
            host.render();
        }));
    }
}
