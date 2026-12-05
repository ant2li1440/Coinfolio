package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;

import com.coinfolio.portfolio.data.Exchanges;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel;

import java.util.ArrayList;
import java.util.List;

/**
 * The home page: the picture header with the balance, today's move, other assets, the asset list
 * with its search and sort, and below the rows the closed other assets and the connected exchanges.
 * Keeps the search field, so a rebuild returns the cursor to where it was.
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
    private EditText search;
    private boolean searchFocused;
    private int searchCursor;

    HomePage(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
    }

    /** Before the screen is rebuilt: remembers whether the search had the cursor, and where. */
    void beforeRender() {
        searchFocused = search != null && search.hasFocus();
        searchCursor = search == null ? 0 : search.getSelectionStart();
        search = null;
    }

    /** After the rebuild: the new search field gets the cursor back. */
    void afterRender() {
        if (!searchFocused || search == null) return;
        search.requestFocus();
        search.setSelection(Math.max(0, Math.min(searchCursor, search.length())));
    }

    /** The search was just shown: it takes the cursor. */
    void focusSearch() {
        if (host.model().getSearchVisible() && search != null) search.requestFocus();
    }

    void toggleSearch() {
        host.model().toggleSearch();
        host.render();
        focusSearch();
    }

    void render(LinearLayout content) {
        LinearLayout foreground = new LinearLayout(activity);
        foreground.setOrientation(LinearLayout.VERTICAL);
        // A MATCH_PARENT landscape must never determine the scroll header's wrap-content height.
        FrameLayout hero = new FrameLayout(activity) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                foreground.measure(widthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int contentHeight = foreground.getMeasuredHeight();
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(contentHeight, MeasureSpec.EXACTLY));
            }
        };
        // A full-width picture behind the header (the user's artworks, one set per theme).
        HeroArt.Hero art = HeroArt.pick(activity, kit.palette.dark);
        if (art != null) {
            HeroArtView picture = new HeroArtView(activity, art, kit.palette.background);
            FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(-1, -1);
            // Edge to edge: undo the page's side padding.
            size.leftMargin = -content.getPaddingLeft();
            size.rightMargin = -content.getPaddingRight();
            size.topMargin = -content.getPaddingTop();
            hero.addView(picture, size);
            hero.setClipChildren(false);
            content.setClipChildren(false);
            content.setClipToPadding(false);
        }
        hero.addView(foreground, new FrameLayout.LayoutParams(-1, -2));
        content.addView(hero, new LinearLayout.LayoutParams(-1, -2));
        HomeSummary summary = host.summary();
        summary.addBrand(foreground);
        foreground.addView(new View(activity), new LinearLayout.LayoutParams(-1, kit.dp(14)));
        summary.addBalance(foreground, content);
        // The value chart lives in Аналитика; the home page stays light and quick.
        if (host.ledgerReady() && host.hasRecords()) summary.addToday(content);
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

    /** «Активы» with the search and sort buttons. */
    private void addHeading(LinearLayout content) {
        LinearLayout heading = kit.horizontal();
        heading.addView(kit.text("Активы", 19, kit.ink, false), new LinearLayout.LayoutParams(0, -2, 1));
        kit.addIcon(heading, "search", "Поиск в портфеле", this::toggleSearch);
        LinearLayout.LayoutParams filterSize = new LinearLayout.LayoutParams(kit.dp(48), kit.dp(48));
        filterSize.setMarginStart(kit.dp(8));
        heading.addView(kit.icon("filter", "Сортировка активов", this::showSort), filterSize);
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

    private void addSearch(LinearLayout content) {
        EditText field = kit.input(content, "Найти в портфеле", host.model().getQuery(), InputType.TYPE_CLASS_TEXT);
        search = field;
        field.setHint("Название или тикер");
        field.setContentDescription("Поиск по названию или тикеру актива");
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                host.model().setQuery(field.getText().toString());
                host.rows().refresh();
            }
        });
    }

    /** One row per connected exchange with its last known total; nothing until the ledger is ready. */
    private void addExchanges(LinearLayout footer) {
        if (!host.ledgerReady()) return;
        List<String> shown = new ArrayList<>();
        for (String exchange : Exchanges.ALL) if (Exchanges.connected(activity, exchange)) shown.add(exchange);
        if (shown.isEmpty()) return;
        LinearLayout heading = kit.horizontal();
        heading.addView(kit.text("Биржи", 19, kit.ink, false), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = kit.dp(22);
        footer.addView(heading, size);
        for (String exchange : shown) {
            Exchanges.Snapshot snap = Exchanges.last(activity, exchange);
            String amount = snap == null ? "—" : host.amountsHidden() ? PRIVATE_VALUE : Formats.money(snap.getTotal());
            String when = snap == null ? I18n.t("ещё не загружено", "not loaded yet")
                    : I18n.t("обновлено ", "updated ") + ExchangesScreen.clock(snap.getAt());
            kit.ledgerRow(footer, Exchanges.title(exchange), when, amount, "", kit.ink, host::openExchanges)
                    .setContentDescription(Exchanges.title(exchange) + ": " + amount + ". " + when);
        }
    }
}
