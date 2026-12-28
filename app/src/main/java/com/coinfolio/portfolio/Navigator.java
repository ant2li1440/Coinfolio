package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.wallets.Wallet;
import com.coinfolio.portfolio.ui.nav.BottomBar;
import com.coinfolio.portfolio.ui.nav.PageReturn;
import com.coinfolio.portfolio.ui.nav.PageRoute;

import java.util.ArrayList;
import java.util.List;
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
     * The sections under the page on display, the nearest last, for a page opened over another one than home: the page
     * of an exchange or of a wallet under a coin opened from it, «Биржи и кошельки» under the page of a wallet. The
     * page of a coin is there by its route («coin/bitcoin»). Back goes through them, then home.
     */
    private final List<String> under = new ArrayList<>();

    /** The sections under the page on display, the nearest last, to be kept with the screen ([restore]). */
    ArrayList<String> under() {
        return new ArrayList<>(under);
    }

    /**
     * The screen is made again: [section] is on display over [below] ([under]). A page that shows only what was loaded
     * since is not brought back, nor is a name of no page: home is on display then.
     */
    void restore(String section, List<String> below) {
        if (!PageReturn.to(section)) return;
        open(section);
        if (below != null) for (String page : below) if (PageReturn.to(page)) under.add(page);
    }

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

    /** The connected wallet whose page is the section on display (with or without a coin over it); null for any other. */
    String wallet() {
        return PageRoute.walletOf(selectedSection);
    }

    /** The kind of wallet that the page on display connects; null for any other page. */
    Wallet connecting() {
        return PageRoute.connectOf(selectedSection);
    }

    /** The page of an exchange, of a connected wallet, or one that connects a wallet. */
    private boolean account() {
        return exchange() != null || wallet() != null || connecting() != null;
    }

    /** A page reached from the portfolio, so the «Портфель» tab stays lit under it. */
    boolean underPortfolio() {
        return assetHistoryCoin != null || "history".equals(selectedSection) || "today".equals(selectedSection)
                || "insights".equals(selectedSection) || "exchanges".equals(selectedSection)
                || "other".equals(selectedSection) || staking() || collectibles() || unlocks() || sections()
                || account();
    }

    /** «Разделы». */
    private boolean sections() {
        return SectionsScreen.PAGE.equals(selectedSection);
    }

    /** «Стейкинг», or the history of the rewards over it. */
    private boolean staking() {
        return "staking".equals(selectedSection) || "rewards".equals(selectedSection);
    }

    /** «NFT», those put apart, or the page of one of them. */
    private boolean collectibles() {
        return isNftList(selectedSection) || "nft".equals(selectedSection);
    }

    /** «Разлоки токенов», or the schedule of one coin. */
    boolean unlocks() {
        return "unlocks".equals(selectedSection) || "unlock".equals(selectedSection);
    }

    /** A page that Back leads to where it was left, though it is no bottom tab: a list that its rows open pages of. */
    private static boolean keepsPlace(String section) {
        return isNftList(section) || "unlocks".equals(section);
    }

    private static boolean isNftList(String section) {
        return "nfts".equals(section) || "nfts_apart".equals(section);
    }

    /** A page reached from the settings, so the «Настройки» tab stays lit under it. */
    boolean underSettings() {
        return showing("security");
    }

    /** A page with a back header: no search or actions in its brand row. */
    boolean subpage() {
        return "today".equals(selectedSection) || "insights".equals(selectedSection)
                || "exchanges".equals(selectedSection) || "other".equals(selectedSection)
                || staking() || collectibles() || unlocks() || sections() || "security".equals(selectedSection)
                || account();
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
     * The kind of page on display, for the statistics of use: the section, «coin», «coin_history», «exchange»,
     * «wallet» or «connect_wallet»; never which coin, exchange or wallet.
     */
    String screenName() {
        if (assetHistoryCoin != null) return "coin_history";
        if (selectedCoinId != null) return "coin";
        if (wallet() != null) return "wallet";
        if (connecting() != null) return "connect_wallet";
        return exchange() != null ? "exchange" : selectedSection;
    }

    /** The page to draw is the one drawn last. */
    boolean samePage() {
        return route().equals(lastRenderedRoute);
    }

    /**
     * The page drawn last was one whose place is kept: a bottom tab, a list of collectibles or the calendar of
     * unlocks; its name, or null. A coin's page or history is not a tab.
     */
    String renderedTab() {
        return BottomBar.isTab(lastRenderedRoute) || keepsPlace(lastRenderedRoute) ? lastRenderedRoute : null;
    }

    /** The page to draw goes back to where it was left: a bottom tab, or a list that Back leads to from an item. */
    boolean returns() {
        return mainTab() || noCoin() && keepsPlace(selectedSection) && (samePage() || backwardMotion);
    }

    /** A list of collectibles is on display. */
    boolean nftList() {
        return noCoin() && isNftList(selectedSection);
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
        under.clear();
    }

    /** Opens [section] over the page on display: Back returns to that page. */
    void openOver(String section) {
        if (section.equals(selectedSection) && noCoin()) return;
        List<String> below = home() ? new ArrayList<>() : new ArrayList<>(under);
        if (!home()) below.add(noCoin() ? selectedSection : PageRoute.of(null, selectedCoinId, null));
        open(section);
        under.addAll(below);
    }

    /** Opens [section] in place of the page on display: Back goes where it went from that page. */
    void replace(String section) {
        List<String> below = new ArrayList<>(under);
        open(section);
        under.addAll(below);
    }

    /** A tap on a bottom tab; false when it is not a tab or already on display. */
    boolean tab(String section) {
        if (!BottomBar.isTab(section)) return false;
        if (noCoin() && section.equals(selectedSection)) return false;
        open(section);
        return true;
    }

    /**
     * Opens the page of [coin]; true when another coin was on display before. Opened from the page of an exchange or of
     * a wallet, the coin is over that page ([back]).
     */
    boolean openCoin(String coin) {
        if (noCoin()) {
            if (exchange() != null || wallet() != null) under.add(selectedSection);
            else under.clear();
        }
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
        return assetHistoryCoin == null && selectedCoinId != null && !under.isEmpty()
                && PageRoute.exchangeOf(under.get(under.size() - 1)) != null;
    }

    /**
     * One step back: from a coin's history to its page, from a page opened over another one to that one, from anything
     * else to the home list.
     */
    void back() {
        backwardMotion = true;
        String history = assetHistoryCoin;
        List<String> below = history == null ? new ArrayList<>(under) : new ArrayList<>();
        String page = below.isEmpty() ? "portfolio" : below.remove(below.size() - 1);
        String coin = PageReturn.coin(page);
        open(coin == null ? page : "portfolio");
        under.addAll(below);
        selectedCoinId = coin == null ? history : coin;
    }
}
