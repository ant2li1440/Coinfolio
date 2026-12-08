package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ListView;

import com.coinfolio.portfolio.data.Exchanges;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.kit.KitColors;
import com.coinfolio.portfolio.ui.kit.KitFieldLook;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.LedgerLine;
import com.coinfolio.portfolio.ui.portfolio.AssetsHeading;
import com.coinfolio.portfolio.ui.portfolio.AssetsHeadingActions;
import com.coinfolio.portfolio.ui.portfolio.AssetsHeadingLook;
import com.coinfolio.portfolio.ui.portfolio.HomeSearch;
import com.coinfolio.portfolio.ui.portfolio.HomeSearchLook;
import com.coinfolio.portfolio.ui.portfolio.HomeSections;
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel;
import com.coinfolio.portfolio.ui.portfolio.SectionRow;

import java.util.ArrayList;
import java.util.List;

/**
 * The home page: the picture header with the balance, today's move, other assets, the asset list
 * with its search and sort, and below the rows the closed other assets and the connected exchanges.
 * Keeps what is typed in the search and its cursor, so a rebuild shows the field as it was.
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
        AlertDialog.Builder dialog();
        /** The list the rows went into, or null when they are in the page's column. */
        ListView list();
        /** Analytics are prepared in the background while the home page is read. */
        void warmAnalytics();
        void openExchanges();
        void render();
    }

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;
    /** What is typed in the search and where its cursor is, across rebuilds; null until it is first shown. */
    private KitFieldState search;
    private boolean searchFocused;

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
        if (searchFocused) search.takeCursor();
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

    void render(LinearLayout content) {
        addTop(content);
        // The value chart lives in Аналитика; the home page stays light and quick.
        if (host.ledgerReady() && host.hasRecords()) host.summary().addToday(content);
        host.others().renderEntry(content);
        addHeading(content);
        if (host.model().getSearchShown()) addSearch(content);
        host.rows().addTo(content);
        // Sections after the assets: below the rows, also when a long portfolio uses a ListView.
        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.VERTICAL);
        host.others().renderClosed(footer);
        addExchanges(footer);
        host.warmAnalytics();
        ListView list = host.list();
        if (list != null) {
            footer.setPadding(content.getPaddingLeft(), 0, content.getPaddingRight(), kit.dp(12));
            I18n.translateTree(footer);
            list.addFooterView(footer, null, false);
        } else {
            content.addView(footer);
        }
    }

    /**
     * The header at the top of [content]: the brand and the portfolio's value over the full-width picture; then the
     * three figures under it.
     */
    void addTop(LinearLayout content) {
        // A full-width picture behind the header (the user's artworks, one set per theme).
        HeroArt.Hero art = HeroArt.pick(activity, kit.palette.dark);
        if (art != null) {
            // The header reaches over the column's margins to draw it: the column must not cut it there.
            content.setClipToPadding(false);
            // As before the header was one view: the sync line follows whether the column cuts its Views.
            content.setClipChildren(false);
        }
        host.summary().addTop(content, content, art);
    }

    /** «Активы» with the search and sort buttons. */
    void addHeading(LinearLayout content) {
        AssetsHeadingLook look = new AssetsHeadingLook(kit.ink, kit.iconLook("search"), kit.iconLook("filter"));
        View heading = AssetsHeading.view(activity, look, new AssetsHeadingActions(this::toggleSearch, this::showSort),
                kit.motion());
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = kit.dp(12);
        content.addView(heading, size);
    }

    private void showSort() {
        boolean byRank = PortfolioAnalytics.SORT_RANK.equals(host.model().getSort());
        host.dialog().setTitle("Сортировка активов")
                .setSingleChoiceItems(new String[]{"По доле ↓", "По рейтингу ↑"}, byRank ? 1 : 0, (dialog, index) -> {
                    dialog.dismiss();
                    host.rows().selectSort(index == 0 ? PortfolioAnalytics.SORT_SHARE : PortfolioAnalytics.SORT_RANK);
                })
                .setNegativeButton("Закрыть", null).show();
    }

    /**
     * «Найти в портфеле» and the field under it, as ViewKit.input made them, 10dp above the rows. The field shows
     * the query; once it is another (the search was closed, or the account changed) it starts again from it.
     */
    private void addSearch(LinearLayout content) {
        String query = host.model().getQuery();
        if (search == null || !search.getText().equals(query)) search = new KitFieldState(query, this::searched);
        AuroraTheme.Palette palette = kit.palette;
        KitFieldLook field = new KitFieldLook(kit.ink, kit.muted, kit.accent,
                kit.interactiveSurface(palette.raised, palette.raised, kit.line));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = kit.dp(10);
        content.addView(HomeSearch.view(activity, new HomeSearchLook(kit.muted, field), search), lp);
    }

    /** What is typed in the search filters the rows at once. */
    private void searched(String query) {
        host.model().setQuery(query);
        host.rows().refresh();
    }

    /** One row per connected exchange with its last known total; nothing until the ledger is ready. */
    private void addExchanges(LinearLayout footer) {
        if (!host.ledgerReady()) return;
        List<String> shown = new ArrayList<>();
        for (String exchange : Exchanges.ALL) if (Exchanges.connected(activity, exchange)) shown.add(exchange);
        if (shown.isEmpty()) return;
        List<SectionRow> rows = new ArrayList<>();
        for (String exchange : shown) {
            Exchanges.Snapshot snap = Exchanges.last(activity, exchange);
            String amount = snap == null ? "—" : host.amountsHidden() ? PRIVATE_VALUE : Formats.money(snap.getTotal());
            String when = snap == null ? I18n.t("ещё не загружено", "not loaded yet")
                    : I18n.t("обновлено ", "updated ") + ExchangesScreen.clock(snap.getAt());
            String title = Exchanges.title(exchange);
            LedgerLine line = new LedgerLine(title, when, amount, "", kit.ink, title + ": " + amount + ". " + when);
            rows.add(new SectionRow(line, host::openExchanges));
        }
        footer.addView(HomeSections.exchanges(activity, rows, KitColors.from(kit.palette), kit.motion().getAsBoolean()),
                new LinearLayout.LayoutParams(-1, -2));
    }
}
