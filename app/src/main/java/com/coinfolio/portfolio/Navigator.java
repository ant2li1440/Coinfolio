package com.coinfolio.portfolio;

import com.coinfolio.portfolio.ui.nav.BottomBar;

import java.util.Objects;

/**
 * Where the user is: a bottom tab or another section, the open coin page, or a coin's value
 * history, and what the last render drew, so a rebuild of the same page keeps its place and
 * a new page animates in the right direction. Rendering itself is the caller's.
 */
final class Navigator {
    /** A tab («portfolio», «analytics», …) or a page under the portfolio («history», «today», …). */
    String selectedSection = "portfolio";
    /** The coin page on display, or null. */
    String selectedCoinId;
    /** The coin whose value history is on display, or null. */
    String assetHistoryCoin;
    String lastRenderedSection;
    String lastRenderedCoin;
    String lastRenderedAssetHistoryCoin;
    /** The next page change goes back, so it slides the other way. */
    boolean backwardMotion;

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

    /** A page reached from the portfolio, so the «Портфель» tab stays lit under it. */
    boolean underPortfolio() {
        return assetHistoryCoin != null || "history".equals(selectedSection) || "today".equals(selectedSection)
                || "insights".equals(selectedSection) || "exchanges".equals(selectedSection)
                || "other".equals(selectedSection);
    }

    /** A page with a back header: no search or actions in its brand row. */
    boolean subpage() {
        return "today".equals(selectedSection) || "insights".equals(selectedSection)
                || "exchanges".equals(selectedSection) || "other".equals(selectedSection);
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

    /** The page to draw is the one drawn last. */
    boolean samePage() {
        return Objects.equals(lastRenderedCoin, selectedCoinId) && Objects.equals(lastRenderedSection, selectedSection)
                && Objects.equals(lastRenderedAssetHistoryCoin, assetHistoryCoin);
    }

    /** The page drawn last was a bottom tab; its name, or null. */
    String renderedTab() {
        boolean tab = lastRenderedCoin == null && lastRenderedAssetHistoryCoin == null
                && BottomBar.isTab(lastRenderedSection);
        return tab ? lastRenderedSection : null;
    }

    /** The page now being drawn becomes the last drawn. */
    void rendered() {
        lastRenderedCoin = selectedCoinId;
        lastRenderedSection = selectedSection;
        lastRenderedAssetHistoryCoin = assetHistoryCoin;
    }

    /** Opens [section] with no coin; any section, not only a tab. */
    void open(String section) {
        assetHistoryCoin = null;
        selectedCoinId = null;
        selectedSection = section;
    }

    /** A tap on a bottom tab; false when it is not a tab or already on display. */
    boolean tab(String section) {
        if (!BottomBar.isTab(section)) return false;
        if (noCoin() && section.equals(selectedSection)) return false;
        open(section);
        return true;
    }

    /** Opens the page of [coin]; true when another coin was on display before. */
    boolean openCoin(String coin) {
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

    /** One step back: from a coin's history to its page, from anything else to the home list. */
    void back() {
        backwardMotion = true;
        String coin = assetHistoryCoin;
        open("portfolio");
        selectedCoinId = coin;
    }
}
