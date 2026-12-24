package com.coinfolio.portfolio;

import com.coinfolio.portfolio.ui.nav.BottomBar;
import com.coinfolio.portfolio.ui.nav.PageRoute;

import java.util.Objects;

/**
 * Where the user is: a bottom tab or another section, the open coin page, or a coin's value
 * history, and what the last render drew, so a rebuild of the same page keeps its place and
 * a new page animates in the right direction. Rendering itself is the caller's. A page is named
 * by one route ([PageRoute]): «portfolio», «coin/bitcoin», «coin/bitcoin/history», ….
 */
final class Navigator {
    /** A tab («portfolio», «analytics», …) or a page under the portfolio («history», «today», …). */
    String selectedSection = "portfolio";
    /** The coin page on display, or null. */
    String selectedCoinId;
    /** The coin whose value history is on display, or null. */
    String assetHistoryCoin;
    /** The route of the page the last render drew, or null before the first. */
    String lastRenderedRoute;
    /** The next page change goes back, so it slides the other way. */
    boolean backwardMotion;
    /**
     * The page of an exchange that [exchangeCoin] was opened from, as a section: Back from that coin's page goes
     * there. Null for a coin opened from anywhere else. Not kept across a recreation: Back then goes home.
     */
    private String exchangePage, exchangeCoin;

    /** No coin page or coin history is open. */
    private boolean noCoin() {
        return selectedCoinId == null && assetHistoryCoin == null;
    }

    /** The home portfolio list. */
    boolean home() {
        return noCoin() && "portfolio".equals(selectedSection);
    }

    /** A bottom tab is on display. */
    boolean mainTab() {
        return noCoin() && BottomBar.isTab(selectedSection);
    }

    /** The exchange whose page is the section on display (with or without a coin over it); null for any other. */
    String exchange() {
        return PageRoute.exchangeOf(selectedSection);
    }

    /** A page reached from the portfolio, so the «Портфель» tab stays lit under it. */
    boolean underPortfolio() {
        return assetHistoryCoin != null || "history".equals(selectedSection) || "today".equals(selectedSection)
                || "insights".equals(selectedSection) || "exchanges".equals(selectedSection)
                || "other".equals(selectedSection) || exchange() != null;
    }

    /** A page with a back header: no search or actions in its brand row. */
    boolean subpage() {
        return "today".equals(selectedSection) || "insights".equals(selectedSection)
                || "exchanges".equals(selectedSection) || "other".equals(selectedSection) || exchange() != null;
    }

    /** [section] is on display, with no coin page or coin history over it. */
    boolean showing(String section) {
        return noCoin() && section.equals(selectedSection);
    }

    /** A page with wider margins: a coin's history, analytics, the portfolio history and its subpages. */
    boolean roomy() {
        if (assetHistoryCoin != null) return true;
        return selectedCoinId == null && ("analytics".equals(selectedSection) || "history".equals(selectedSection)
                || subpage());
    }

    /** The route of the page on display: a coin's value history, else a coin's page, else the section. */
    String route() {
        return PageRoute.of(selectedSection, selectedCoinId, assetHistoryCoin);
    }

    /**
     * The kind of page on display, for the statistics of use: the section, «coin», «coin_history» or «exchange»; never
     * which coin or which exchange.
     */
    String screenName() {
        if (assetHistoryCoin != null) return "coin_history";
        if (selectedCoinId != null) return "coin";
        return exchange() != null ? "exchange" : selectedSection;
    }

    /** The page to draw is the one drawn last. */
    boolean samePage() {
        return route().equals(lastRenderedRoute);
    }

    /** The page drawn last was a bottom tab; its name, or null. A coin's page or history is not a tab. */
    String renderedTab() {
        return BottomBar.isTab(lastRenderedRoute) ? lastRenderedRoute : null;
    }

    /** The page now being drawn becomes the last drawn. */
    void rendered() {
        lastRenderedRoute = route();
    }

    /** Opens [section] with no coin; any section, not only a tab. */
    void open(String section) {
        assetHistoryCoin = null;
        selectedCoinId = null;
        selectedSection = section;
        exchangePage = null;
        exchangeCoin = null;
    }

    /** A tap on a bottom tab; false when it is not a tab or already on display. */
    boolean tab(String section) {
        if (!BottomBar.isTab(section)) return false;
        if (noCoin() && section.equals(selectedSection)) return false;
        open(section);
        return true;
    }

    /**
     * Opens the page of [coin]; true when another coin was on display before. Opened from the page of an exchange, the
     * coin is over that page ([back]).
     */
    boolean openCoin(String coin) {
        if (noCoin()) exchangePage = exchange() == null ? null : selectedSection;
        exchangeCoin = exchangePage == null ? null : coin;
        assetHistoryCoin = null;
        selectedSection = "portfolio";
        boolean other = !Objects.equals(selectedCoinId, coin);
        selectedCoinId = coin;
        return other;
    }

    /** Back has somewhere to go inside the app. */
    boolean canGoBack() {
        return !noCoin() || !"portfolio".equals(selectedSection);
    }

    /** The page on display is that of a coin opened from the page of an exchange: Back goes to that page. */
    boolean overExchange() {
        return assetHistoryCoin == null && selectedCoinId != null && selectedCoinId.equals(exchangeCoin);
    }

    /**
     * One step back: from a coin's history to its page, from the page of a coin opened from an exchange's page to that
     * page, from anything else to the home list.
     */
    void back() {
        backwardMotion = true;
        String history = assetHistoryCoin;
        open(overExchange() ? exchangePage : "portfolio");
        selectedCoinId = history;
    }
}
