package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.coinfolio.portfolio.domain.BalanceHistory;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel;
import com.coinfolio.portfolio.ui.portfolio.Sparklines;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;

/**
 * The asset rows of the home page: coin, price, value and result, a 30-day sparkline on wide
 * screens. Rows enter one after another the first time, and slide to their new place when the
 * sort changes. A long portfolio is shown by the activity's ListView instead of a plain column.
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
        ListView list();
        /** Shows [count] rows made by [makeRow] in the list, creating it on first use. */
        void showRows(int count, IntFunction<View> makeRow);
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
    /** With [LARGE_TYPE], the weight of the value and result against the coin's 1: three fifths of the row. */
    private static final float VALUES_SHARE = 1.5f;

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
        IntFunction<View> makeRow = index -> row(filtered.get(index), index + 1, index + 1 < filtered.size());
        if (snapshot.rows.size() > 12 || host.list() != null) host.showRows(filtered.size(), makeRow);
        else for (int index = 0; index < filtered.size(); index++) rows.addView(makeRow.apply(index));
        if (!filtered.isEmpty() && (firstHomeRows || !positionsBeforeSort.isEmpty())) animate();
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
                if (index == 7) break;
            }
        });
    }

    /** The rows now on screen, top first. */
    private List<View> visible() {
        List<View> result = new ArrayList<>();
        ListView list = host.list();
        ViewGroup parent = list == null ? rows : list;
        if (parent == null) return result;
        android.graphics.Rect visible = new android.graphics.Rect();
        for (int i = 0; i < parent.getChildCount(); i++) {
            View row = parent.getChildAt(i);
            if (row instanceof FrameLayout && ((FrameLayout) row).getChildCount() == 1)
                row = ((FrameLayout) row).getChildAt(0);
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

    /** One asset row; [count] is its position for the screen reader. */
    View row(PortfolioAnalytics.Row row, int count, boolean drawDivider) {
        Portfolio.Asset definition = host.asset(row.coin);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf((kit.accent & 0x00ffffff) | 0x21000000), null,
                new ColorDrawable(Color.WHITE)));

        LinearLayout line = kit.horizontal();
        line.setMinimumHeight(dp(48));
        line.setPadding(dp(2), 0, dp(2), 0);
        line.addView(kit.coinIcon(definition, 32));
        LinearLayout identity = identity(definition);
        line.addView(identity, new LinearLayout.LayoutParams(0, -2, 1));
        Configuration screen = activity.getResources().getConfiguration();
        boolean largeType = screen.fontScale >= LARGE_TYPE;

        String formattedQuote = unitPrice(host.quotes().get(row.coin));
        TextView quote = kit.text(formattedQuote, 11, kit.muted, false);
        quote.setContentDescription("Цена одной " + definition.symbol + ": " + formattedQuote);
        if (largeType) {
            fitted(quote, 6, 11);
            quote.setGravity(Gravity.START);
            identity.addView(quote);
        } else {
            quote.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            quote.setPadding(dp(2), 0, dp(3), 0);
            line.addView(quote, new LinearLayout.LayoutParams(-2, -2));
        }

        LinearLayout values = new LinearLayout(activity);
        values.setOrientation(LinearLayout.VERTICAL);
        values.setGravity(Gravity.RIGHT);
        TextView total = kit.text(row.value == null ? "—" : money(row.value), 16, kit.ink, true);
        fitted(total, 9, 16);
        values.addView(total);
        int gain = row.profit == null ? kit.muted : row.profit < 0 ? kit.negative : kit.positive;
        TextView result = kit.text(signedMoney(row.profit) + " · " + signedPercent(row.profitPercent), 11, gain, true);
        fitted(result, 6, 11);
        values.addView(result);
        int valueWidth = screen.screenWidthDp < 360 ? 99 : 113;
        line.addView(values, largeType ? new LinearLayout.LayoutParams(0, -2, VALUES_SHARE)
                : new LinearLayout.LayoutParams(dp(valueWidth), -2));
        box.addView(line);

        if (!hidden() && screen.screenWidthDp >= 425 && screen.fontScale <= 1.15f) {
            BalanceRecorder.AssetHistoryState history = host.history(row.coin);
            if (history != null && sparklineAvailable(history.records))
                line.addView(Sparklines.sparklineView(activity, history.records), 2,
                        new LinearLayout.LayoutParams(dp(42), dp(24)));
        }
        if (!row.holding.balanceValid) kit.addNote(box, "Проверьте остаток", 11, kit.negative);
        if (drawDivider) {
            View divider = new View(activity);
            divider.setBackgroundColor((kit.muted & 0x00ffffff) | (kit.palette.dark ? 0x33000000 : 0x26000000));
            divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            box.addView(divider, new LinearLayout.LayoutParams(-1, 1));
        }

        box.setTag(R.id.aurora_coin_row, row.coin);
        motion.press(box);
        box.setOnClickListener(v -> host.openAsset(row.coin));
        box.setFocusable(true);
        box.setContentDescription("Позиция " + count + ". " + definition.name + ", " + definition.symbol
                + ". Стоимость " + (row.value == null ? "недоступна" : money(row.value))
                + ". Результат " + signedMoney(row.profit) + ". Открыть актив");
        return box;
    }

    /** Ticker over the coin's name, both cut with an ellipsis. */
    private LinearLayout identity(Portfolio.Asset definition) {
        LinearLayout identity = new LinearLayout(activity);
        identity.setOrientation(LinearLayout.VERTICAL);
        identity.setPadding(dp(8), 0, dp(4), 0);
        TextView ticker = kit.text(definition.symbol, 15, kit.ink, true);
        ticker.setSingleLine(true);
        ticker.setEllipsize(android.text.TextUtils.TruncateAt.END);
        identity.addView(ticker);
        TextView name = kit.text(definition.name, 11, kit.muted, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        identity.addView(name);
        return identity;
    }

    /**
     * An amount on one line at the right of its column: too long for it, smaller, from [largest] down to [smallest]
     * sp (an amount cut short would read as another), and cut with an ellipsis only when even that is too long. One
     * line, not setSingleLine: a single-line TextView scrolls sideways, and its auto-size then only fits the height.
     */
    private static void fitted(TextView text, int smallest, int largest) {
        text.setGravity(Gravity.RIGHT);
        text.setMaxLines(1);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.setAutoSizeTextTypeUniformWithConfiguration(smallest, largest, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    }
}
