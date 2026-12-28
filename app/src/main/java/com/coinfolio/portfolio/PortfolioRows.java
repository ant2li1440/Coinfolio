package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.res.Configuration;
import android.view.View;

import com.coinfolio.portfolio.data.Exchanges;
import com.coinfolio.portfolio.domain.AssetLine;
import com.coinfolio.portfolio.domain.AssetList;
import com.coinfolio.portfolio.domain.BalanceHistory;
import com.coinfolio.portfolio.domain.ExchangeBalance;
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
 * What the portfolio's exchanges hold is among them: added to the row of the coin it is, with a note that says how
 * much of the row is theirs; or, for an asset the portfolio has no records of, a row of its own, with how much is
 * held where the result would be, as what was paid for it is not known.
 */
final class PortfolioRows {
    /** What the rows need from the activity. */
    interface Host {
        boolean amountsHidden();
        /** Whether percents are hidden with the amounts, or left (AmountPrivacy.percentsHidden). */
        default boolean percentsHidden() {
            return amountsHidden();
        }
        /** True when purchases, assets and operations are loaded without errors. */
        boolean ledgerReady();
        /** The portfolio figures; throws IllegalArgumentException when they cannot be calculated. */
        PortfolioAnalytics.Snapshot snapshot();
        /**
         * The portfolio's assets with what its exchanges hold; throws as [snapshot] does. By default the figures
         * alone: no exchange holds anything.
         */
        default AssetList assets() {
            return AssetList.of(snapshot(), Collections.emptyList(), ticker -> null, Collections.emptyMap());
        }
        PortfolioViewModel model();
        /** Whether what was paid for [coin] is in part the app's estimate (HeldRecords.estimates); not by default. */
        default boolean estimated(String coin) {
            return false;
        }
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
        /** Opens the page of [exchange]; by default nothing, as with no exchange. */
        default void openExchange(String exchange) {}
        /** A list of choices (a title, its rows and a button), drawn by Compose; by default none. */
        default KitDialog.Builder question() {
            return null;
        }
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
        return host.percentsHidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedPercent(value);
    }

    private String unitPrice(Double quote) {
        return hidden() ? PRIVATE_VALUE : Formats.unitPrice(quote);
    }

    /** «1,5 ETH», or the ticker alone after the hidden amount. */
    private String quantity(double value, String ticker) {
        return (hidden() ? PRIVATE_VALUE : Formats.quantity(value)) + " " + ticker;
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
        AssetList assets;
        try {
            assets = host.assets();
        } catch (IllegalArgumentException ex) {
            shown.add(kit.notePart(host.privateMessage(ex.getMessage()), 14, kit.negative));
            return;
        }
        PortfolioViewModel model = host.model();
        List<AssetLine> filtered = model.lines(assets, host::asset);
        if (filtered.isEmpty()) {
            String empty = Texts.get(activity, PortfolioViewModel.emptyMessage(model.getQuery()));
            shown.add(kit.notePart(empty, 16, kit.muted));
        }
        boolean moves = !filtered.isEmpty() && (firstHomeRows || !positionsBeforeSort.isEmpty());
        Function<String, CoinRowArrival> arrival = moves ? arrivals() : coin -> null;
        IntFunction<DrawnRow> make =
                index -> drawn(filtered.get(index), index + 1, index + 1 < filtered.size(), arrival);
        if (assets.getLines().size() > 12 || host.list() != null) {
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
    private DrawnRow drawn(AssetLine line, int count, boolean drawDivider, Function<String, CoinRowArrival> arrival) {
        String key = line.getKey();
        return CoinRow.drawn(look(line, drawDivider), touch(line, count), key, arrival.apply(key));
    }

    /**
     * Whether the row of [line] is the exchanges' alone: they hold the asset, and the portfolio has no records of
     * it, or records it as sold in full. Such a row shows how much is held in place of a result.
     */
    private static boolean heldAlone(AssetLine line) {
        return !line.getHeld().isEmpty() && (line.getRecorded() == null || line.getSoldOut());
    }

    /** «Binance · OKX»: the exchanges that hold [line]. */
    /** The first letter (or digit) of [ticker] as the sign of an asset without a logo; null for an empty one. */
    static String firstLetter(String ticker) {
        String trimmed = ticker == null ? "" : ticker.trim();
        return trimmed.isEmpty() ? null : trimmed.substring(0, trimmed.offsetByCodePoints(0, 1));
    }

    private String exchanges(AssetLine line, String between) {
        List<String> titles = new ArrayList<>();
        for (String exchange : line.getExchanges()) titles.add(Holders.title(activity, exchange));
        return String.join(between, titles);
    }

    /** What the row shows: its line and what is under it. */
    private CoinRowLook look(AssetLine line, boolean drawDivider) {
        PortfolioAnalytics.Row row = line.getRecorded();
        boolean alone = heldAlone(line);
        Portfolio.Asset definition = line.getCoin() == null ? null : host.asset(line.getCoin());
        String symbol = alone ? line.getTicker() : definition.symbol;
        Configuration screen = activity.getResources().getConfiguration();
        boolean largeType = screen.fontScale >= LARGE_TYPE;
        List<BalanceHistory.Record> sparkline = null;
        if (!alone && !hidden() && screen.screenWidthDp >= 425 && screen.fontScale <= 1.15f) {
            BalanceRecorder.AssetHistoryState history = host.history(row.coin);
            if (history != null && sparklineAvailable(history.records)) sparkline = history.records;
        }
        // An asset of the exchanges alone is priced as they price it: its value is counted from that.
        String formattedQuote = unitPrice(alone ? line.getHeldPrice() : host.quotes().get(row.coin));
        CoinNames names = new CoinNames(symbol, alone ? exchanges(line, " · ") : definition.name, formattedQuote,
                Texts.get(activity, R.string.unit_price_said, symbol, formattedQuote));
        String value = line.getValue() == null ? "—" : money(line.getValue());
        CoinAmounts amounts;
        if (alone) {
            amounts = new CoinAmounts(value, quantity(line.getHeldQuantity(), symbol), kit.ink, kit.muted, kit.muted);
        } else {
            int gain = row.profit == null ? kit.muted : row.profit < 0 ? kit.negative : kit.positive;
            amounts = new CoinAmounts(value, signedMoney(row.profit) + " · " + signedPercent(row.profitPercent),
                    kit.ink, kit.muted, host.percentsHidden() ? kit.muted : gain);
        }
        // An asset that is no coin the app knows: its logo is found by its ticker and the price its exchange gives;
        // until then, and when there is none, its sign is the ticker's first letter.
        if (definition == null) kit.logos().priced(line.getKey(), line.getHeldPrice());
        KitCoinSignLook sign = new KitCoinSignLook(line.getKey(), definition == null ? symbol : definition.name,
                definition == null ? firstLetter(symbol) : definition.glyph, kit.palette.raised, kit.accent,
                kit.logos());
        CoinLineLook look = new CoinLineLook(sign, names, amounts, sparkline, largeType,
                screen.screenWidthDp < 360 ? 99 : 113);
        Integer divider = drawDivider ? (kit.muted & 0x00ffffff) | (kit.palette.dark ? 0x33000000 : 0x26000000) : null;
        boolean broken = !alone && !row.holding.balanceValid;
        String note = broken ? Texts.get(activity, R.string.check_balance) : heldNote(line);
        return new CoinRowLook(look, new CoinFooter(note, kit.tone(broken ? kit.negative : kit.muted), divider));
    }

    /**
     * What a row says of the exchanges under its line; null for a coin they do not hold. An asset of theirs alone:
     * that what was paid for it is not known, or, without a price, that it is not in the value. A coin the portfolio
     * records too: how much of the row is theirs, and that it may be counted twice (the same coins may be recorded
     * as purchases). A coin whose records are those worked out of the exchanges' histories, and no other: where it
     * is, and that what was paid for it is an estimate when a record of it is one, or not known for a part of it.
     */
    private String heldNote(AssetLine line) {
        if (line.getHeld().isEmpty()) return null;
        if (!heldAlone(line)) {
            if (line.getInRecords() && !line.getTwice()) {
                // What is added over the records (coins a wallet had from elsewhere, an exchange not read through
                // yet) was not paid for by anyone's estimate.
                boolean estimated = line.getCoin() != null && host.estimated(line.getCoin());
                return Texts.get(activity, !line.getAdded().isEmpty() ? R.string.held_on_part_note
                        : estimated ? R.string.held_on_estimate_note : R.string.held_on_note, exchanges(line, ", "));
            }
            return Texts.get(activity, R.string.held_too_note, quantity(line.getHeldQuantity(), line.getTicker()),
                    exchanges(line, ", "));
        }
        return Texts.get(activity, line.getHeldValue() == null ? R.string.held_no_price_note : R.string.held_note);
    }

    /**
     * What the row does. A tap opens its coin, recorded or held by the exchanges alone; an asset of theirs that is no
     * coin the app knows has no page, so it opens the exchange that holds it. A screen reader hears it as the
     * [count]th asset, with the note under it.
     */
    private CoinRowTouch touch(AssetLine line, int count) {
        PortfolioAnalytics.Row row = line.getRecorded();
        String value = line.getValue() == null ? Texts.get(activity, R.string.value_unavailable)
                : money(line.getValue());
        String note = heldNote(line);
        String spoken;
        if (heldAlone(line)) {
            spoken = Texts.get(activity, R.string.held_row_said, count,
                    quantity(line.getHeldQuantity(), line.getTicker()), exchanges(line, ", "), value, note,
                    line.getCoin() != null ? Texts.get(activity, R.string.open_asset_said)
                            : Holders.opens(activity, line.getExchanges().get(0)));
        } else {
            Portfolio.Asset definition = host.asset(row.coin);
            spoken = Texts.get(activity, R.string.coin_row_said, count, definition.name, definition.symbol, value,
                    signedMoney(row.profit)) + (note == null ? "" : ". " + note);
        }
        Runnable open = line.getCoin() != null ? () -> host.openAsset(line.getCoin()) : () -> openHeld(line);
        return new CoinRowTouch(spoken, kit.accent | 0xff000000, motion::enabled, open);
    }

    /** Opens the exchange that holds [line]; when several do, asks which, each with how much it holds. */
    private void openHeld(AssetLine line) {
        List<String> exchanges = line.getExchanges();
        if (exchanges.size() == 1) {
            host.openExchange(exchanges.get(0));
            return;
        }
        String[] choices = new String[exchanges.size()];
        for (int i = 0; i < choices.length; i++) {
            double held = 0;
            for (ExchangeBalance balance : line.getHeld())
                if (balance.getExchange().equals(exchanges.get(i))) held += balance.getQuantity();
            choices[i] = Holders.title(activity, exchanges.get(i)) + " · " + quantity(held, line.getTicker());
        }
        host.question().setTitle(Texts.get(activity, R.string.held_on_exchanges, line.getTicker(),
                        Holders.where(activity, exchanges)))
                .setItems(choices, (dialog, index) -> host.openExchange(exchanges.get(index)))
                .setNegativeButton(Texts.get(activity, R.string.close), null).show();
    }
}
