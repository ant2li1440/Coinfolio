package com.coinfolio.portfolio;

import android.app.Activity;
import android.graphics.Rect;

import com.coinfolio.portfolio.data.Exchanges;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.KitColors;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitFieldWords;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitPages;
import com.coinfolio.portfolio.ui.kit.LedgerLine;
import com.coinfolio.portfolio.ui.kit.PageAction;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.portfolio.AssetsHeading;
import com.coinfolio.portfolio.ui.portfolio.AssetsHeadingActions;
import com.coinfolio.portfolio.ui.portfolio.AssetsHeadingLook;
import com.coinfolio.portfolio.ui.portfolio.HomeExchanges;
import com.coinfolio.portfolio.ui.portfolio.HomeExchangesLook;
import com.coinfolio.portfolio.ui.portfolio.HomeSections;
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel;
import com.coinfolio.portfolio.ui.portfolio.SectionRow;

import java.util.ArrayList;
import java.util.List;

/**
 * The home page: the picture header with the balance, today's move, other assets, then one of two lists, chosen by
 * the tabs over them. «Активы»: the asset list (the portfolio's coins and what its exchanges hold) with its search
 * and sort, and below the rows the closed other assets and the connected wallets. «Биржи»: the connected
 * exchanges, each opening its own page, and the way to where exchanges are connected.
 * Drawn by Compose, as parts of a page: one Compose view, or, for a long portfolio's «Активы», the frame's list
 * of rows with the parts on top. Keeps what is typed in the search and its cursor, so a rebuild shows
 * the field as it was.
 */
final class HomePage {
    static final String PRIVATE_VALUE = "••••";

    interface Host {
        HomeSummary summary();
        OtherAssetsScreen others();
        PortfolioViewModel model();
        PortfolioRows rows();
        boolean ledgerReady();
        /** The ledger has purchases or balance operations. */
        boolean hasRecords();
        boolean amountsHidden();
        /** A list of choices (a title, its rows and a button), drawn by Compose (AccountDialogs.question). */
        KitDialog.Builder question();
        /** The list the rows went into, or null when they are parts of the page. */
        RowsList list();
        /** The padding the page's column has round its parts, in pixels. */
        Rect padding();
        /** Analytics are prepared in the background while the home page is read. */
        void warmAnalytics();
        /** A row per connected wallet, as WalletsScreen.homeRows has it, opening the wallet's page. */
        List<SectionRow> wallets();
        /** Opens the page of [exchange]: what it holds. */
        void openExchange(String exchange);
        /** The row «Стейкинг», with what earns in the open portfolio; null, as by default, when nothing does. */
        default PagePart staking() {
            return null;
        }
        /** The row «NFT»; null, as by default, when no wallet can have any that the app reads. */
        default PagePart nfts() {
            return null;
        }
        /** The row «Разлоки токенов»; null, as by default, when the calendar has none of the portfolio's coins. */
        default PagePart unlocks() {
            return null;
        }
        /** Whether the user leaves [section] on the home page («Разделы»); by default they do. */
        default boolean shows(HomeSection section) {
            return true;
        }
        /** «Все разделы», the link to «Разделы»; null, as by default, where there is no such page. */
        default PagePart allSections() {
            return null;
        }
        /** Opens «Биржи», where exchanges are connected and disconnected. */
        void openExchangeSettings();
        /** Reads anew the balances of the connected exchanges that were read long ago, or never. */
        void refreshExchanges();
        /**
         * What the list of the exchanges says of the portfolio [exchange] is counted in when that is not the open
         * one («портфель «…»»); null, as by default, when it is counted in the open one.
         */
        default String otherBookNote(String exchange) {
            return null;
        }
        /** As [refreshExchanges], for the exchanges counted in the open portfolio alone; by default none is. */
        default void refreshCountedExchanges() {}
        void render();
    }

    /** The tabs are 12dp under what is over them; under a long portfolio's list its sections keep 12dp below them. */
    private static final int HEADING_TOP = 12;
    private static final int FOOTER_BOTTOM = 12;

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;
    /** What is typed in the search and where its cursor is, across rebuilds; null until it is first shown. */
    private KitFieldState search;
    private boolean searchFocused;
    /** The page's top has a picture over the column's margins: then the page's parts are not cut at their edges. */
    private boolean pictured;

    HomePage(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
    }

    /** Before the screen is rebuilt: remembers whether the search had the cursor (its place is in [search]). */
    void beforeRender() {
        searchFocused = search != null && search.getHasCursor();
    }

    /** After the rebuild: the new search field, if there is one, gets the cursor back where it was. */
    void afterRender() {
        if (searchFocused && !host.model().getExchangesShown()) search.takeCursor();
    }

    /** The search was just shown: it takes the cursor. */
    void focusSearch() {
        if (host.model().getSearchVisible() && search != null) search.takeCursor();
    }

    void toggleSearch() {
        host.model().toggleSearch();
        host.render();
        focusSearch();
    }

    /**
     * The page's [parts]: the top, the figures, today's card, other assets and the tabs; then, under «Активы», the
     * search and the rows, and under them «Проданные монеты» and «Адреса» (under a long portfolio's list, as its
     * footer); under «Биржи», the connected exchanges.
     */
    void addTo(List<PagePart> parts) {
        addTop(parts);
        // The value chart lives in Аналитика; the home page stays light and quick.
        if (host.ledgerReady() && host.hasRecords()) host.summary().addToday(parts, cutsParts());
        // With no record there is no such card; the widget is still told what the portfolio's exchanges hold.
        if (host.ledgerReady() && !host.hasRecords()) host.summary().publishExchangesAlone();
        addSections(parts);
        addHeading(parts);
        host.warmAnalytics();
        if (host.model().getExchangesShown()) {
            addExchanges(parts);
            return;
        }
        if (host.model().getSearchShown()) addSearch(parts);
        // The coins show what the portfolio's exchanges hold: what was read long ago is read anew.
        if (host.ledgerReady()) host.refreshCountedExchanges();
        host.rows().addTo(parts);
        // Sections after the assets, as one part: below the rows, also when a long portfolio uses a list.
        PagePart footer = HomeSections.part(host.others().closed(), wallets(),
                KitColors.from(kit.palette), kit.motion().getAsBoolean());
        RowsList list = host.list();
        if (list != null) {
            Rect column = host.padding();
            list.addFooter(KitPages.padded(footer, new Rect(column.left, 0, column.right, kit.dp(FOOTER_BOTTOM))));
        } else {
            parts.add(footer);
        }
    }

    /** The rows of the sections with something to show that the user leaves here, and the way to all the sections. */
    private void addSections(List<PagePart> parts) {
        int above = parts.size();
        for (HomeSection section : HomeSection.values()) {
            PagePart row = host.shows(section) ? row(section) : null;
            if (row != null) parts.add(row);
        }
        boolean used = host.ledgerReady() && (host.hasRecords() || parts.size() > above);
        PagePart all = used ? host.allSections() : null;
        if (all != null) parts.add(all);
    }

    /** The row of [section]; null when it has nothing to show. */
    private PagePart row(HomeSection section) {
        switch (section) {
            case OTHER: return host.others().entry();
            case STAKING: return host.staking();
            case NFT: return host.nfts();
            default: return host.ledgerReady() ? host.unlocks() : null;
        }
    }

    /**
     * Whether the page's parts are cut at their edges, as the column of Views cut its Views: not when the top's
     * picture reaches over the column's margins (the column let its Views draw past their edges).
     */
    boolean cutsParts() {
        return !pictured;
    }

    /**
     * The header at the top of [parts]: the brand and the portfolio's value over the full-width picture; then the
     * three figures under it.
     */
    void addTop(List<PagePart> parts) {
        // A full-width picture behind the header (the user's artworks, one set per theme).
        HeroArt.Hero art = HeroArt.pick(activity, kit.palette.dark);
        pictured = art != null;
        host.summary().addTop(parts, host.padding(), art);
    }

    /**
     * The tabs «Активы» and «Биржи», 12dp under what is over them, with the search and sort buttons while the coins
     * are shown.
     */
    void addHeading(List<PagePart> parts) {
        AssetsHeadingLook look = new AssetsHeadingLook(kit.ink, kit.muted, kit.accent, kit.iconLook("search"),
                kit.iconLook("filter"));
        AssetsHeadingActions actions = new AssetsHeadingActions(this::toggleSearch, this::showSort, this::showList);
        PagePart heading = AssetsHeading.part(look, actions, kit.motion(), host.model().getExchangesShown());
        parts.add(KitPages.spaced(heading, HEADING_TOP, 0));
    }

    /** A tap on a tab: [list] is shown, the coins ([AssetsHeading.ASSETS]) or the exchanges. */
    private void showList(int list) {
        boolean exchanges = list == AssetsHeading.EXCHANGES;
        if (exchanges == host.model().getExchangesShown()) return;
        host.model().setExchangesShown(exchanges);
        host.render();
    }

    /**
     * «Биржи»: a row for each exchange counted in the open portfolio, which opens its page; apart under them, the
     * exchanges counted in other portfolios; then the button to where exchanges are connected. With none connected,
     * or none counted here, a note that says so; while the ledger loads, as the coins say it. Showing the list reads
     * anew the balances read long ago.
     */
    private void addExchanges(List<PagePart> parts) {
        KitColors colors = KitColors.from(kit.palette);
        if (!host.ledgerReady()) {
            String note = text(R.string.loading_portfolio);
            parts.add(HomeExchanges.part(new HomeExchangesLook(new ArrayList<>(), note, null), colors, kit.motion()));
            return;
        }
        host.refreshExchanges();
        List<SectionRow> rows = new ArrayList<>();
        List<SectionRow> others = new ArrayList<>();
        exchanges(rows, others);
        boolean none = rows.isEmpty() && others.isEmpty();
        ButtonLabel label = new ButtonLabel(
                text(none ? R.string.connect_an_exchange : R.string.exchange_settings), null);
        PageAction settings = new PageAction(label, kit.pageButtonLook(0), true, host::openExchangeSettings);
        String note = none ? text(R.string.no_exchanges_connected)
                : rows.isEmpty() ? text(R.string.no_exchanges_in_book) : null;
        HomeExchangesLook look = new HomeExchangesLook(rows, note, settings, others,
                others.isEmpty() ? null : text(R.string.exchanges_of_other_books));
        parts.add(HomeExchanges.part(look, colors, kit.motion()));
    }

    private void showSort() {
        boolean byRank = PortfolioAnalytics.SORT_RANK.equals(host.model().getSort());
        String[] orders = {text(R.string.by_share), text(R.string.by_rank)};
        host.question().setTitle(text(R.string.sort_assets))
                .setSingleChoiceItems(orders, byRank ? 1 : 0, (dialog, index) -> {
                    dialog.dismiss();
                    host.rows().selectSort(index == 0 ? PortfolioAnalytics.SORT_SHARE : PortfolioAnalytics.SORT_RANK);
                })
                .setNegativeButton(text(R.string.close), null).show();
    }

    /**
     * «Найти в портфеле» and the field under it, laid out as a form's field, 10dp above the rows. The field shows
     * the query; once it is another (the search was closed, or the account changed) it starts again from it.
     */
    private void addSearch(List<PagePart> parts) {
        String query = host.model().getQuery();
        if (search == null || !search.getText().equals(query)) search = new KitFieldState(query, this::searched);
        // The field's hint and what a screen reader calls it.
        KitFieldWords words = new KitFieldWords(text(R.string.name_or_ticker), text(R.string.search_by_name_or_ticker));
        parts.add(kit.fieldPart(text(R.string.find_in_portfolio), search, words, KitKeyboard.TEXT));
    }

    /** What is typed in the search filters the rows at once. */
    private void searched(String query) {
        host.model().setQuery(query);
        host.rows().refresh();
    }

    /**
     * One row per connected exchange, which opens the page of that exchange: into [rows] the exchanges counted in the
     * open portfolio, each with its last known total; into [others] those counted in another, each with that
     * portfolio and no amount, as none of it is this portfolio's.
     */
    private void exchanges(List<SectionRow> rows, List<SectionRow> others) {
        for (String exchange : Exchanges.ALL) {
            if (!Exchanges.connected(activity, exchange)) continue;
            String title = Exchanges.title(exchange);
            String other = host.otherBookNote(exchange);
            if (other != null) {
                LedgerLine line = new LedgerLine(title, other, "", "", kit.muted, title + ": " + other);
                others.add(new SectionRow(line, () -> host.openExchange(exchange),
                        BrandLogos.exchange(exchange)));
                continue;
            }
            Exchanges.Snapshot snap = Exchanges.last(activity, exchange);
            String amount = snap == null ? "—" : host.amountsHidden() ? PRIVATE_VALUE : Formats.money(snap.getTotal());
            String when = snap == null ? text(R.string.not_loaded_yet)
                    : Texts.get(activity, R.string.updated_at, ExchangesScreen.clock(snap.getAt()));
            LedgerLine line = new LedgerLine(title, when, amount, "", kit.ink, title + ": " + amount + ". " + when);
            rows.add(new SectionRow(line, () -> host.openExchange(exchange), BrandLogos.exchange(exchange)));
        }
    }

    /**
     * One row per connected wallet with what it was worth when last read; none until the ledger is ready, as the
     * exchanges. Those counted in the open portfolio are in its value too.
     */
    private List<SectionRow> wallets() {
        return host.ledgerReady() ? host.wallets() : new ArrayList<>();
    }

    /** The app's text [id] in the language it shows ([Texts]). */
    private String text(int id) {
        return Texts.get(activity, id);
    }
}
