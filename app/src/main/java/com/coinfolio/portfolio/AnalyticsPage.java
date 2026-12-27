package com.coinfolio.portfolio;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.coinfolio.portfolio.domain.MonthProfit;
import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.analytics.AnalyticsActions;
import com.coinfolio.portfolio.ui.analytics.AnalyticsHost;
import com.coinfolio.portfolio.ui.analytics.AnalyticsPlace;
import com.coinfolio.portfolio.ui.analytics.AnalyticsState;
import com.coinfolio.portfolio.ui.analytics.AnalyticsTabs;
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel;
import com.coinfolio.portfolio.ui.kit.Heading;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.kit.PagePart;

import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * «Аналитика», a page drawn as one Compose view: the title, the row of tabs, the summary and details
 * ([AnalyticsHost]) and the portfolio history chart between them, as its parts; a tab shows its own of them. New quotes update the Compose state in place, and the first
 * composition is done ahead, invisibly, while the home screen sits idle.
 */
final class AnalyticsPage {
    /** What the analytics page needs from the activity. */
    interface Host {
        boolean ledgerReady();
        boolean amountsHidden();
        /** Whether percents are hidden with the amounts, or left (AmountPrivacy.percentsHidden). */
        default boolean percentsHidden() {
            return amountsHidden();
        }
        /** Throws [IllegalArgumentException] when the ledger cannot be calculated. */
        PortfolioAnalytics.Snapshot snapshot();
        /** How many records [snapshot] counts at today's rate, as the rate of their day is not known. */
        default int atTodaysRate() {
            return 0;
        }
        AnalyticsViewModel model();
        /** Whether the interface's motion is on: a tab opened comes in from its side. */
        default boolean motion() {
            return true;
        }
        Portfolio.Asset asset(String coin);
        /** The prepared all-time portfolio chart, or null before it is ready. */
        PerformanceSeries.Frame portfolioAllTime();
        /** What each month added to the portfolio's result, from its first month on; none before it is ready. */
        default List<MonthProfit> months() {
            return Collections.emptyList();
        }
        /**
         * Where the open portfolio's value is held, its records and each exchange counted in it; none when all of
         * it is in one place, or the value is not known.
         */
        default List<AnalyticsPlace> places() {
            return Collections.emptyList();
        }
        /** The analytics tab is the screen on display (not a coin or its history). */
        boolean showing();
        /** The home screen is on display, so the analytics screen may be prepared ahead. */
        boolean home();
        /** A finger is on the screen. */
        boolean touching();
        HeadingEye eye();
        /**
         * The portfolio's history panel under its [title], [top] dp under what is over it, filled before the page
         * places it (HistoryCharts.panel), and drawn only while [shown] says so: on its tab.
         */
        PagePart history(String title, int top, BooleanSupplier shown);
        void openAsset(String coin);
    }

    static final long WARM_DELAY = 1200, WARM_RETRY = 700;
    /** How far under the summary the portfolio's history panel is, in dp. */
    private static final int HISTORY_TOP = 22;

    private final Activity activity;
    private final ViewKit kit;
    private final CoinLogoLoader logos;
    private final MainTimer warm;
    private final Host host;
    private AnalyticsHost analyticsHost;
    /** The summary and details composed ahead, unseen in the window, until the page is first drawn. */
    private View ahead;
    private boolean analyticsWarm;

    AnalyticsPage(Activity activity, ViewKit kit, CoinLogoLoader logos, MainTimers timers, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.logos = logos;
        this.warm = timers.timer(this::warm);
        this.host = host;
    }

    /** The Compose screen, created on first use. */
    AnalyticsHost analyticsHost() {
        if (analyticsHost == null) analyticsHost = new AnalyticsHost(host.model(), new AnalyticsActions() {
            @Override public void openCoin(String id) {
                if (Portfolio.validCoinId(id)) host.openAsset(id);
            }

            @Override public android.graphics.Bitmap cachedLogo(String id) {
                return logos.cached(id);
            }

            @Override public void loadLogo(String id,
                    kotlin.jvm.functions.Function1<? super android.graphics.Bitmap, kotlin.Unit> done) {
                logos.load(id, done::invoke);
            }

            @Override public boolean motion() {
                return host.motion();
            }
        });
        return analyticsHost;
    }

    /**
     * An account comes in: the Compose screen and its prepared copy are dropped. The page's choices are [kept] for
     * the account they were made for, when its screen is made again.
     */
    void reset(boolean kept) {
        analyticsHost = null;
        host.model().reset(kept);
        analyticsWarm = false;
        warm.cancel();
        dropAhead();
    }

    private AnalyticsState state(PortfolioAnalytics.Snapshot data) {
        // Time-weighted return since the first purchase, from the prepared all-time portfolio chart.
        Double portfolioReturn = null;
        PerformanceSeries.Frame all = host.portfolioAllTime();
        if (all != null) portfolioReturn = all.twr(all.lastValued());
        return AnalyticsViewModel.state(data, host::asset, host.amountsHidden(), portfolioReturn, host.atTodaysRate(),
                host.months(), host.places(), host.percentsHidden());
    }

    /** Whether the tab with the portfolio's history is the one open. */
    private boolean onDynamics() {
        return host.model().getTab() == AnalyticsTabs.DYNAMICS;
    }

    /**
     * Adds the page's parts to [parts]: the title and the row of tabs, then the summary, the portfolio's history and
     * the details, each of which shows itself on its tab only.
     */
    void addTo(List<PagePart> parts) {
        String title = Texts.get(activity, R.string.analytics);
        parts.add(kit.headingPart(new Heading(title, 23, null, null, host.eye(), Collections.emptyList())));
        if (!host.ledgerReady()) {
            parts.add(kit.notePart(Texts.get(activity, R.string.loading_portfolio), 14, kit.muted));
            return;
        }
        AnalyticsHost compose = analyticsHost();
        compose.update(state(host.snapshot()), kit.palette);
        // What was composed ahead gives way to the page itself.
        dropAhead();
        parts.add(compose.getTabs());
        parts.add(compose.getSummary());
        parts.add(host.history(Texts.get(activity, R.string.portfolio_history), HISTORY_TOP, this::onDynamics));
        parts.add(compose.getDetails());
    }

    /** The summary and details composed ahead leave the window. */
    private void dropAhead() {
        if (ahead != null && ahead.getParent() != null) ((ViewGroup) ahead.getParent()).removeView(ahead);
        ahead = null;
    }

    /** New quotes on the analytics tab update the Compose state in place, without a rebuild. */
    boolean refreshInPlace() {
        if (!host.showing()) return false;
        if (analyticsHost == null || !analyticsHost.isShowing() || !host.ledgerReady()) return false;
        analyticsHost.update(state(host.snapshot()), kit.palette);
        return true;
    }

    /** The home screen was drawn: prepares the analytics screen a moment later, once. */
    void scheduleWarm() {
        if (analyticsWarm) return;
        warm.schedule(WARM_DELAY);
    }

    /**
     * The first composition of the Compose analytics screen (classes, fonts, text layout) takes
     * a noticeable moment. It is done ahead, invisibly, while the home screen sits idle, so the
     * first tap on «Аналитика» shows a ready screen.
     */
    private void warm() {
        if (analyticsWarm || activity.isFinishing() || activity.isDestroyed() || !host.home()
                || !host.ledgerReady()) return;
        if (host.touching()) {
            warm.schedule(WARM_RETRY);
            return;
        }
        AnalyticsHost compose = analyticsHost();
        if (compose.isShowing()) return;
        try {
            compose.update(state(host.snapshot()), kit.palette);
        } catch (IllegalArgumentException invalid) {
            return;
        }
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        ahead = compose.ahead(activity);
        ahead.setVisibility(View.INVISIBLE);
        ahead.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        decor.addView(ahead, new FrameLayout.LayoutParams(
                Math.max(1, decor.getWidth() - kit.dp(32)), ViewGroup.LayoutParams.WRAP_CONTENT));
        analyticsWarm = true;
    }

    /** True once the analytics screen has been prepared ahead. */
    boolean warmed() {
        return analyticsWarm;
    }
}
