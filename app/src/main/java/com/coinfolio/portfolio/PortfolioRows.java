package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.res.Configuration;
import android.view.View;

import com.coinfolio.portfolio.domain.BalanceHistory;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.kit.ChangingParts;
import com.coinfolio.portfolio.ui.kit.DrawnRow;
import com.coinfolio.portfolio.ui.kit.KitCoinSignLook;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.portfolio.CoinAmounts;
import com.coinfolio.portfolio.ui.portfolio.CoinFooter;
import com.coinfolio.portfolio.ui.portfolio.CoinLineLook;
import com.coinfolio.portfolio.ui.portfolio.CoinNames;
import com.coinfolio.portfolio.ui.portfolio.CoinRow;
import com.coinfolio.portfolio.ui.portfolio.CoinRowArrival;
import com.coinfolio.portfolio.ui.portfolio.CoinRowLook;
import com.coinfolio.portfolio.ui.portfolio.CoinRowTouch;
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * The asset rows of the home page: coin, price, value and result, a 30-day sparkline on wide
 * screens. Rows enter one after another the first time, and slide to their new place when the
 * sort changes. They are drawn by Compose: as a part of the page, or, for a long portfolio,
 * by the frame's list of rows.
 */
final class PortfolioRows {
    /** What the rows need from the activity. */
    interface Host {
        boolean amountsHidden();
        /** True when purchases, assets and operations are loaded without errors. */
        boolean ledgerReady();
        /** The portfolio figures; throws IllegalArgumentException when they cannot be calculated. */
        PortfolioAnalytics.Snapshot snapshot();
        PortfolioViewModel model();
        Portfolio.Asset asset(String coin);
        Map<String, Double> quotes();
        /** The coin's recorded balance history; null without an account. */
        BalanceRecorder.AssetHistoryState history(String coin);
        /** [message], or a neutral one while amounts are hidden. */
        String privateMessage(String message);
        /** The list that shows a long portfolio; null while the page scrolls as one column. */
        RowsList list();
        /** Shows [count] rows made by [makeRow] in the list, drawn by it, creating it on first use. */
        void showRows(int count, IntFunction<DrawnRow> makeRow);
        /**
         * Which page is shown: each render begins a new one, and a later page stops a pending row animation; 0
         * before the first, when rows do not move.
         */
        int screen();
        /** The list is not being scrolled. */
        boolean scrollIdle();
        void openAsset(String coin);
        void render();
    }

    static final String PRIVATE_VALUE = "••••";

    /**
     * From this size of the system's type (Android 14 offers 1.5, 1.8 and 2 times) the price goes under the coin's
     * name and the value and result take three fifths of the row: beside the price their column is too narrow for
     * them, and even at their smallest they would be cut.
     */
    static final float LARGE_TYPE = 1.5f;

    /** At most so many rows enter one after another; how far below its place each starts, in dp. */
    private static final int ENTERING = 7;
    private static final float ENTER_LIFT_DP = 5f;

    private final Activity activity;
    private final ViewKit kit;
    private final AuroraMotion motion;
    private final Host host;
    /** What the page shows where the rows go: a note, the rows, or nothing when the list shows them. */
    private ChangingParts rows;
    /** The rows drawn as a part of the page; null while there are none there. */
    private DrawnColumn column;
    private boolean firstHomeRows = true;
    private Map<String, Integer> positionsBeforeSort = Collections.emptyMap();

    PortfolioRows(Activity activity, ViewKit kit, AuroraMotion motion, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.motion = motion;
        this.host = host;
    }

    private int dp(int n) {
        return kit.dp(n);
    }

    private boolean hidden() {
        return host.amountsHidden();
    }

    private String money(double value) {
        return hidden() ? PRIVATE_VALUE : Formats.money(value);
    }

    private String signedMoney(Double value) {
        return hidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedMoney(value);
    }

    private String signedPercent(Double value) {
        return hidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedPercent(value);
    }

    private String unitPrice(Double quote) {
        return hidden() ? PRIVATE_VALUE : Formats.unitPrice(quote);
    }

    /** Another account: the rows enter again. */
    void reset() {
        firstHomeRows = true;
    }

    /** The screen is rebuilt: the previous rows are gone. */
    void forget() {
        rows = null;
        column = null;
    }

    /** Adds where the rows go to [parts] and fills it. */
    void addTo(List<PagePart> parts) {
        rows = new ChangingParts();
        parts.add(rows);
        refresh();
    }

    /** Fills where the rows go again, e.g. while the search query is typed. */
    void refresh() {
        if (rows == null) return;
        column = null;
        List<PagePart> shown = new ArrayList<>();
        fill(shown);
        rows.show(shown);
    }

    /** Puts in [shown] what the page shows where the rows go; the rows of a long portfolio go into the list. */
    private void fill(List<PagePart> shown) {
        if (!host.ledgerReady()) {
            shown.add(kit.notePart(Texts.get(activity, R.string.loading_portfolio), 14, kit.muted));
            return;
        }
        PortfolioAnalytics.Snapshot snapshot;
        try {
            snapshot = host.snapshot();
        } catch (IllegalArgumentException ex) {
            shown.add(kit.notePart(host.privateMessage(ex.getMessage()), 14, kit.negative));
            return;
        }
        PortfolioViewModel model = host.model();
        List<PortfolioAnalytics.Row> filtered = model.rows(snapshot, host::asset);
        if (filtered.isEmpty()) {
            String empty = Texts.get(activity, PortfolioViewModel.emptyMessage(model.getQuery()));
            shown.add(kit.notePart(empty, 16, kit.muted));
        }
        boolean moves = !filtered.isEmpty() && (firstHomeRows || !positionsBeforeSort.isEmpty());
        Function<String, CoinRowArrival> arrival = moves ? arrivals() : coin -> null;
        IntFunction<DrawnRow> make =
                index -> drawn(filtered.get(index), index + 1, index + 1 < filtered.size(), arrival);
        if (snapshot.rows.size() > 12 || host.list() != null) {
            host.showRows(filtered.size(), make);
        } else if (!filtered.isEmpty()) {
            List<DrawnRow> drawn = new ArrayList<>();
            for (int index = 0; index < filtered.size(); index++) drawn.add(make.apply(index));
            column = new DrawnColumn(drawn);
            shown.add(column);
        }
    }

    /**
     * How the rows come on screen: the first rows enter one by one; after a new sort each row on screen slides from
     * its old place. Rows placed in the first frame move, and only while the screen is the same and still.
     */
    private Function<String, CoinRowArrival> arrivals() {
        boolean first = firstHomeRows;
        Map<String, Integer> prior = positionsBeforeSort;
        positionsBeforeSort = Collections.emptyMap();
        firstHomeRows = false;
        int screen = host.screen();
        if (screen == 0) return coin -> null;
        boolean[] fresh = {true};
        View window = activity.getWindow().getDecorView();
        AuroraMotion.beforeDraw(window, () -> window.post(() -> fresh[0] = false));
        BooleanSupplier allowed = () -> fresh[0] && host.screen() == screen && motion.enabled() && host.scrollIdle();
        if (first) {
            int[] turn = {0};
            float lift = ENTER_LIFT_DP * activity.getResources().getDisplayMetrics().density;
            CoinRowArrival enter = CoinRowArrival.enter(() -> turn[0] < ENTERING ? turn[0]++ : -1, lift, allowed,
                    motion::moving);
            return coin -> enter;
        }
        return coin -> {
            Integer from = prior.get(coin);
            return from == null ? null : CoinRowArrival.slide(from, dp(96), allowed, motion::moving);
        };
    }

    /** Sorts by [value]; the visible rows remember where they were so they can slide. */
    void selectSort(String value) {
        PortfolioViewModel model = host.model();
        if (value.equals(model.getSort())) return;
        if (motion.enabled() && host.scrollIdle()) {
            Map<String, Integer> positions = new HashMap<>();
            RowsList list = host.list();
            if (column != null) addPositions(positions, column.rowsOnScreen());
            if (list != null) addPositions(positions, list.rowsOnScreen());
            positionsBeforeSort = positions;
        }
        model.setSort(value);
        host.render();
    }

    private static void addPositions(Map<String, Integer> positions, Map<Object, Integer> rows) {
        for (Map.Entry<Object, Integer> row : rows.entrySet()) positions.put((String) row.getKey(), row.getValue());
    }

    /** A sparkline needs records on at least two different days, and visible amounts. */
    private boolean sparklineAvailable(List<BalanceHistory.Record> records) {
        if (hidden() || records == null || records.size() < 2) return false;
        long first = records.get(0).at / 86400000L;
        for (BalanceHistory.Record record : records) if (record.at / 86400000L != first) return true;
        return false;
    }

    /** One asset row, drawn, coming on screen as [arrival] says; [count] is its place for a screen reader. */
    private DrawnRow drawn(PortfolioAnalytics.Row row, int count, boolean drawDivider,
            Function<String, CoinRowArrival> arrival) {
        return CoinRow.drawn(look(row, drawDivider), touch(row, count), row.coin, arrival.apply(row.coin));
    }

    /** What the row shows: its line and what is under it. */
    private CoinRowLook look(PortfolioAnalytics.Row row, boolean drawDivider) {
        Portfolio.Asset definition = host.asset(row.coin);
        Configuration screen = activity.getResources().getConfiguration();
        boolean largeType = screen.fontScale >= LARGE_TYPE;
        List<BalanceHistory.Record> sparkline = null;
        if (!hidden() && screen.screenWidthDp >= 425 && screen.fontScale <= 1.15f) {
            BalanceRecorder.AssetHistoryState history = host.history(row.coin);
            if (history != null && sparklineAvailable(history.records)) sparkline = history.records;
        }
        String formattedQuote = unitPrice(host.quotes().get(row.coin));
        int gain = row.profit == null ? kit.muted : row.profit < 0 ? kit.negative : kit.positive;
        CoinNames names = new CoinNames(definition.symbol, definition.name, formattedQuote,
                Texts.get(activity, R.string.unit_price_said, definition.symbol, formattedQuote));
        CoinAmounts amounts = new CoinAmounts(row.value == null ? "—" : money(row.value),
                signedMoney(row.profit) + " · " + signedPercent(row.profitPercent),
                kit.ink, kit.muted, hidden() ? kit.muted : gain);
        KitCoinSignLook sign = new KitCoinSignLook(definition.id, definition.name, definition.glyph,
                kit.palette.raised, kit.accent, kit.logos());
        CoinLineLook line = new CoinLineLook(sign, names, amounts, sparkline, largeType,
                screen.screenWidthDp < 360 ? 99 : 113);
        Integer divider = drawDivider ? (kit.muted & 0x00ffffff) | (kit.palette.dark ? 0x33000000 : 0x26000000) : null;
        String note = row.holding.balanceValid ? null : Texts.get(activity, R.string.check_balance);
        CoinFooter footer = new CoinFooter(note, kit.tone(kit.negative), divider);
        return new CoinRowLook(line, footer);
    }

    /** What the row does: a tap opens its coin; a screen reader hears it as the [count]th asset. */
    private CoinRowTouch touch(PortfolioAnalytics.Row row, int count) {
        Portfolio.Asset definition = host.asset(row.coin);
        String value = row.value == null ? Texts.get(activity, R.string.value_unavailable) : money(row.value);
        String spoken = Texts.get(activity, R.string.coin_row_said, count, definition.name, definition.symbol, value,
                signedMoney(row.profit));
        return new CoinRowTouch(spoken, kit.accent | 0xff000000, motion::enabled, () -> host.openAsset(row.coin));
    }
}
