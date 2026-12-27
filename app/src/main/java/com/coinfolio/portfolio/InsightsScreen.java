package com.coinfolio.portfolio;

import com.coinfolio.portfolio.ui.UiText;
import com.coinfolio.portfolio.ui.insights.InsightsActions;
import com.coinfolio.portfolio.ui.insights.InsightsColors;
import com.coinfolio.portfolio.ui.insights.InsightsPages;
import com.coinfolio.portfolio.ui.insights.TodayState;
import com.coinfolio.portfolio.ui.kit.PagePart;

/**
 * The «Что произошло сегодня» page and the «Анализ портфеля» page. They are drawn by Compose
 * (ui.insights.InsightsPages) from figures Insights calculated, or with a note in their place (the portfolio
 * loading, the amounts hidden, an error); this gives the part of the page under its heading.
 */
final class InsightsScreen {
    /** What the pages need from the activity that shows them. */
    interface Host extends InsightsActions {
        boolean amountsHidden();
        /** Whether percents are hidden with the amounts, or left (AmountPrivacy.percentsHidden). */
        default boolean percentsHidden() {
            return amountsHidden();
        }
    }

    static final String PRIVATE_VALUE = InsightsPages.PRIVATE_VALUE;

    private final ViewKit kit;
    private final AuroraMotion motion;
    private final Host host;
    private final InsightsPages pages;

    InsightsScreen(ViewKit kit, AuroraMotion motion, Host host) {
        this.kit = kit;
        this.motion = motion;
        this.host = host;
        this.pages = new InsightsPages(host);
    }

    /**
     * The day's change and the coins that moved it; [today] is null until yesterday's prices are
     * known. [coinCount] is how many coins the portfolio holds, to say how many lack a price.
     */
    PagePart today(Insights.Today today, int coinCount) {
        TodayState state = new TodayState(today, coinCount, host.amountsHidden(), host.percentsHidden());
        return pages.today(state, InsightsColors.from(kit.palette), motion.enabled());
    }

    /** The note in place of the figures while the portfolio loads. */
    PagePart loading() {
        return note(new UiText.Resource(R.string.loading_portfolio), false);
    }

    /** The analysis's note while the amounts are hidden. */
    PagePart hidden() {
        return note(new UiText.Resource(R.string.analysis_amounts_hidden), false);
    }

    /** Why the portfolio could not be counted ([message]), in place of the figures. */
    PagePart failed(String message) {
        return note(new UiText.Made(message == null ? "" : message), true);
    }

    private PagePart note(UiText text, boolean failed) {
        return pages.note(text, failed, host.amountsHidden(), InsightsColors.from(kit.palette));
    }

    /** The risk score with its scale, then the report's paragraphs; [animate] the first time it opens. */
    PagePart analysis(Insights.Report report, boolean animate) {
        return pages.analysis(report, animate && motion.enabled(), InsightsColors.from(kit.palette));
    }
}
