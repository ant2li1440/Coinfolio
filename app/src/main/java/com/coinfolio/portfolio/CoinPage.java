package com.coinfolio.portfolio;

import android.app.Activity;

import com.coinfolio.portfolio.data.Exchanges;
import com.coinfolio.portfolio.data.HeldRecords;
import com.coinfolio.portfolio.data.PriceSource;
import com.coinfolio.portfolio.domain.AssetLine;
import com.coinfolio.portfolio.domain.ExchangeBalance;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.asset.AssetHost;
import com.coinfolio.portfolio.ui.asset.AssetTab;
import com.coinfolio.portfolio.ui.asset.AssetViewModel;
import com.coinfolio.portfolio.ui.asset.CoinActions;
import com.coinfolio.portfolio.ui.asset.CoinHeld;
import com.coinfolio.portfolio.ui.asset.CoinHeldLook;
import com.coinfolio.portfolio.ui.asset.CoinHeroLook;
import com.coinfolio.portfolio.ui.asset.CoinTop;
import com.coinfolio.portfolio.ui.asset.CoinTopLook;
import com.coinfolio.portfolio.ui.asset.CoinValueLook;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.Heading;
import com.coinfolio.portfolio.ui.kit.HeadingButton;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.kit.KitColors;
import com.coinfolio.portfolio.ui.kit.KitPages;
import com.coinfolio.portfolio.ui.kit.KitResultLook;
import com.coinfolio.portfolio.ui.kit.LedgerLine;
import com.coinfolio.portfolio.ui.kit.PageAction;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.portfolio.SectionRow;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * One coin's page, drawn as one Compose view: an editorial header with the position's value and result, then
 * «Обзор» (the figures and one chart) or «Операции» (the coin's ledger), as its parts. Forms open through the
 * activity's [OperationForms].
 */
final class CoinPage {
    /** What the page needs from the activity that shows it. */
    interface Host {
        boolean amountsHidden();
        /** True when purchases, assets and operations are loaded without errors. */
        boolean ledgerReady();
        Portfolio.Asset asset(String coin);
        /** The coin's position now; null when it has none. */
        Portfolio.Holding holding(String coin);
        /** The position's value at the current quote; null without one. */
        Double holdingValue(Portfolio.Holding holding);
        Map<String, Double> quotes();
        Map<String, Integer> ranks();
        /** Where each coin's price came from; none is said by default. */
        default Map<String, PriceSource> sources() {
            return Collections.emptyMap();
        }
        /** When each coin's price was quoted (epoch ms), for the coins whose source said so. */
        default Map<String, Long> quotedAt() {
            return Collections.emptyMap();
        }
        List<Portfolio.Purchase> purchases();
        List<Portfolio.BalanceOperation> operations();
        /** [purchases] as the pages show them, in their order: each at the rate of its day (DisplayLedger). */
        default List<Portfolio.Purchase> shownPurchases() {
            return purchases();
        }
        /** [operations] as the pages show them, in their order: each at the rate of its day (DisplayLedger). */
        default List<Portfolio.BalanceOperation> shownOperations() {
            return operations();
        }
        /** Which of [purchases] and [operations] are worked out of the exchanges' histories; none by default. */
        default HeldRecords held() {
            return HeldRecords.NONE;
        }
        AssetViewModel model();
        /** The control that shows or hides all amounts. */
        HeadingEye eye();
        /** Back to the portfolio (or the screen before). */
        void back();
        /** Which of [purchases] and [operations] are worked out of the exchanges' histories; none by default. */
        default boolean backToExchange() {
            return false;
        }
        /**
         * The history panel of [coin] under its [title], [top] dp under what is over it, filled before the page
         * places it (HistoryCharts.panel).
         */
        PagePart history(String coin, String title, int top);
        OperationForms forms();
        KitDialog.Builder question();
        void render();
        /** The alert forms; none where the page is drawn without them. */
        default AlertForms alerts() {
            return null;
        }
        /** The form that corrects an estimate of an exchange's records; none where the page is drawn without it. */
        default EstimateForms estimates() {
            return null;
        }
        /**
         * [coin] in the open portfolio's list of assets, with what the exchanges counted in the portfolio hold of
         * it; null, as by default, when it is not there.
         */
        default AssetLine line(String coin) {
            return null;
        }
        /** Opens the page of [exchange]; by default nothing is opened. */
        default void openExchange(String exchange) {}
    }

    static final String PRIVATE_VALUE = "••••";
    /** How far each part is under what is over it, in dp, as the column's Views had it. */
    /** «Уведомить о цене», after the five operations of the menu. */
    private static final int ALERT_ITEM = 5;
    private static final int TABS_TOP = 20, HISTORY_TOP = 20, ACTIONS_TOP = 16, STATEMENT_TOP = 16,
            LEDGER_ACTIONS_TOP = 12, LEDGER_ACTIONS_BOTTOM = 6;

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;
    // The screen tests read assetHost by name.
    private AssetHost assetHost;

    CoinPage(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
    }

    private String money(double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.money(value);
    }

    private String signedMoney(Double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedMoney(value);
    }

    private String signedPercent(Double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedPercent(value);
    }

    private String text(int id) {
        return Texts.get(activity, id);
    }

    private String unitPrice(Double quote) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.unitPrice(quote);
    }

    /** The figures and ledger, created on first use. */
    AssetHost assetHost() {
        if (assetHost == null) assetHost = new AssetHost(host.model(),
                p -> {
                    host.forms().purchaseActions(p);
                    return kotlin.Unit.INSTANCE;
                },
                o -> {
                    host.forms().operationActions(o);
                    return kotlin.Unit.INSTANCE;
                },
                id -> {
                    EstimateForms estimates = host.estimates();
                    if (estimates != null) estimates.show(id);
                    return kotlin.Unit.INSTANCE;
                });
        return assetHost;
    }

    /**
     * Adds the parts of the page of [id] to [parts]. A coin the portfolio has no records of and the exchanges
     * counted in it hold is theirs alone: the page shows what they hold of it, at their price, and that what was
     * paid for it is not known, as its row in the home page's list does.
     */
    void addTo(List<PagePart> parts, String id) {
        boolean ready = host.ledgerReady();
        HeadingButton back = new HeadingButton("back",
                text(host.backToExchange() ? R.string.back : R.string.to_portfolio), host::back);
        parts.add(kit.headingPart(new Heading(null, 0, back, null, host.eye(), Collections.emptyList())));

        Portfolio.Holding h = ready ? host.holding(id) : null;
        AssetLine line = ready ? host.line(id) : null;
        AssetLine alone = h == null && line != null && !line.getHeld().isEmpty() ? line : null;
        Double value = h == null ? null : host.holdingValue(h);
        Double q = alone != null && host.quotes().get(id) == null ? alone.getHeldPrice() : host.quotes().get(id);
        Double profit = h == null ? null : h.totalProfit(value);
        Double change = profit == null || h == null || !(h.grossCost > 0) ? null : profit / h.grossCost * 100;
        int tone = profit == null ? kit.muted : profit < 0 ? kit.negative : kit.positive;

        // «Стоимость позиции», the amount and the result, under the row and the gold line (CoinTop).
        double shown = value == null && h == null ? 0 : value == null ? Double.NaN : value;
        String displayed = !ready ? text(R.string.loading) : alone == null ? money(shown) : heldWorth(alone);
        String arrow = profit == null ? "" : profit < 0 ? "↘ " : "↗ ";
        Integer surface = profit == null || host.amountsHidden() ? null
                : profit < 0 ? kit.palette.dangerBackground : kit.palette.successBackground;
        KitResultLook result = alone != null ? unknownCost(alone) : new KitResultLook(arrow + signedPercent(change),
                Texts.get(activity, R.string.all_time, signedMoney(profit)), kit.tone(tone), kit.tone(kit.muted),
                surface);
        parts.add(top(named(id, alone), q, alone, new CoinValueLook(displayed, kit.tone(kit.ink), result)));

        AssetViewModel model = host.model();
        model.show(id, h, q, value, host.purchases(), host.operations(), coin -> host.asset(coin).symbol,
                host.amountsHidden(), ready, host.shownPurchases(), host.shownOperations(), host.held());
        boolean operations = model.getTab() == AssetTab.OPERATIONS;
        String[] tabNames = {text(R.string.overview), text(R.string.operations)};
        PagePart tabs = kit.optionsPart(tabNames, operations ? 1 : 0, text(R.string.tab_said),
                index -> {
                    model.setTab(index == 1 ? AssetTab.OPERATIONS : AssetTab.OVERVIEW);
                    host.render();
                });
        parts.add(KitPages.spaced(tabs, TABS_TOP, 0));
        AssetHost figures = assetHost();
        figures.show(kit.palette);
        if (operations) {
            addOperations(parts, figures, id);
            return;
        }

        // Figures, the negative-balance warning or the "no purchases" note (AssetScreen.kt).
        parts.add(figures.getStatement());
        PagePart held = held(line);
        if (held != null) parts.add(held);
        parts.add(host.history(id, text(R.string.history), HISTORY_TOP));
        parts.add(KitPages.spaced(actions(id), ACTIONS_TOP, 0));
    }

    /**
     * The coin of [id] as the page names it: as the portfolio does, or, for a coin of the exchanges [alone] that the
     * app knows by its id only, by the exchanges' ticker (AVAX, not «avalanche-2»).
     */
    private Portfolio.Asset named(String id, AssetLine alone) {
        Portfolio.Asset definition = host.asset(id);
        if (alone == null || alone.getTicker() == null || !definition.name.equals(id)) return definition;
        return new Portfolio.Asset(id, alone.getTicker(), alone.getTicker(), definition.glyph);
    }

    /** What the exchanges hold of the coin of [alone] is worth, at their price; a dash when none prices it. */
    private String heldWorth(AssetLine alone) {
        return host.amountsHidden() ? PRIVATE_VALUE
                : alone.getHeldValue() == null ? "—" : Formats.money(alone.getHeldValue());
    }

    /**
     * In place of a result, for a coin of the exchanges [alone]: that what was paid for it is not known, or, when no
     * exchange prices it, that it is not in the value; on a pill of no tone.
     */
    private KitResultLook unknownCost(AssetLine alone) {
        String said = text(alone.getHeldValue() == null ? R.string.held_no_price_note : R.string.held_note);
        return new KitResultLook(said, "", kit.tone(kit.muted), kit.tone(kit.muted), kit.palette.raised);
    }

    /**
     * The top of the page (CoinTop): the name, ticker, rank and price beside the coin's sign, a gold line, and the
     * [value], over the coin's artwork (55% of the screen wide, at the end). The price of a coin of the exchanges
     * [alone] (null for any other) is theirs when the portfolio has none.
     */
    private PagePart top(Portfolio.Asset definition, Double quote, AssetLine alone, CoinValueLook value) {
        String id = definition.id;
        Integer rank = host.ranks().get(id);
        String about = rank == null ? Texts.get(activity, R.string.price_is, unitPrice(quote))
                : Texts.get(activity, R.string.rank_and_price, rank, unitPrice(quote));
        boolean theirs = alone != null && host.quotes().get(id) == null && quote != null;
        String origin = theirs ? Texts.get(activity, R.string.price_source, exchanges(alone)) : origin(id, quote);
        CoinHeroLook hero = new CoinHeroLook(definition.name, definition.symbol, about, kit.coinSign(definition),
                origin);
        LivingArt.Art art = LivingArt.pick(activity, "coin", id, kit.palette.dark);
        int artWidth = Math.round(activity.getResources().getDisplayMetrics().widthPixels * .55f);
        CoinTopLook look = new CoinTopLook(hero, kit.palette.gold, value, art, artWidth);
        return CoinTop.part(look, KitColors.from(kit.palette));
    }

    /**
     * «Источник: CoinGecko · 12.12 13:14»: where the coin's price came from and when it was quoted, or the source
     * alone when its time is unknown; null without a price or a known source.
     */
    private String origin(String id, Double quote) {
        PriceSource source = host.sources().get(id);
        if (quote == null || source == null) return null;
        Long at = host.quotedAt().get(id);
        return at == null ? Texts.get(activity, R.string.price_source, source.getTitle())
                : Texts.get(activity, R.string.price_source_at, source.getTitle(),
                        Texts.date(activity, R.string.date_day_time, at, ZoneId.systemDefault()));
    }

    /**
     * «На биржах» (CoinHeld): what each exchange counted in the portfolio holds of the coin of [line], at the
     * exchange's own price, and how that is counted; null when none holds it. The figures over it are the records'
     * alone, so the note says what the portfolio counts of the coin with them, as the home page's list does; when
     * the records account for what the exchanges hold, it says that they do.
     */
    private PagePart held(AssetLine line) {
        if (line == null || line.getHeld().isEmpty()) return null;
        boolean hidden = host.amountsHidden();
        String ticker = line.getTicker();
        List<SectionRow> rows = new ArrayList<>();
        for (String exchange : line.getExchanges()) {
            double quantity = 0, worth = 0;
            boolean priced = false;
            for (ExchangeBalance balance : line.getHeld()) {
                if (!balance.getExchange().equals(exchange)) continue;
                quantity += balance.getQuantity();
                if (balance.getValue() == null) continue;
                worth += balance.getValue();
                priced = true;
            }
            String title = Exchanges.title(exchange), amount = heldQuantity(quantity, ticker);
            String value = hidden ? PRIVATE_VALUE : priced ? Formats.money(worth) : text(R.string.no_price);
            String said = Texts.get(activity, R.string.coin_held_row_said, title, amount, value);
            LedgerLine row = new LedgerLine(title, amount, value, "", kit.ink, said);
            rows.add(new SectionRow(row, () -> host.openExchange(exchange), BrandLogos.exchange(exchange)));
        }
        return CoinHeld.part(new CoinHeldLook(rows, heldNote(line)), KitColors.from(kit.palette), kit.motion());
    }

    /** «Binance, OKX»: the exchanges that hold the coin of [line]. */
    private static String exchanges(AssetLine line) {
        List<String> titles = new ArrayList<>();
        for (String exchange : line.getExchanges()) titles.add(Exchanges.title(exchange));
        return String.join(", ", titles);
    }

    private String heldQuantity(double quantity, String ticker) {
        return Texts.get(activity, R.string.held_quantity,
                host.amountsHidden() ? PRIVATE_VALUE : Formats.quantity(quantity), ticker);
    }

    /**
     * Under «На биржах»: when the portfolio records the coin too, how much it counts of it in all and that it may be
     * counted twice; and, always, why the page's own figures leave the exchanges out, or, for a coin the portfolio
     * has no records of, that they are the exchanges' own. When the records account for all the exchanges hold
     * (the purchases and sales worked out of their histories): that the page counts those coins already, and, with
     * other records of the coin beside, that it may be counted twice.
     */
    private String heldNote(AssetLine line) {
        Portfolio.Holding own = line.getRecorded() == null ? null : line.getRecorded().holding;
        boolean counted = own != null && line.getAdded().isEmpty();
        boolean both = own != null && own.balanceValid && own.quantity > 0;
        StringBuilder note = new StringBuilder();
        if (both && !counted && !host.amountsHidden()) {
            String all = heldQuantity(own.quantity + line.getAddedQuantity(), line.getTicker());
            note.append(line.getValue() == null ? Texts.get(activity, R.string.coin_held_total_no_value, all)
                    : Texts.get(activity, R.string.coin_held_total, all, Formats.money(line.getValue()))).append(' ');
        }
        // Without a record of the coin the page's figures are the exchanges' own, and say so.
        note.append(text(line.getRecorded() == null ? R.string.coin_held_alone_note
                : counted ? R.string.coin_held_counted_note : R.string.coin_held_note));
        if (counted && line.getCoin() != null && host.held().estimates(line.getCoin()))
            note.append(' ').append(text(R.string.coin_held_estimates));
        if (line.getTwice()) note.append(' ').append(text(R.string.coin_held_twice));
        return note.toString();
    }

    /** «Купить» and «Операция» side by side (CoinActions). */
    private PagePart actions(String id) {
        PageAction buy = new PageAction(new ButtonLabel(text(R.string.buy), null), kit.pageButtonLook(1), true,
                () -> host.forms().showPurchaseFor(null, id));
        PageAction more = new PageAction(new ButtonLabel(text(R.string.operation), null), kit.pageButtonLook(0), true,
                () -> showOperationMenu(id));
        return CoinActions.part(buy, more, kit.motion());
    }

    /** Sale, swap, income, fee or the actual balance for the coin, and an alert on its price. */
    void showOperationMenu(String id) {
        AlertForms alerts = host.alerts();
        List<String> shown = new ArrayList<>(Arrays.asList(text(R.string.sell), text(R.string.swap_for_another_coin),
                text(R.string.income_staking_airdrop), text(R.string.deduct_fee), text(R.string.set_actual_balance)));
        if (alerts != null) shown.add(text(R.string.alert_on_price));
        String[] items = shown.toArray(new String[0]);
        String symbol = host.asset(id).symbol;
        host.question().setTitle(Texts.get(activity, R.string.coin_operation_title, symbol))
                .setItems(items, (d, index) -> {
                    OperationForms forms = host.forms();
                    if (index == 0) forms.showSale(null, id);
                    else if (index == 1) forms.showSwap(id);
                    else if (index == 2) forms.showIncome(null, id);
                    else if (index == ALERT_ITEM && alerts != null) alerts.showCoin(id, symbol, host.quotes().get(id));
                    else forms.showBalanceOperation(null, id, index == 3);
                })
                .setNegativeButton(text(R.string.close), null).show();
    }

    /** All operations of one coin in one ledger, newest first: the totals, the buttons and the lines. */
    private void addOperations(List<PagePart> parts, AssetHost figures, String id) {
        parts.add(KitPages.spaced(figures.getStatement(), STATEMENT_TOP, 0));
        parts.add(KitPages.spaced(actions(id), LEDGER_ACTIONS_TOP, LEDGER_ACTIONS_BOTTOM));
        parts.add(figures.getLedger());
    }
}
