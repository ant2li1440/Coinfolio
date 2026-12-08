package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.asset.AssetHost;
import com.coinfolio.portfolio.ui.asset.AssetTab;
import com.coinfolio.portfolio.ui.asset.AssetViewModel;
import com.coinfolio.portfolio.ui.asset.CoinActions;
import com.coinfolio.portfolio.ui.asset.CoinHeroLook;
import com.coinfolio.portfolio.ui.asset.CoinTop;
import com.coinfolio.portfolio.ui.asset.CoinTopLook;
import com.coinfolio.portfolio.ui.asset.CoinValueLook;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.Heading;
import com.coinfolio.portfolio.ui.kit.HeadingButton;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.kit.KitColors;
import com.coinfolio.portfolio.ui.kit.KitResultLook;
import com.coinfolio.portfolio.ui.kit.PageAction;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * One coin's page: an editorial header with the position's value and result, then «Обзор» (the
 * figures and one chart) or «Операции» (the coin's ledger). The figures and the ledger are
 * Compose ([AssetHost]); forms open through the activity's [OperationForms].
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
        List<Portfolio.Purchase> purchases();
        List<Portfolio.BalanceOperation> operations();
        AssetViewModel model();
        /** The control that shows or hides all amounts. */
        HeadingEye eye();
        /** Back to the portfolio (or the screen before). */
        void back();
        void addChart(LinearLayout panel, String coin);
        OperationForms forms();
        AlertDialog.Builder dialog();
        void render();
    }

    static final String PRIVATE_VALUE = "••••";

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

    private int dp(int n) {
        return kit.dp(n);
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

    private String unitPrice(Double quote) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.unitPrice(quote);
    }

    /** The Compose figures and ledger, created on first use. */
    AssetHost assetHost() {
        if (assetHost == null) assetHost = new AssetHost(activity, host.model(),
                p -> {
                    host.forms().purchaseActions(p);
                    return kotlin.Unit.INSTANCE;
                },
                o -> {
                    host.forms().operationActions(o);
                    return kotlin.Unit.INSTANCE;
                });
        return assetHost;
    }

    /** Draws the page of [id] into [content]. */
    void render(LinearLayout content, String id) {
        Portfolio.Asset definition = host.asset(id);
        boolean ready = host.ledgerReady();
        HeadingButton back = new HeadingButton("back", "К портфелю", host::back);
        content.addView(kit.heading(new Heading(null, 0, back, null, host.eye(), Collections.emptyList())));

        Portfolio.Holding h = ready ? host.holding(id) : null;
        Double value = h == null ? null : host.holdingValue(h), q = host.quotes().get(id);
        Double profit = h == null ? null : h.totalProfit(value);
        Double change = profit == null || h == null || !(h.grossCost > 0) ? null : profit / h.grossCost * 100;
        int tone = profit == null ? kit.muted : profit < 0 ? kit.negative : kit.positive;

        // «Стоимость позиции», the amount and the result, under the row and the gold line (CoinTop).
        double shown = value == null && h == null ? 0 : value == null ? Double.NaN : value;
        String displayed = !ready ? "Загрузка…" : money(shown);
        String arrow = profit == null ? "" : profit < 0 ? "↘ " : "↗ ";
        Integer surface = profit == null || host.amountsHidden() ? null
                : profit < 0 ? kit.palette.dangerBackground : kit.palette.successBackground;
        KitResultLook result = new KitResultLook(arrow + signedPercent(change),
                signedMoney(profit) + " за всё время", kit.tone(tone), kit.tone(kit.muted), surface);
        top(content, definition, id, q, new CoinValueLook(displayed, kit.tone(kit.ink), result));

        AssetViewModel model = host.model();
        model.show(id, h, q, value, host.purchases(), host.operations(), coin -> host.asset(coin).symbol,
                host.amountsHidden(), ready);
        boolean operations = model.getTab() == AssetTab.OPERATIONS;
        View tabs = kit.options(new String[]{"Обзор", "Операции"}, operations ? 1 : 0, "Вкладка: ",
                index -> {
                    model.setTab(index == 1 ? AssetTab.OPERATIONS : AssetTab.OVERVIEW);
                    host.render();
                });
        LinearLayout.LayoutParams tabParams = new LinearLayout.LayoutParams(-1, -2);
        tabParams.topMargin = dp(20);
        content.addView(tabs, tabParams);
        if (operations) {
            renderOperations(content, id);
            return;
        }

        // Figures, the negative-balance warning or the "no purchases" note: Compose (AssetScreen.kt).
        assetHost().attach(assetHost().getStatement(), content, new LinearLayout.LayoutParams(-1, -2), kit.palette);

        LinearLayout chart = new LinearLayout(activity);
        chart.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams chartParams = new LinearLayout.LayoutParams(-1, -2);
        chartParams.topMargin = dp(20);
        content.addView(chart, chartParams);
        kit.addNote(chart, "История", 21, kit.ink, true);
        host.addChart(chart, id);

        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-1, -2);
        actionParams.topMargin = dp(16);
        content.addView(actions(id), actionParams);
    }

    /**
     * The top of the page, one Compose view (CoinTop) over the coin's artwork: the name, ticker, rank and price
     * beside the coin's sign, a gold line, and the [value].
     */
    private void top(LinearLayout content, Portfolio.Asset definition, String id, Double quote, CoinValueLook value) {
        Integer rank = host.ranks().get(id);
        String about = rank == null ? "Цена " + unitPrice(quote)
                : "#" + rank + " по капитализации · цена " + unitPrice(quote);
        CoinHeroLook hero = new CoinHeroLook(definition.name, definition.symbol, about, kit.coinSign(definition));
        CoinTopLook look = new CoinTopLook(hero, kit.palette.gold, value);
        View top = CoinTop.view(activity, look, KitColors.from(kit.palette));
        FrameLayout heroFrame = new ArtFrame(activity, top);
        LivingArt.Art coinArt = LivingArt.pick(activity, "coin", id, kit.palette.dark);
        if (coinArt != null) {
            int width = Math.round(activity.getResources().getDisplayMetrics().widthPixels * .55f);
            heroFrame.addView(new LivingArtView(activity, coinArt, true),
                    new FrameLayout.LayoutParams(width, -1, Gravity.END | Gravity.TOP));
        }
        heroFrame.addView(top, new FrameLayout.LayoutParams(-1, -2));
        content.addView(heroFrame);
    }

    /** «Купить» and «Операция» side by side (CoinActions). */
    private View actions(String id) {
        PageAction buy = new PageAction(new ButtonLabel("Купить", null), kit.pageButtonLook(1), true,
                () -> host.forms().showPurchaseFor(null, id));
        PageAction more = new PageAction(new ButtonLabel("Операция", null), kit.pageButtonLook(0), true,
                () -> showOperationMenu(id));
        return CoinActions.view(activity, buy, more, kit.motion());
    }

    /** Sale, swap, income, fee or the actual balance for the coin. */
    void showOperationMenu(String id) {
        String[] items = {"Продать", "Обменять на другую монету", "Начисление (стейкинг, аирдроп)",
                "Списать комиссию", "Указать фактический остаток"};
        host.dialog().setTitle(host.asset(id).symbol + " · Операция")
                .setItems(items, (d, index) -> {
                    OperationForms forms = host.forms();
                    if (index == 0) forms.showSale(null, id);
                    else if (index == 1) forms.showSwap(id);
                    else if (index == 2) forms.showIncome(null, id);
                    else forms.showBalanceOperation(null, id, index == 3);
                })
                .setNegativeButton("Закрыть", null).show();
    }

    /** All operations of one coin in one ledger, newest first: totals and lines are Compose (AssetScreen.kt). */
    private void renderOperations(LinearLayout content, String id) {
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
        gap.topMargin = dp(16);
        assetHost().attach(assetHost().getStatement(), content, gap, kit.palette);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-1, -2);
        actionParams.setMargins(0, dp(12), 0, dp(6));
        content.addView(actions(id), actionParams);
        assetHost().attach(assetHost().getLedger(), content, new LinearLayout.LayoutParams(-1, -2), kit.palette);
    }
}
