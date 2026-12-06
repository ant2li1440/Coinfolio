package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.Heading;
import com.coinfolio.portfolio.ui.kit.HeadingButton;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.purchases.PurchasesHost;
import com.coinfolio.portfolio.ui.purchases.PurchasesViewModel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * «Покупки»: the header with back, order and export, the count and column labels, and the rows,
 * which Compose builds lazily ([PurchasesHost]); the page scrolls by itself.
 */
final class PurchasesPage {
    /** What the page needs from the activity. */
    interface Host {
        boolean amountsHidden();
        /** True when purchases, assets and operations are loaded without errors. */
        boolean ledgerReady();
        List<Portfolio.Purchase> purchases();
        Portfolio.Asset asset(String coin);
        PurchasesViewModel model();
        /** The control that shows or hides all amounts. */
        HeadingEye eye();
        void back();
        void chooseExport();
        void addPurchase();
        void purchaseActions(Portfolio.Purchase purchase);
        /** Puts [page] where the scrolling column was. */
        void showComposePage(View page);
        /** True while the account that opened a dialog is still the signed-in one. */
        BooleanSupplier session();
        AlertDialog.Builder dialog();
        void render();
    }

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;
    private PurchasesHost purchasesHost;

    PurchasesPage(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
    }

    private int dp(int n) {
        return kit.dp(n);
    }

    /** The Compose rows, created on first use. */
    PurchasesHost purchasesHost() {
        if (purchasesHost == null) purchasesHost = new PurchasesHost(activity, host.model(),
                purchase -> {
                    host.purchaseActions(purchase);
                    return kotlin.Unit.INSTANCE;
                });
        return purchasesHost;
    }

    /** Another account: the rows' scroll position starts again. */
    void reset() {
        if (purchasesHost != null) purchasesHost.reset();
    }

    /** Draws the page: [content] becomes the first item of the Compose list. */
    void render(LinearLayout content) {
        HeadingButton back = new HeadingButton("back", "К портфелю", host::back);
        content.addView(kit.heading(new Heading("Покупки", 22, back, null, host.eye(), Arrays.asList(
                new HeadingButton("filter", "Порядок покупок", this::showOrder),
                new HeadingButton("download", "Экспорт", host::chooseExport)))));
        List<Portfolio.Purchase> purchases = host.purchases();
        Map<String, String> symbols = new HashMap<>();
        for (Portfolio.Purchase p : purchases) symbols.put(p.coin, host.asset(p.coin).symbol);
        boolean ready = host.ledgerReady();
        host.model().show(new ArrayList<>(purchases), symbols, host.amountsHidden(), ready);
        View button = null;
        if (!ready) {
            kit.addText(content, "Загружаем портфель…", 14, kit.muted, false);
        } else {
            int count = purchases.size();
            LinearLayout table = new LinearLayout(activity);
            table.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tableParams = new LinearLayout.LayoutParams(-1, -2);
            tableParams.topMargin = dp(10);
            content.addView(table, tableParams);
            TextView label = kit.overline(count + " " + Formats.plural(count, "покупка", "покупки", "покупок"));
            label.setPadding(0, 0, 0, dp(8));
            table.addView(label);
            if (count == 0) {
                kit.addText(table, "Покупок пока нет", 14, kit.muted, false);
            } else {
                addLabels(table);
            }
            // A long table keeps the button above the rows, a short one below them (as before).
            if (count > 12) table.addView(kit.styledButton("+  Добавить покупку", host::addPurchase, 1, false));
            else {
                button = kit.styledButton("+  Добавить покупку", host::addPurchase, 1, false);
                I18n.translateTree(button);
            }
        }
        host.showComposePage(purchasesHost().getView());
        purchasesHost().attach(content, button, kit.palette, 12);
    }

    /** «Дата», «Цена, USD», «Кол-во», «Вложено» over a thin rule. */
    private void addLabels(LinearLayout table) {
        LinearLayout labels = kit.horizontal();
        labels.setPadding(dp(4), dp(3), dp(4), dp(3));
        labels.setBackground(kit.interactiveSurface(0, 0, 0));
        addLabel(labels, "Дата", 1.1f, false);
        addLabel(labels, "Цена, USD", 1f, true);
        addLabel(labels, "Кол-во", 1f, true);
        addLabel(labels, "Вложено", 1f, true);
        table.addView(labels);
        View rule = new View(activity);
        rule.setBackgroundColor(kit.line);
        table.addView(rule, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) * 3 / 4)));
    }

    private void addLabel(LinearLayout row, String value, float weight, boolean right) {
        TextView cell = kit.overline(value);
        cell.setGravity(right ? Gravity.RIGHT : Gravity.LEFT);
        cell.setPadding(dp(2), dp(6), dp(2), dp(6));
        row.addView(cell, new LinearLayout.LayoutParams(0, -2, weight));
    }

    /** «Сначала новые» or «Сначала старые». */
    void showOrder() {
        BooleanSupplier session = host.session();
        PurchasesViewModel model = host.model();
        host.dialog().setTitle("Порядок покупок")
                .setSingleChoiceItems(new String[]{"Сначала новые", "Сначала старые"},
                        model.getNewestFirst() ? 0 : 1, (dialog, index) -> {
                            dialog.dismiss();
                            if (!session.getAsBoolean()) return;
                            model.setNewestFirst(index == 0);
                            host.render();
                        }).setNegativeButton("Закрыть", null).show();
    }
}
