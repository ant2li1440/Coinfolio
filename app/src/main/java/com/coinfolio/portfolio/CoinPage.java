package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.asset.AssetHost;
import com.coinfolio.portfolio.ui.asset.AssetTab;
import com.coinfolio.portfolio.ui.asset.AssetViewModel;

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
        View eye();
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
        LinearLayout heading = kit.horizontal();
        kit.addIcon(heading, "back", "К портфелю", host::back);
        heading.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1));
        heading.addView(host.eye(), new LinearLayout.LayoutParams(dp(48), dp(48)));
        content.addView(heading);

        Portfolio.Holding h = ready ? host.holding(id) : null;
        Double value = h == null ? null : host.holdingValue(h), q = host.quotes().get(id);
        Double profit = h == null ? null : h.totalProfit(value);
        Double change = profit == null || h == null || !(h.grossCost > 0) ? null : profit / h.grossCost * 100;
        int tone = profit == null ? kit.muted : profit < 0 ? kit.negative : kit.positive;

        LinearLayout heroBlock = hero(content, definition, id, q);
        heroBlock.addView(kit.overline("Стоимость позиции"));
        double shown = value == null && h == null ? 0 : value == null ? Double.NaN : value;
        String displayed = !ready ? "Загрузка…" : money(shown);
        TextView amount = kit.text(displayed, 36, kit.ink, false);
        amount.setSingleLine(true);
        amount.setAutoSizeTextTypeUniformWithConfiguration(20, 46, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        heroBlock.addView(amount, new LinearLayout.LayoutParams(-1, dp(60)));
        LinearLayout resultLine = kit.horizontal();
        String arrow = profit == null ? "" : profit < 0 ? "↘ " : "↗ ";
        TextView pill = kit.text(arrow + signedPercent(change), 13, tone, true);
        pill.setPadding(dp(10), dp(4), dp(10), dp(4));
        if (profit != null && !host.amountsHidden()) {
            int surface = profit < 0 ? kit.palette.dangerBackground : kit.palette.successBackground;
            pill.setBackground(kit.lightSurface(surface, surface, 0, 14));
        }
        resultLine.addView(pill);
        TextView absolute = kit.text(signedMoney(profit) + " за всё время", 13, kit.muted, false);
        absolute.setPadding(dp(10), 0, 0, 0);
        resultLine.addView(absolute);
        heroBlock.addView(resultLine);

        AssetViewModel model = host.model();
        model.show(id, h, q, value, host.purchases(), host.operations(), coin -> host.asset(coin).symbol,
                host.amountsHidden(), ready);
        boolean operations = model.getTab() == AssetTab.OPERATIONS;
        LinearLayout tabs = kit.segmented(new String[]{"Обзор", "Операции"}, operations ? 1 : 0, "Вкладка: ",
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
        kit.addText(chart, "История", 21, kit.ink, true);
        host.addChart(chart, id);

        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-1, -2);
        actionParams.topMargin = dp(16);
        content.addView(actions(id), actionParams);
    }

    /** The name, ticker, rank and price over the coin's artwork; returns the block below them. */
    private LinearLayout hero(LinearLayout content, Portfolio.Asset definition, String id, Double quote) {
        LinearLayout hero = kit.horizontal();
        hero.setGravity(Gravity.TOP);
        LinearLayout names = new LinearLayout(activity);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(kit.overline(definition.name));
        TextView symbol = kit.text(definition.symbol, 38, kit.ink, false);
        symbol.setSingleLine(true);
        symbol.setEllipsize(android.text.TextUtils.TruncateAt.END);
        names.addView(symbol);
        Integer rank = host.ranks().get(id);
        TextView about = kit.text(rank == null ? "Цена " + unitPrice(quote)
                : "#" + rank + " по капитализации · цена " + unitPrice(quote), 12, kit.muted, false);
        about.setTypeface(VogueTheme.displayItalic(activity));
        about.setTextSize(15);
        names.addView(about);
        hero.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        hero.addView(kit.coinIcon(definition, 64));
        LinearLayout heroBlock = new LinearLayout(activity);
        heroBlock.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams heroParams = new LinearLayout.LayoutParams(-1, -2);
        heroParams.topMargin = dp(6);
        heroBlock.addView(hero, heroParams);
        FrameLayout heroFrame = new ArtFrame(activity, heroBlock);
        LivingArt.Art coinArt = LivingArt.pick(activity, "coin", id, kit.palette.dark);
        if (coinArt != null) {
            int width = Math.round(activity.getResources().getDisplayMetrics().widthPixels * .55f);
            heroFrame.addView(new LivingArtView(activity, coinArt, true),
                    new FrameLayout.LayoutParams(width, -1, Gravity.END | Gravity.TOP));
        }
        heroFrame.addView(heroBlock, new FrameLayout.LayoutParams(-1, -2));
        content.addView(heroFrame);
        View accent = new View(activity);
        accent.setBackgroundColor(kit.palette.gold);
        LinearLayout.LayoutParams accentParams = new LinearLayout.LayoutParams(dp(36), dp(2));
        accentParams.setMargins(0, dp(12), 0, dp(12));
        heroBlock.addView(accent, accentParams);
        return heroBlock;
    }

    /** «Купить» and «Операция» side by side. */
    private LinearLayout actions(String id) {
        LinearLayout actions = kit.horizontal();
        actions.addView(kit.styledButton("Купить", () -> host.forms().showPurchaseFor(null, id), 1, false),
                new LinearLayout.LayoutParams(0, -2, 1));
        Button more = kit.styledButton("Операция", () -> showOperationMenu(id), 0, false);
        LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(0, -2, 1);
        moreParams.setMargins(dp(10), 0, 0, 0);
        actions.addView(more, moreParams);
        return actions;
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
