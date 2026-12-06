package com.coinfolio.portfolio;

import android.app.Activity;
import android.widget.LinearLayout;

import com.coinfolio.portfolio.ui.insights.InsightsActions;
import com.coinfolio.portfolio.ui.insights.InsightsColors;
import com.coinfolio.portfolio.ui.insights.InsightsPages;
import com.coinfolio.portfolio.ui.insights.TodayState;

/**
 * The «Что произошло сегодня» page and the «Анализ портфеля» page. They are drawn by Compose
 * (ui.insights.InsightsPages) from figures Insights calculated; this puts them in the page's column.
 */
final class InsightsScreen {
    /** What the pages need from the activity that shows them. */
    interface Host extends InsightsActions {
        boolean amountsHidden();
    }

    static final String PRIVATE_VALUE = InsightsPages.PRIVATE_VALUE;

    private final ViewKit kit;
    private final AuroraMotion motion;
    private final Host host;
    private final InsightsPages pages;

    InsightsScreen(Activity activity, ViewKit kit, AuroraMotion motion, Host host) {
        this.kit = kit;
        this.motion = motion;
        this.host = host;
        this.pages = new InsightsPages(activity, host);
    }

    /**
     * The day's change and the coins that moved it; [today] is null until yesterday's prices are
     * known. [coinCount] is how many coins the portfolio holds, to say how many lack a price.
     */
    void renderToday(LinearLayout content, Insights.Today today, int coinCount) {
        TodayState state = new TodayState(today, coinCount, host.amountsHidden());
        content.addView(pages.today(state, InsightsColors.from(kit.palette), motion.enabled()),
                new LinearLayout.LayoutParams(-1, -2));
    }

    /** The risk score with its scale, then the report's paragraphs; [animate] the first time it opens. */
    void renderAnalysis(LinearLayout content, Insights.Report report, boolean animate) {
        content.addView(pages.analysis(report, animate && motion.enabled(), InsightsColors.from(kit.palette)),
                new LinearLayout.LayoutParams(-1, -2));
    }
}
