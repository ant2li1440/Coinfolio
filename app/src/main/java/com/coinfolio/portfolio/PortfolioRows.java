package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.res.Configuration;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.coinfolio.portfolio.domain.BalanceHistory;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.kit.DrawnRow;
import com.coinfolio.portfolio.ui.kit.KitCoinSignLook;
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
 * sort changes. A long portfolio is shown by the frame's list of rows instead of a plain column.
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
        /** The current screen; a later screen stops a pending row animation. */
        View screenRoot();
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
    private LinearLayout rows;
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

    /** The screen is rebuilt: the previous column is gone. */
    void forget() {
        rows = null;
    }

    /** Adds the column of rows to [content] and fills it. */
    void addTo(LinearLayout content) {
        rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        content.addView(rows);
        refresh();
    }

    /** Fills the column again, e.g. while the search query is typed. */
    void refresh() {
        if (rows == null) return;
        rows.removeAllViews();
        if (!host.ledgerReady()) {
            kit.addNote(rows, "Загружаем портфель…", 14, kit.muted);
            return;
        }
        PortfolioAnalytics.Snapshot snapshot;
        try {
            snapshot = host.snapshot();
        } catch (IllegalArgumentException ex) {
            kit.addNote(rows, host.privateMessage(ex.getMessage()), 14, kit.negative);
            return;
        }
        PortfolioViewModel model = host.model();
        List<PortfolioAnalytics.Row> filtered = model.rows(snapshot, host::asset);
        if (filtered.isEmpty())
            kit.addNote(rows, PortfolioViewModel.emptyMessage(model.getQuery()), 16, kit.muted);
        boolean moves = !filtered.isEmpty() && (firstHomeRows || !positionsBeforeSort.isEmpty());
        if (snapshot.rows.size() > 12 || host.list() != null) {
            Function<String, CoinRowArrival> arrival = moves ? arrivals() : coin -> null;
            host.showRows(filtered.size(),
                    index -> drawn(filtered.get(index), index + 1, index + 1 < filtered.size(), arrival));
        } else {
            for (int index = 0; index < filtered.size(); index++)
                rows.addView(row(filtered.get(index), index + 1, index + 1 < filtered.size()));
            if (moves) animate();
        }
    }

    /**
     * How the rows of the list come on screen, as [animate] moves the column's rows: the first rows enter one by one;
     * after a new sort each row on screen slides from its old place. Rows placed in the first frame move, and only
     * while the screen is the same and still.
     */
    private Function<String, CoinRowArrival> arrivals() {
        boolean first = firstHomeRows;
        Map<String, Integer> prior = positionsBeforeSort;
        positionsBeforeSort = Collections.emptyMap();
        firstHomeRows = false;
        View root = host.screenRoot();
        if (root == null) return coin -> null;
        boolean[] fresh = {true};
        AuroraMotion.beforeDraw(root, () -> root.post(() -> fresh[0] = false));
        BooleanSupplier allowed = () -> fresh[0] && host.screenRoot() == root && motion.enabled() && host.scrollIdle();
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

    /** The first rows enter one by one; after a new sort each visible row slides from its old place. */
    private void animate() {
        boolean first = firstHomeRows;
        Map<String, Integer> prior = positionsBeforeSort;
        View root = host.screenRoot();
        positionsBeforeSort = Collections.emptyMap();
        firstHomeRows = false;
        if (motion.enabled()) AuroraMotion.beforeDraw(root, () -> {
            if (host.screenRoot() != root || !host.scrollIdle()) return;
            int index = 0;
            for (View row : visible()) {
                if (first) motion.row(row, index++);
                else {
                    Integer old = prior.get(row.getTag(R.id.aurora_coin_row));
                    if (old != null) {
                        int delta = old - screenY(row);
                        if (Math.abs(delta) <= dp(96)) motion.moveRow(row, delta);
                    }
                }
                if (index == ENTERING) break;
            }
        });
    }

    /** The rows now on screen, top first. */
    private List<View> visible() {
        List<View> result = new ArrayList<>();
        RowsList list = host.list();
        List<View> shown = list != null ? list.rowsShown() : new ArrayList<>();
        if (list == null && rows != null) {
            for (int i = 0; i < rows.getChildCount(); i++) {
                View row = rows.getChildAt(i);
                if (row instanceof FrameLayout && ((FrameLayout) row).getChildCount() == 1)
                    row = ((FrameLayout) row).getChildAt(0);
                shown.add(row);
            }
        }
        android.graphics.Rect visible = new android.graphics.Rect();
        for (View row : shown) {
            if (row.getTag(R.id.aurora_coin_row) != null && row.getGlobalVisibleRect(visible)) result.add(row);
        }
        return result;
    }

    private static int screenY(View row) {
        int[] at = new int[2];
        row.getLocationOnScreen(at);
        return at[1];
    }

    /** Sorts by [value]; the visible rows remember where they were so they can slide. */
    void selectSort(String value) {
        PortfolioViewModel model = host.model();
        if (value.equals(model.getSort())) return;
        if (motion.enabled() && host.scrollIdle()) {
            Map<String, Integer> positions = new HashMap<>();
            for (View row : visible()) positions.put((String) row.getTag(R.id.aurora_coin_row), screenY(row));
            RowsList list = host.list();
            if (list != null)
                for (Map.Entry<Object, Integer> row : list.drawnRowsOnScreen().entrySet())
                    positions.put((String) row.getKey(), row.getValue());
            positionsBeforeSort = positions;
        }
        model.setSort(value);
        host.render();
    }

    /** A sparkline needs records on at least two different days, and visible amounts. */
    private boolean sparklineAvailable(List<BalanceHistory.Record> records) {
        if (hidden() || records == null || records.size() < 2) return false;
        long first = records.get(0).at / 86400000L;
        for (BalanceHistory.Record record : records) if (record.at / 86400000L != first) return true;
        return false;
    }

    /** One asset row of the page's column, a View; [count] is its position for the screen reader. */
    View row(PortfolioAnalytics.Row row, int count, boolean drawDivider) {
        View box = CoinRow.view(activity, look(row, drawDivider), touch(row, count));
        box.setTag(R.id.aurora_coin_row, row.coin);
        return box;
    }

    /** One asset row of the list, drawn by it, coming on screen as [arrival] says for its coin. */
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
                "Цена одной " + definition.symbol + ": " + formattedQuote);
        CoinAmounts amounts = new CoinAmounts(row.value == null ? "—" : money(row.value),
                signedMoney(row.profit) + " · " + signedPercent(row.profitPercent),
                kit.ink, kit.muted, hidden() ? kit.muted : gain);
        KitCoinSignLook sign = new KitCoinSignLook(definition.id, definition.name, definition.glyph,
                kit.palette.raised, kit.accent, kit.logos());
        CoinLineLook line = new CoinLineLook(sign, names, amounts, sparkline, largeType,
                screen.screenWidthDp < 360 ? 99 : 113);
        Integer divider = drawDivider ? (kit.muted & 0x00ffffff) | (kit.palette.dark ? 0x33000000 : 0x26000000) : null;
        CoinFooter footer = new CoinFooter(row.holding.balanceValid ? null : "Проверьте остаток",
                kit.tone(kit.negative), divider);
        return new CoinRowLook(line, footer);
    }

    /** What the row does: a tap opens its coin; a screen reader hears it as the [count]th asset. */
    private CoinRowTouch touch(PortfolioAnalytics.Row row, int count) {
        Portfolio.Asset definition = host.asset(row.coin);
        String spoken = "Позиция " + count + ". " + definition.name + ", " + definition.symbol
                + ". Стоимость " + (row.value == null ? "недоступна" : money(row.value))
                + ". Результат " + signedMoney(row.profit) + ". Открыть актив";
        return new CoinRowTouch(spoken, kit.accent | 0xff000000, motion::enabled, () -> host.openAsset(row.coin));
    }
}
