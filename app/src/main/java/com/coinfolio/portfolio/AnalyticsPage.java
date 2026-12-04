package com.coinfolio.portfolio;

import android.app.Activity;
import android.os.Handler;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.analytics.AnalyticsActions;
import com.coinfolio.portfolio.ui.analytics.AnalyticsHost;
import com.coinfolio.portfolio.ui.analytics.AnalyticsState;
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel;

/**
 * «Аналитика»: the title, the Compose summary and details ([AnalyticsHost]) and the portfolio
 * history chart between them. New quotes update the Compose state in place, and the first
 * composition is done ahead, invisibly, while the home screen sits idle.
 */
final class AnalyticsPage {
    /** What the analytics page needs from the activity. */
    interface Host {
        boolean ledgerReady();
        boolean amountsHidden();
        /** Throws [IllegalArgumentException] when the ledger cannot be calculated. */
        PortfolioAnalytics.Snapshot snapshot();
        AnalyticsViewModel model();
        Portfolio.Asset asset(String coin);
        /** The prepared all-time portfolio chart, or null before it is ready. */
        PerformanceSeries.Frame portfolioAllTime();
        /** The analytics tab is the screen on display (not a coin or its history). */
        boolean showing();
        /** The home screen is on display, so the analytics screen may be prepared ahead. */
        boolean home();
        /** A finger is on the screen. */
        boolean touching();
        View eye();
        void addChart(LinearLayout panel);
        void openAsset(String coin);
    }

    static final long WARM_DELAY = 1200, WARM_RETRY = 700;

    private final Activity activity;
    private final ViewKit kit;
    private final CoinLogoLoader logos;
    private final Handler handler;
    private final Host host;
    private AnalyticsHost analyticsHost;
    private LinearLayout warmHolder;
    private boolean analyticsWarm;
    private final Runnable warm = this::warm;

    AnalyticsPage(Activity activity, ViewKit kit, CoinLogoLoader logos, Handler handler, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.logos = logos;
        this.handler = handler;
        this.host = host;
    }

    /** The Compose screen, created on first use. */
    AnalyticsHost analyticsHost() {
        if (analyticsHost == null) analyticsHost = new AnalyticsHost(activity, host.model(), new AnalyticsActions() {
            @Override public void openCoin(String id) {
                if (Portfolio.validCoinId(id)) host.openAsset(id);
            }

            @Override public void bindLogo(ImageView image, TextView fallback, String id, String glyph) {
                logos.bind(image, fallback, id, glyph);
            }

            @Override public android.graphics.Bitmap cachedLogo(String id) {
                return logos.cached(id);
            }

            @Override public void loadLogo(String id,
                    kotlin.jvm.functions.Function1<? super android.graphics.Bitmap, kotlin.Unit> done) {
                logos.load(id, done::invoke);
            }
        });
        return analyticsHost;
    }

    /** Another account: the Compose screen and its prepared copy are dropped. */
    void reset() {
        analyticsHost = null;
        host.model().reset();
        analyticsWarm = false;
        handler.removeCallbacks(warm);
        if (warmHolder != null) {
            warmHolder.removeAllViews();
            if (warmHolder.getParent() != null) ((ViewGroup) warmHolder.getParent()).removeView(warmHolder);
        }
    }

    private AnalyticsState state(PortfolioAnalytics.Snapshot data) {
        // Time-weighted return since the first purchase, from the prepared all-time portfolio chart.
        Double portfolioReturn = null;
        PerformanceSeries.Frame all = host.portfolioAllTime();
        if (all != null) portfolioReturn = all.twr(all.lastValued());
        return AnalyticsViewModel.state(data, host::asset, host.amountsHidden(), portfolioReturn);
    }

    /** Draws the page into [content]. */
    void render(LinearLayout content) {
        LinearLayout title = kit.horizontal();
        title.addView(kit.text("Аналитика", 23, kit.ink, true), new LinearLayout.LayoutParams(0, -2, 1));
        title.addView(host.eye(), new LinearLayout.LayoutParams(kit.dp(48), kit.dp(48)));
        content.addView(title);
        if (!host.ledgerReady()) {
            kit.addText(content, "Загружаем портфель…", 14, kit.muted, false);
            return;
        }
        AnalyticsHost compose = analyticsHost();
        compose.detach();
        compose.update(state(host.snapshot()), kit.palette);
        content.addView(compose.getSummary(), new LinearLayout.LayoutParams(-1, -2));
        LinearLayout history = new LinearLayout(activity);
        history.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = kit.dp(22);
        content.addView(history, hp);
        kit.addText(history, "История портфеля", 21, kit.ink, true);
        host.addChart(history);
        content.addView(compose.getDetails(), new LinearLayout.LayoutParams(-1, -2));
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
        handler.removeCallbacks(warm);
        handler.postDelayed(warm, WARM_DELAY);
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
            handler.postDelayed(warm, WARM_RETRY);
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
        if (warmHolder == null) {
            warmHolder = new LinearLayout(activity);
            warmHolder.setOrientation(LinearLayout.VERTICAL);
            warmHolder.setVisibility(View.INVISIBLE);
            warmHolder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        if (warmHolder.getParent() == null) decor.addView(warmHolder, new FrameLayout.LayoutParams(
                Math.max(1, decor.getWidth() - kit.dp(32)), ViewGroup.LayoutParams.WRAP_CONTENT));
        compose.detach();
        warmHolder.addView(compose.getSummary(), new LinearLayout.LayoutParams(-1, -2));
        warmHolder.addView(compose.getDetails(), new LinearLayout.LayoutParams(-1, -2));
        analyticsWarm = true;
    }

    /** True once the analytics screen has been prepared ahead. */
    boolean warmed() {
        return analyticsWarm;
    }
}
